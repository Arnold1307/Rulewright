package io.github.arnold1307.rulewright;

import java.lang.reflect.*;
import java.util.*;
import java.util.regex.*;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.expression.ParseException;
import org.springframework.expression.spel.SpelNode;
import org.springframework.expression.spel.ast.*;
import org.springframework.expression.spel.standard.SpelExpression;
import org.springframework.expression.spel.standard.SpelExpressionParser;

/**
 * Finds contracts that say something other than they appear to. SpEL, for example, silently evaluates a
 * misspelled parameter {@code #amuont} to null.
 */
public final class ContractAnalysis {
    private enum Role { BEFORE, AFTER, INVARIANT }
    private static final Pattern OLD = Pattern.compile("#old\\[(\\d+)]");

    private final Class<?> type;
    private final List<String> problems = new ArrayList<>();

    private ContractAnalysis(Class<?> type) { this.type = type; }

    /** All problems in the contract of this type; empty if none were found. */
    public static List<String> problems(Class<?> type) {
        var a = new ContractAnalysis(type);
        a.analyze();
        return List.copyOf(a.problems);
    }

    private void analyze() {
        Invariant inv = type.getAnnotation(Invariant.class);
        if (inv != null) for (String b : inv.value()) condition("@Invariant", b, null, 0, Role.INVARIANT);
        Map<String, String> ids = new HashMap<>();
        Method[] methods = type.isInterface() ? type.getMethods() : type.getDeclaredMethods();
        for (Method m : methods) {
            if (m.isBridge() || m.isSynthetic()) continue;
            if (ContractInterceptor.hasContract(m)) returnType(m);
            Requires req = m.getAnnotation(Requires.class);
            if (req != null) for (String b : req.value()) condition(m.getName() + " @Requires", b, m, 0, Role.BEFORE);
            Ensures ens = m.getAnnotation(Ensures.class);
            if (ens != null) {
                oldValues(m.getName() + " @Ensures", ens.old(), ens.value(), m);
                for (String b : ens.value()) condition(m.getName() + " @Ensures", b, m, ens.old().length, Role.AFTER);
            }
            for (Rule r : m.getAnnotationsByType(Rule.class)) {
                String location = m.getName() + " " + r.id();
                id(ids, r.id(), r.text(), location);
                criteria(r.criteria(), location);
                oldValues(location, r.old(), new String[] {r.holds()}, m);
                condition(location, r.holds(), m, r.old().length, Role.AFTER);
            }
            for (ThrowsWhen w : m.getAnnotationsByType(ThrowsWhen.class)) {
                id(ids, w.id(), w.text(), m.getName() + " " + w.id());
                criteria(w.criteria(), m.getName() + " " + w.id());
                condition(m.getName() + " " + w.id(), w.when(), m, 0, Role.BEFORE);
            }
        }
    }

    private void returnType(Method m) {
        Class<?> r = m.getReturnType();
        boolean reactive = r.getName().equals("reactor.core.publisher.Mono") || r.getName().equals("reactor.core.publisher.Flux")
                || r.getName().equals("org.reactivestreams.Publisher");
        if (reactive || r == java.util.concurrent.Future.class)
            problems.add(m.getName() + ": return type " + r.getSimpleName() + " is not supported; only the wrapper would be checked. "
                    + "CompletableFuture works");
    }

    private void id(Map<String, String> known, String id, String text, String location) {
        if (id.isBlank() || text.isBlank()) problems.add(location + ": id and text must not be empty");
        if (known.putIfAbsent(id, location) != null) problems.add(location + ": id " + id + " is used twice");
    }

    private void criteria(String[] criteria, String location) {
        for (String c : criteria)
            if (c.isBlank() || !c.equals(c.strip())) problems.add(location + ": criterion \"" + c + "\" is empty or has spaces around it");
    }

    private void oldValues(String location, String[] old, String[] conditions, Method m) {
        String all = String.join(" ", conditions);
        for (int i = 0; i < old.length; i++) {
            if (!all.contains("#old[" + i + "]") && OLD.matcher(all.replaceAll("\\s", "")).results().noneMatch(x -> true) && !all.contains("#old"))
                problems.add(location + ": old value \"" + old[i] + "\" is never compared");
            else if (all.contains("#old[") && !all.contains("#old[" + i + "]"))
                problems.add(location + ": old value \"" + old[i] + "\" (#old[" + i + "]) is never compared");
            SpelNode k = parse(location, old[i]);
            if (k != null) walk(location, old[i], k, m, 0, Role.BEFORE, true);
        }
    }

    private void condition(String location, String text, Method m, int oldValues, Role role) {
        SpelNode k = parse(location, text);
        if (k == null) return;
        walk(location, text, k, m, oldValues, role, true);
        boolean asksBean = queriesBean(k, true, false);
        boolean meaningful = switch (role) {
            case BEFORE -> asksBean || !variables(k).isEmpty();
            case AFTER -> asksBean || variables(k).contains("result");
            case INVARIANT -> asksBean;
        };
        if (!meaningful) problems.add(location + ": \"" + text + "\" does not depend on the behaviour of the method and therefore checks nothing");
    }

    private SpelNode parse(String location, String text) {
        try { return ((SpelExpression) new SpelExpressionParser().parseExpression(text)).getAST(); }
        catch (ParseException | IllegalStateException | IllegalArgumentException e) {
            problems.add(location + ": \"" + text + "\" is not a valid expression (" + e.getMessage() + ")");
            return null;
        }
    }

