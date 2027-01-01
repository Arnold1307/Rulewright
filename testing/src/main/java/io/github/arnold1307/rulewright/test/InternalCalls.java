package io.github.arnold1307.rulewright.test;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.*;
import org.springframework.asm.*;

/** Finds calls to contract methods within the same class. They bypass the Spring proxy. */
final class InternalCalls {
    private InternalCalls() {}

    static List<String> in(Class<?> type, Collection<Method> contractMethods) {
        Set<String> wanted = new HashSet<>(), findings = new TreeSet<>();
        for (Method m : contractMethods) wanted.add(m.getName() + "/" + m.getParameterCount());
        String file = type.getName().substring(type.getName().lastIndexOf('.') + 1) + ".class";
        try (InputStream in = type.getResourceAsStream(file)) {
            if (in == null) return List.of();
            String self = Type.getInternalName(type);
            new ClassReader(in).accept(new ClassVisitor(SpringAsmInfo.ASM_VERSION) {
                @Override public MethodVisitor visitMethod(int access, String caller, String d, String s, String[] e) {
                    if ((access & Opcodes.ACC_BRIDGE) != 0) return null;
                    return new MethodVisitor(SpringAsmInfo.ASM_VERSION) {
                        @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean i) {
                            if (owner.equals(self) && !name.equals(caller)
                                    && wanted.contains(name + "/" + Type.getArgumentTypes(desc).length)) findings.add(caller + " calls " + name);
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (Exception e) { return List.of(); }
        return List.copyOf(findings);
    }
}
