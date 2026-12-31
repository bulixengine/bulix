package io.github.bulixengine.core.l2_document.css.property_grammar;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** 全プロパティの値の見本（WPT の構文と算出値の件のうち、合格しているもの）。 */
public final class PropertySamples {
    private static final Path PARSING = Path.of("core/src/test/resources/wpt/parsing");

    private PropertySamples() { }

    /** プロパティごとの、WPT の構文と算出値の合格の件の値（受理されると分かっている値）。 */
    public static Map<String, Set<String>> accepted() throws IOException {
        Set<String> passing = new HashSet<>();
        for (String line : Files.readAllLines(PARSING.resolve("parsing-passing.txt"), StandardCharsets.UTF_8)) {
            if (!line.isBlank() && !line.startsWith("#")) passing.add(line.trim());
        }
        Map<String, Integer> ordinal = new HashMap<>();
        Map<String, Set<String>> out = new HashMap<>();
        for (String line : Files.readAllLines(PARSING.resolve("cases.tsv"), StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t", -1);
            String file = unescape(f[1]);
            String id = file + "#" + (ordinal.merge(file, 1, Integer::sum) - 1);
            String kind = f[2];
            if (!(kind.equals("valid") || kind.equals("computed")) || !passing.contains(id)) continue;
            String prop = unescape(f[3]), value = unescape(f[4]);
            if (PropertyRegistry.get(prop) == null || value.contains("\n")) continue;
            out.computeIfAbsent(prop, k -> new LinkedHashSet<>()).add(value);
        }
        return out;
    }

    private static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char e = s.charAt(++i);
                sb.append(e == 't' ? '\t' : e == 'n' ? '\n' : e);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
