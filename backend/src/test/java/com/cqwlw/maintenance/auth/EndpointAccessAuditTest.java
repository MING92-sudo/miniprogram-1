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
    private static final Pattern MAPPING_START =
            Pattern.compile("@(Get|Post|Put|Patch|Delete)Mapping\\s*\\(|@RequestMapping\\s*\\(");
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]+)\"");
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
                    Matcher start = MAPPING_START.matcher(lines.get(i));
                    if (!start.find()) {
                        continue;
                    }
                    int end = annotationEnd(lines, i, start.end() - 1);
                    List<String> paths = quoted(String.join("\n", lines.subList(i, end + 1)));
                    if (paths.isEmpty()) {
                        continue;
                    }
                    int method = end + 1;
                    while (method < lines.size() && isAnnotationOrComment(lines.get(method))) {
                        method++;
                    }
                    boolean methodAnnotated = classAnnotated
                            || methodHasRequirePerm(lines, i, end, method);
                    for (String path : paths) {
                        if (methodAnnotated || PublicPaths.isPublic(path)
                                || ServiceGatedPaths.reason(path) != null) {
                            continue;
                        }
                        missing.add(MAIN.relativize(file) + " " + path);
                    }
                }
            }
        }
        assertTrue(missing.isEmpty(), "未声明的端点:\n" + String.join("\n", missing));
    }

    /** 返回注解右括号所在行号；字符串内的括号忽略。 */
    private static int annotationEnd(List<String> lines, int startLine, int openIndex) {
        int depth = 0;
        boolean inString = false;
        for (int i = startLine; i < lines.size(); i++) {
            String line = lines.get(i);
            for (int k = i == startLine ? openIndex : 0; k < line.length(); k++) {
                char c = line.charAt(k);
                if (c == '"') {
                    inString = !inString;
                } else if (!inString && c == '(') {
                    depth++;
                } else if (!inString && c == ')') {
                    depth--;
                    if (depth == 0) {
                        return i;
                    }
                }
            }
        }
        return startLine;
    }

    private static List<String> quoted(String text) {
        List<String> out = new ArrayList<>();
        Matcher matcher = QUOTED.matcher(text);
        while (matcher.find()) {
            out.add(matcher.group(1));
        }
        return out;
    }

    private static boolean methodHasRequirePerm(List<String> lines, int mappingStart, int mappingEnd, int method) {
        for (int i = mappingStart - 1; i >= 0; i--) {
            String line = lines.get(i).trim();
            if (line.startsWith("@RequirePerm")) {
                return true;
            }
            if (!isAnnotationOrComment(line)) {
                break;
            }
        }
        for (int i = mappingEnd + 1; i < method; i++) {
            if (lines.get(i).trim().startsWith("@RequirePerm")) {
                return true;
            }
        }
        return false;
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

    private static boolean isAnnotationOrComment(String raw) {
        String line = raw.trim();
        return line.startsWith("@") || line.startsWith("//") || line.startsWith("*")
                || line.startsWith("/**") || line.isEmpty();
    }
}
