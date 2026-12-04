package com.cqwlw.maintenance.auth;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 注解里引用的能力码必须存在于三态矩阵或过渡 console 码，防止删除旧码后留下 500。 */
class RequirePermCodeValidityTest {

    private static final Path MAIN = Paths.get("src/main/java/com/cqwlw/maintenance");
    private static final Pattern ANNOTATION = Pattern.compile("@RequirePerm\\(([^)]*)\\)");
    private static final Pattern CONSTANT = Pattern.compile("PermissionMatrix\\.([A-Z0-9_]+)");

    @Test
    void everyRequirePermReferencesAKnownCode() throws Exception {
        Set<String> valid = new HashSet<>(PermissionMatrix.canonicalCapabilities());
        valid.add(PermissionMatrix.CONSOLE_READ);
        valid.add(PermissionMatrix.CONSOLE_WRITE);

        List<String> invalid = new ArrayList<>();
        try (Stream<Path> files = Files.walk(MAIN)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                Matcher annotation = ANNOTATION.matcher(Files.readString(file));
                while (annotation.find()) {
                    Matcher constant = CONSTANT.matcher(annotation.group(1));
                    while (constant.find()) {
                        String name = constant.group(1);
                        try {
                            Field field = PermissionMatrix.class.getField(name);
                            String code = String.valueOf(field.get(null));
                            if (!valid.contains(code)) {
                                invalid.add(MAIN.relativize(file) + ": " + name + " -> " + code);
                            }
                        } catch (NoSuchFieldException e) {
                            invalid.add(MAIN.relativize(file) + ": " + name + " (no constant)");
                        }
                    }
                }
            }
        }
        assertTrue(invalid.isEmpty(), "无效 @RequirePerm 码:\n" + String.join("\n", invalid));
    }
}
