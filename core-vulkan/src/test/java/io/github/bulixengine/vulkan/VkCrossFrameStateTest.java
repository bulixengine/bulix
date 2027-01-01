package io.github.bulixengine.vulkan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 前のフレームから持ち越す状態の表（{@code core/src/test/resources/architecture_guards/cross-frame-state.txt}）を Vulkan の型で見る（計画書 §3.8 BX-259 ⑤）。
 * {@code :core} の {@code CrossFrameStateRatchetTest}（Java 21）は Java 25 のこのモジュールの型をリフレクションで読めないので、同じ規則の
 * ①表の欄が型にある・見張る型の欄が全部表にある ②名前が増分・キャッシュの形の型に型の行がある ③名前が持ち越しの形の欄が表にある を
 * ここで見る（規則の正は {@code CrossFrameStateRatchetTest} の {@code INCREMENTAL_TYPE_NAME}・{@code CARRY_FIELD_NAME}）。
 */
class VkCrossFrameStateTest {
    private static final Path TABLE = Path.of("core/src/test/resources/architecture_guards/cross-frame-state.txt");
    private static final Path MAIN = Path.of("core-vulkan/src/main/java/io/github/bulixengine");
    private static final String PKG = "io.github.bulixengine.";
    private static final Pattern INCREMENTAL_TYPE_NAME = Pattern.compile(
            "[A-Za-z]*(Cache|Memo|Damage|Retain|Ledger|Invalidation|Reuse|Dirty)[A-Za-z]*|Prev[A-Z][A-Za-z]*");
    private static final Pattern CARRY_FIELD_NAME = Pattern.compile(
            "(prev|last|seen|painted|walked|retained)[A-Z0-9_].*|prev|last|.*(Cache|Memo|Damage|Retain|Ledger).*");

    private static Set<String> instanceFields(String type) throws ClassNotFoundException {
        Class<?> c = Class.forName(PKG + type.replace('/', '.'), false, VkCrossFrameStateTest.class.getClassLoader());
        Set<String> out = new TreeSet<>();
        for (Field f : c.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) continue;
            out.add(f.getName());
        }
        return out;
    }

    @Test
    void vulkanTypesFollowTheCrossFrameStateTable() throws IOException {
        Map<String, Set<String>> covered = new TreeMap<>();
        Set<String> watched = new TreeSet<>();
        for (String line : Files.readAllLines(TABLE, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] cols = line.split("\\|");
            String key = cols[0].trim();
            if (!key.startsWith("vulkan/")) continue;
            int hash = key.indexOf('#');
            String type = hash < 0 ? key : key.substring(0, hash);
            List<String> fields = hash < 0 ? (cols[2].trim().equals("-") ? List.of() : Arrays.asList(cols[2].trim().split("\\s+")))
                    : Arrays.asList(key.substring(hash + 1).split(","));
            covered.computeIfAbsent(type, k -> new TreeSet<>()).addAll(fields);
            if (hash < 0) watched.add(type);
        }
        List<String> bad = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : covered.entrySet()) {
            Set<String> actual;
            try {
                actual = instanceFields(e.getKey());
            } catch (ClassNotFoundException ex) {
                bad.add(e.getKey() + ": 表にあるが型が無い（消したら表からも外す）");
                continue;
            }
            for (String f : e.getValue()) if (!actual.contains(f)) bad.add(e.getKey() + "#" + f + ": 表にあるが型に無い欄");
            if (watched.contains(e.getKey())) {
                for (String f : actual) if (!e.getValue().contains(f)) bad.add(e.getKey() + "#" + f + ": 見張る型の欄が表に無い");
            }
        }
        List<String> types = new ArrayList<>();
        try (Stream<Path> files = Files.walk(MAIN)) {
            files.filter(p -> p.toString().endsWith(".java"))
                    .forEach(p -> types.add(MAIN.relativize(p).toString().replace('\\', '/').replace(".java", "")));
        }
        for (String type : types) {
            String simple = type.substring(type.lastIndexOf('/') + 1);
            if (INCREMENTAL_TYPE_NAME.matcher(simple).matches() && !watched.contains(type)) bad.add(type + ": 名前が増分・キャッシュの形の型に型の行が無い");
            Set<String> fields;
            try {
                fields = instanceFields(type);
            } catch (ClassNotFoundException ex) {
                continue;
            }
            Set<String> have = covered.getOrDefault(type, Set.of());
            for (String f : fields) {
                if (CARRY_FIELD_NAME.matcher(f).matches() && !have.contains(f)) bad.add(type + "#" + f + ": 名前が持ち越しの形の欄が表に無い");
            }
        }
        assertEquals(List.of(), bad, "前のフレームから持ち越す状態の表（cross-frame-state.txt）と Vulkan の型が合わない");
    }
}
