package io.github.bulixengine.core.l3_layout.fragment;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 1 つの整数に詰めた鍵の印（BX-399E）: 番人は詰めた印を 1 つずつ数え、1 つずつ替える。印は、詰めた型が持つ整数の定数（名前 → 占めるビット）で、
 * 定数を足せば自動で対象になる。
 */
public final class PackedFlags {
    /** 印を詰めた欄（{@code 型#欄}）。 */
    private static final Set<String> PACKED = Set.of("FlowEntry#state", "ConstraintSpace#flags");

    private PackedFlags() {
    }

    /** 型 {@code owner} の欄 {@code field} に詰めた印（詰めた欄でなければ空）。 */
    public static Map<String, Integer> of(Class<?> owner, String field) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (!PACKED.contains(owner.getSimpleName() + "#" + field)) return out;
        int seen = 0;
        for (Field f : owner.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || !Modifier.isFinal(f.getModifiers()) || f.getType() != int.class) continue;
            try {
                f.setAccessible(true);
                int mask = f.getInt(null);
                if ((seen & mask) != 0) throw new AssertionError(owner + " の印 " + f.getName() + " がほかの印と重なる");
                seen |= mask;
                out.put(f.getName(), mask);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
        return out;
    }
}
