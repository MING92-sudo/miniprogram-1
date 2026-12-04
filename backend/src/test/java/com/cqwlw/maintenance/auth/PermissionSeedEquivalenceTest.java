package com.cqwlw.maintenance.auth;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** V87 种子必须逐格等于 StaticPermissionService（含 console:read/write）。 */
class PermissionSeedEquivalenceTest {

    private static final Path SEED = Paths.get("src/main/resources/db/migration/V87__rbac_db_source.sql");
    private static final StaticPermissionService STATICS = new StaticPermissionService();
    private static final Pattern GRANT =
            Pattern.compile("\\('([A-Z_]+)',\\s*'([a-z][a-z_]*:[a-z][a-z_]*)',\\s*'([YC])'\\)");
    private static final Pattern ROLE = Pattern.compile("\\('([A-Z_]+)',\\s*'");
    private static final Pattern CAP = Pattern.compile("\\('([a-z][a-z_]*:[a-z][a-z_]*)',\\s*'");

    @Test
    void seedMatchesStaticMatrix() throws Exception {
        String sql = Files.readString(SEED);
        Set<String> roleCodes = codes(section(sql, "sys_role "), ROLE);
        Set<String> capCodes = codes(section(sql, "sys_capability "), CAP);
        assertEquals(RoleCatalog.canonicalCodes(), roleCodes);
        assertEquals(allCodes(), capCodes);

        Map<String, Map<String, PermissionMatrix.TriState>> seed = new HashMap<>();
        Matcher grant = GRANT.matcher(section(sql, "sys_role_capability "));
        while (grant.find()) {
            seed.computeIfAbsent(grant.group(1), k -> new HashMap<>())
                    .put(grant.group(2), PermissionMatrix.TriState.valueOf(grant.group(3)));
        }

        for (String role : RoleCatalog.canonicalCodes()) {
            for (String cap : allCodes()) {
                PermissionMatrix.TriState expected = STATICS.state(role, cap);
                PermissionMatrix.TriState actual = seed.getOrDefault(role, Map.of()).get(cap);
                assertEquals(expected == PermissionMatrix.TriState.DENY ? null : expected, actual, role + "/" + cap);
            }
        }
        for (Map.Entry<String, Map<String, PermissionMatrix.TriState>> entry : seed.entrySet()) {
            assertTrue(RoleCatalog.canonicalCodes().contains(entry.getKey()), "未知角色: " + entry.getKey());
            for (String cap : entry.getValue().keySet()) {
                assertTrue(allCodes().contains(cap), "未知能力: " + cap);
            }
        }
    }

    private static String section(String sql, String tablePrefix) {
        int start = sql.indexOf("INSERT INTO " + tablePrefix);
        if (start < 0) {
            throw new IllegalStateException("未找到插入段: " + tablePrefix);
        }
        int end = sql.indexOf(';', start);
        return sql.substring(start, end + 1);
    }

    private static Set<String> codes(String section, Pattern pattern) {
        Set<String> out = new HashSet<>();
        Matcher matcher = pattern.matcher(section);
        while (matcher.find()) {
            out.add(matcher.group(1));
        }
        return out;
    }

    private static Set<String> allCodes() {
        Set<String> codes = new HashSet<>(PermissionMatrix.canonicalCapabilities());
        codes.add(PermissionMatrix.CONSOLE_READ);
        codes.add(PermissionMatrix.CONSOLE_WRITE);
        return codes;
    }
}
