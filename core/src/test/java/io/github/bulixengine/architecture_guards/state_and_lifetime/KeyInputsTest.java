package io.github.bulixengine.architecture_guards.state_and_lifetime;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.ChunkKeys;
import io.github.bulixengine.core.l3_layout.PackedFlags;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 記憶の鍵の入力が、理由の無いまま増えないこと（BX-399E）: 鍵の型の欄を反射で集め、{@code key-inputs.txt} の表と 1 つずつ照らす。欄を足す・名前を変える・
 * 型を足すと、表に「何を決めるか・ほかの入力から引けない理由」を書くまで落ちる。1 つの整数に詰めた印も 1 つずつ数える（{@link PackedFlags}）。
 *
 * <p>欄を比べているかは {@code ChunkKeyFieldsTest} と {@link KeyEqualsFieldsTest}、比べるべき値が鍵にあるかは {@code ContainerStyleSweepTest} が見る。</p>
 */
class KeyInputsTest {
    /** 表の 1 つの型。 */
    private record Row(int count, Set<String> inputs, Set<String> outputs) { }

    private static final String BASE = "io.github.bulixengine.";

    @Test
    void everyKeyInputHasAReason() throws IOException {
        Map<String, Row> table = table();
        Map<String, Class<?>> types = new LinkedHashMap<>();
        for (String root : List.of("io/github/bulixengine/core")) {
            for (Class<?> t : ClassRefs.types(root)) types.put(t.getName().substring(BASE.length()).replace('$', '.'), t);
        }
        List<String> wrong = new ArrayList<>();
        types.forEach((name, t) -> {
            if (!table.containsKey(name) && !Modifier.isAbstract(t.getModifiers()) && !t.isEnum() && (t.getSimpleName().endsWith("Key") || ChunkKeys.is(t))) {
                wrong.add(name + ": 鍵の型が表に無い " + inputs(t));
            }
        });
        int total = 0;
        for (Map.Entry<String, Row> e : table.entrySet()) {
            Class<?> t = types.get(e.getKey());
            Row row = e.getValue();
            if (t == null) {
                wrong.add(e.getKey() + ": 表の型がもう無い");
                continue;
            }
            Set<String> now = inputs(t), listed = new TreeSet<>(row.inputs);
            listed.addAll(row.outputs);
            for (String f : now) if (!listed.contains(f)) wrong.add(e.getKey() + "#" + f + ": 表に無い入力（ほかの入力から引けないかを先に確かめる）");
            for (String f : listed) if (!now.contains(f)) wrong.add(e.getKey() + "#" + f + ": 表の欄がもう無い");
            if (row.count != row.inputs.size()) wrong.add(e.getKey() + ": 書いた数 " + row.count + " と入力の数 " + row.inputs.size() + " が違う");
            total += row.inputs.size();
        }
        int sum = total;
        assertAll(() -> assertEquals("", String.join("\n", wrong), "鍵の入力と key-inputs.txt の違い"),
                () -> assertTrue(table.size() > 30 && sum > 150, "表を読めていない: " + table.size() + " 型 " + sum + " 個"));
    }

    /** 型の欄（上位の型の欄も。詰めた整数は印ごと）。 */
    private static Set<String> inputs(Class<?> t) {
        Set<String> out = new TreeSet<>();
        for (Class<?> c = t; c.getName().startsWith(BASE); c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                Map<String, Integer> bits = PackedFlags.of(c, f.getName());
                if (bits.isEmpty()) out.add(f.getName());
                else out.addAll(bits.keySet());
            }
        }
        return out;
    }

    private Map<String, Row> table() throws IOException {
        Map<String, Row> out = new LinkedHashMap<>();
        Row at = null;
        try (var in = new BufferedReader(new InputStreamReader(getClass().getResourceAsStream("/architecture_guards/key-inputs.txt"), StandardCharsets.UTF_8))) {
            for (String l; (l = in.readLine()) != null; ) {
                if (l.isBlank() || l.startsWith("# ") || l.equals("#")) continue;
                String[] p = l.split("\\|", 2);
                if (p.length < 2 || p[1].isBlank()) throw new IOException("理由が無い: " + l);
                String name = p[0].trim();
                if (name.startsWith("#") || name.startsWith("-")) {
                    if (at == null || !(name.startsWith("#") ? at.inputs : at.outputs).add(name.substring(1))) throw new IOException("型の前か、2 度書いた: " + l);
                    continue;
                }
                String[] n = name.split("=", 2);
                at = new Row(Integer.parseInt(n[1].trim()), new TreeSet<>(), new TreeSet<>());
                if (out.put(n[0].trim(), at) != null) throw new IOException("2 度書いた: " + l);
            }
        }
        return out;
    }
}