    /** root: names without a prefix refer to the bean here. */
    private void walk(String location, String text, SpelNode k, Method m, int oldValues, Role role, boolean root) {
        String where = location + ": \"" + text + "\" ";
        if (k instanceof Assign || k instanceof OpInc || k instanceof OpDec) problems.add(where + "modifies values; did you mean ==");
        if (k instanceof FunctionReference f) {
            String name = f.toStringAST().substring(1, f.toStringAST().indexOf('('));
            if (!ContractFunctions.ALL.containsKey(name))
                problems.add(where + "uses the unknown function #" + name + "; available: " + String.join(", ", new TreeSet<>(ContractFunctions.ALL.keySet())));
        }
        if (k instanceof VariableReference v) variable(where, v.toStringAST().substring(1), m, role);
        if (k instanceof Operator && k.getChildCount() == 2 && isComparison(k)
                && k.getChild(0).toStringAST().equals(k.getChild(1).toStringAST())) problems.add(where + "compares a value with itself");
        if (root && k instanceof MethodReference r) method(where, r.getName(), r.getChildCount());
        if (root && k instanceof PropertyOrFieldReference p) property(where, p.getName(), m);
        if (k instanceof CompoundExpression) {
            String s = k.toStringAST().replaceAll("\\s", "");
            Matcher o = Pattern.compile("^#old\\[(\\d+)]").matcher(s);
            if (o.find() && Integer.parseInt(o.group(1)) >= oldValues)
                problems.add(where + "reads #old[" + o.group(1) + "], but only " + oldValues + " old values are declared");
        }
        if (k instanceof TypeReference) return;
        for (int i = 0; i < k.getChildCount(); i++) {
            SpelNode kind = k.getChild(i);
            boolean w = k instanceof CompoundExpression ? root && i == 0
                    : k instanceof MethodReference ? true
                    : !(k instanceof Selection || k instanceof Projection || k instanceof Indexer) && root;
            if (k instanceof CompoundExpression && i > 0 && kind instanceof MethodReference)
                for (int j = 0; j < kind.getChildCount(); j++) walk(location, text, kind.getChild(j), m, oldValues, role, true);
            else walk(location, text, kind, m, oldValues, role, w);
        }
    }

    private void variable(String where, String name, Method m, Role role) {
        if (name.equals("root") || name.equals("this")) return;
        if (name.equals("result")) {
            if (role != Role.AFTER) problems.add(where + "uses #result, which does not exist here");
            else if (m.getReturnType() == void.class) problems.add(where + "uses #result, but " + m.getName() + " returns nothing");
            return;
        }
        if (name.equals("old")) {
            if (role != Role.AFTER) problems.add(where + "uses #old, which does not exist here");
            return;
        }
        if (m == null) { problems.add(where + "uses #" + name + "; an invariant has no parameters"); return; }
        String[] names = new DefaultParameterNameDiscoverer().getParameterNames(m);
        if (names == null) return;
        List<String> known = new ArrayList<>(List.of(names));
        for (int i = 0; i < names.length; i++) { known.add("a" + i); known.add("p" + i); }
        if (!known.contains(name)) problems.add(where + "uses the unknown parameter #" + name + "; available: " + String.join(", ", names));
    }

    private void method(String where, String name, int arguments) {
        var matches = Arrays.stream(type.getMethods()).filter(x -> x.getName().equals(name) && x.getParameterCount() == arguments).toList();
        if (matches.isEmpty())
            problems.add(where + "calls " + name + " with " + arguments + " arguments; that does not exist in " + type.getSimpleName() + "");
        else if (matches.stream().allMatch(x -> x.getReturnType() == void.class))
            problems.add(where + "calls " + name + ", which returns nothing and could change data");
    }

    private void property(String where, String name, Method m) {
        String capitalized = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        if (Arrays.stream(type.getMethods()).anyMatch(x -> x.getParameterCount() == 0
                && (x.getName().equals("get" + capitalized) || x.getName().equals("is" + capitalized)))) return;
        String[] names = m == null ? null : new DefaultParameterNameDiscoverer().getParameterNames(m);
        problems.add(where + "uses " + name + ", which " + type.getSimpleName() + " does not have"
                + (names != null && List.of(names).contains(name) ? "; did you mean #" + name : ""));
    }

    private static boolean isComparison(SpelNode k) {
        return k instanceof OpEQ || k instanceof OpNE || k instanceof OpLT || k instanceof OpLE || k instanceof OpGT || k instanceof OpGE;
    }

    /** Whether the expression asks the bean or another bean. */
    private static boolean queriesBean(SpelNode k, boolean root, boolean found) {
        if (k instanceof BeanReference || root && (k instanceof MethodReference || k instanceof PropertyOrFieldReference)) return true;
        if (k instanceof VariableReference v && v.toStringAST().equals("#root")) return true;
        if (k instanceof TypeReference) return found;
        for (int i = 0; i < k.getChildCount(); i++) {
            boolean w = k instanceof CompoundExpression ? root && i == 0
                    : !(k instanceof Selection || k instanceof Projection || k instanceof Indexer) && (root && !(k instanceof MethodReference));
            if (queriesBean(k.getChild(i), w, false)) return true;
        }
        return found;
    }

    private static Set<String> variables(SpelNode k) {
        Set<String> s = new HashSet<>();
        if (k instanceof VariableReference v) s.add(v.toStringAST().substring(1));
        for (int i = 0; i < k.getChildCount(); i++) s.addAll(variables(k.getChild(i)));
        return s;
    }
}
