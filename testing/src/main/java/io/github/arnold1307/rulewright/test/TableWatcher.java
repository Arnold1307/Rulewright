package io.github.arnold1307.rulewright.test;

import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;

/** Reads all tables within the current transaction. Meant for small test databases. */
class TableWatcher {
    private final JdbcTemplate db;
    private List<String> tables;

    TableWatcher(DataSource ds) { db = new JdbcTemplate(ds); }

    Map<String, List<String>> contents() {
        if (tables == null) tables = db.execute((Connection c) -> {
            List<String> l = new ArrayList<>();
            try (ResultSet r = c.getMetaData().getTables(c.getCatalog(), c.getSchema(), "%", new String[] {"TABLE", "BASE TABLE"})) {
                while (r.next()) l.add(r.getString("TABLE_NAME"));
            }
            return l;
        });
        Map<String, List<String>> all = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String t : tables) {
            String q = db.execute((Connection c) -> c.getMetaData().getIdentifierQuoteString());
            List<String> rows = new ArrayList<>(db.query("SELECT * FROM " + q + t + q, (r, n) -> {
                var z = new StringBuilder();
                for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) z.append(r.getString(i)).append('\u0001');
                return z.toString();
            }));
            Collections.sort(rows);
            all.put(t, rows);
        }
        return all;
    }

    static Set<String> changed(Map<String, List<String>> before, Map<String, List<String>> after, String... allowed) {
        Set<String> s = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        after.forEach((t, z) -> { if (!z.equals(before.get(t))) s.add(t); });
        for (String e : allowed) s.remove(e);
        return s;
    }
}
