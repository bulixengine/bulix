package io.github.bulixengine.core.l2_document.css.css_syntax;

import io.github.bulixengine.core.l2_document.css.animation.MotionTable;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 補間の書き手の下書きの表（BX-365G で fastutil の {@code Int2ObjectOpenHashMap} から替えた {@link IntKeyedTable}）: 置く・消すを混ぜても
 * JDK の表と同じ答えを返し（消した後の詰め直しで項を見失わない）、引く・置く・消すときに確保しない。
 */
class IntKeyedTableTest {

    @Test
    void mixedPutsAndRemovesAnswerLikeAHashMap() {
        Random r = new Random(11);
        IntKeyedTable<String> table = new IntKeyedTable<>();
        Map<Integer, String> expected = new HashMap<>();
        for (int step = 0; step < 200_000; step++) {
            // 補間の鍵の形（要素の番号・疑似要素の印 1<<30・1<<29 を足した番号）に、狭い範囲の衝突を混ぜる
            int handle = r.nextInt(step % 2 == 0 ? 64 : 5_000);
            int key = switch (r.nextInt(3)) {
                case 0 -> handle;
                case 1 -> handle | MotionTable.KEY_BEFORE;
                default -> handle | MotionTable.KEY_AFTER;
            };
            if (r.nextInt(5) < 2) {
                assertEquals(expected.remove(key), table.remove(key), "消す " + key);
            } else {
                String v = "v" + step;
                assertEquals(expected.put(key, v), table.put(key, v), "置く " + key);
            }
            if (step % 997 == 0) {
                assertEquals(expected.size(), table.size());
                for (Map.Entry<Integer, String> e : expected.entrySet()) assertSame(e.getValue(), table.get(e.getKey()));
            }
        }
        assertEquals(expected.size(), table.size());
        for (Map.Entry<Integer, String> e : expected.entrySet()) assertSame(e.getValue(), table.get(e.getKey()));
        int[] sorted = expected.keySet().stream().mapToInt(Integer::intValue).sorted().toArray();
        assertArrayEquals(sorted, table.sortedKeys());
    }

    @Test
    void zeroNegativeAndMissingKeys() {
        IntKeyedTable<String> table = new IntKeyedTable<>(2);
        assertNull(table.get(0));
        assertNull(table.remove(0), "空の表から消しても何もしない");
        table.put(0, "zero");
        table.put(-1, "minus");
        table.put(Integer.MIN_VALUE, "min");
        assertEquals("zero", table.get(0));
        assertEquals("minus", table.get(-1));
        assertTrue(table.containsKey(Integer.MIN_VALUE));
        assertFalse(table.containsKey(1));
        assertNull(table.remove(7));
        assertEquals(3, table.size());
        assertArrayEquals(new int[] {Integer.MIN_VALUE, -1, 0}, table.sortedKeys());
        table.clear();
        assertTrue(table.isEmpty());
        assertNull(table.get(0));
        assertEquals(0, table.sortedKeys().length);
        table.put(5, "again");
        assertEquals("again", table.get(5), "消した後も同じ器で使える");
    }

    @Test
    void removingFromAWrappedRunKeepsEveryOtherKeyReachable() {
        // 同じ番地に集まる鍵を器の端をまたいで並べ、途中を消しても残りを引ける（詰め直しの境界）
        IntKeyedTable<Integer> table = new IntKeyedTable<>(4);
        int[] keys = new int[40];
        for (int i = 0; i < keys.length; i++) keys[i] = i * 1_048_576; // 下位のビットが同じ鍵
        for (int k : keys) table.put(k, k);
        for (int i = 0; i < keys.length; i += 3) assertEquals(keys[i], table.remove(keys[i]));
        for (int i = 0; i < keys.length; i++) {
            if (i % 3 == 0) assertNull(table.get(keys[i]));
            else assertEquals(keys[i], table.get(keys[i]));
        }
        int[] rest = Arrays.stream(keys).filter(k -> (k / 1_048_576) % 3 != 0).toArray();
        assertArrayEquals(rest, table.sortedKeys());
    }

    @Test
    void lookupsPutsAndRemovesOfKnownKeysDoNotAllocate() {
        IntKeyedTable<String> table = new IntKeyedTable<>(2_000);
        String v = "v";
        for (int i = 0; i < 1_000; i++) table.put(i | MotionTable.KEY_BEFORE, v);
        var mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        for (int round = 0; round < 50; round++) churn(table, v);
        long before = mx.getCurrentThreadAllocatedBytes();
        for (int round = 0; round < 200; round++) churn(table, v);
        long allocated = mx.getCurrentThreadAllocatedBytes() - before;
        assertEquals(1_000, table.size());
        assertTrue(allocated < 4_096, "置く・消す・引くを 60 万回で確保が " + allocated + " B（鍵を箱に詰めない）");
    }

    private static void churn(IntKeyedTable<String> table, String v) {
        for (int i = 0; i < 1_000; i++) {
            int key = i | MotionTable.KEY_BEFORE;
            table.remove(key);
            table.put(key, v);
            if (table.get(key) != v) throw new AssertionError();
        }
    }

    @Test
    void rejectsNullValues() {
        assertThrows(NullPointerException.class, () -> new IntKeyedTable<String>().put(1, null));
    }
}
