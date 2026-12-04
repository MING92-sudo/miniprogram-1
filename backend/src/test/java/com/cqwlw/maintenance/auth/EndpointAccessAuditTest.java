package com.cqwlw.maintenance.auth;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 安全网：每个 HTTP 映射必须命中 @RequirePerm、公开路径或服务层白名单。 */
class EndpointAccessAuditTest {

    private static final Path MAIN = Paths.get("src/main/java/com/cqwlw/maintenance");
    private static final Pattern MAPPING = Pattern.compile("@(Get|Post|Put|Patch|Delete)Mapping\\(\"([^\"]+)\"\\)");
    private static final Pattern CLASS_DECL = Pattern.compile("\\bpublic\\s+(final\\s+)?class\\s+\\w+");

    @Test
    void everyEndpointIsDeclaredOrWhitelisted() throws Exception {
        List<String> missing = new ArrayList<>();
        try (Stream<Path> files = Files.walk(MAIN)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                List<String> lines = Files.readAllLines(file);
                if (lines.stream().noneMatch(line -> line.contains("@RestController"))) {
                    continue;
                }
                boolean classAnnotated = classHasRequirePerm(lines);
                for (int i = 0; i < lines.size(); i++) {
                    Matcher matcher = MAPPING.matcher(lines.get(i));
                    if (!matcher.find()) {
                        continue;
                    }
                    String path = matcher.group(2);
                    if (classAnnotated || methodHasRequirePerm(lines, i)
                            || PublicPaths.isPublic(path) || ServiceGatedPaths.reason(path) != null) {
                        continue;
                    }
                    missing.add(MAIN.relativize(file) + " " + path);
                }
            }
        }
        assertTrue(missing.isEmpty(), "未声明的端点:\n" + String.join("\n", missing));
    }

    private static boolean methodHasRequirePerm(List<String> lines, int mappingIndex) {
        int method = mappingIndex + 1;
        while (method < lines.size() && isAnnotationOrComment(lines.get(method))) {
            method++;
        }
        for (int i = method - 1; i >= 0 && method - i <= 15; i--) {
            String line = lines.get(i).trim();
            if (line.startsWith("@RequirePerm")) {
                return true;
            }
            if (!isAnnotationOrComment(line)) {
                return false;
            }
        }
        return false;
    }

    private static boolean isAnnotationOrComment(String raw) {
        String line = raw.trim();
        return line.startsWith("@") || line.startsWith("//") || line.startsWith("*")
                || line.startsWith("/**") || line.isEmpty();
    }

    private static boolean classHasRequirePerm(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (!CLASS_DECL.matcher(lines.get(i)).find()) {
                continue;
            }
            for (int j = i - 1; j >= 0 && i - j <= 15; j--) {
                String line = lines.get(j).trim();
                if (line.startsWith("@RequirePerm")) {
                    return true;
                }
                if (!isAnnotationOrComment(line)) {
                    return false;
                }
            }
            return false;
        }
        return false;
    }
}
