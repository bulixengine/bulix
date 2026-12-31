package io.github.bulixengine.core.l1_base.text.font;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * カラー字形の覚えの表（BX-365G で fastutil の {@code Long2ObjectOpenHashMap} から替えた {@link LongKeyedCache}）: JDK の表と同じ答えを返し、
 * 上限を超えて足すときだけ全てを捨て、引くときに確保しない。
 */
class LongKeyedCacheTest {

    @Test
    void answersLikeAHashMapForCollidingAndSparseKeys() {
        LongKeyedCache<String> cache = new LongKeyedCache<>(100_000);
        Map<Long, String> expected = new HashMap<>();
        Random r = new Random(7);
        for (int i = 0; i < 20_000; i++) {
            // 字形番号と大きさのビット列の組（ColorGlyphs の鍵の形）と、下位だけ・上位だけが違う鍵を混ぜる
            int gid = r.nextInt(300);
            int sizeBits = Float.floatToIntBits(8f + r.nextInt(40) / 2f);
            long key = switch (i % 3) {
                case 0 -> ((long) gid << 32) | (sizeBits & 0xFFFFFFFFL);
                case 1 -> (long) i;
                default -> (long) i << 40;
            };
            String v = "v" + i;
            cache.put(key, v);
            expected.put(key, v);
        }
        assertEquals(expected.size(), cache.size());
        for (Map.Entry<Long, String> e : expected.entrySet()) assertSame(e.getValue(), cache.get(e.getKey()));
        assertNull(cache.get(-1L));
        assertNull(cache.get(Long.MIN_VALUE));
    }

    @Test
    void zeroAndNegativeKeysAreOrdinaryKeys() {
        LongKeyedCache<String> cache = new LongKeyedCache<>(16);
        assertNull(cache.get(0L), "空の表");
        cache.put(0L, "zero");
        cache.put(-1L, "minus");
        cache.put(Long.MIN_VALUE, "min");
        assertEquals("zero", cache.get(0L));
        assertEquals("minus", cache.get(-1L));
        assertEquals("min", cache.get(Long.MIN_VALUE));
        cache.put(0L, "again");
        assertEquals("again", cache.get(0L), "同じ鍵は置き換える");
        assertEquals(3, cache.size());
    }

    @Test
    void addingANewKeyBeyondTheLimitDropsEverythingFirst() {
        LongKeyedCache<Integer> cache = new LongKeyedCache<>(4_097); // ColorGlyphs の上限（4,096 件を超えたら捨てる）
        for (int i = 0; i < 4_097; i++) cache.put(i, i);
        assertEquals(4_097, cache.size());
        cache.put(5L, -5); // 既にある鍵の置き換えは捨てない
        assertEquals(4_097, cache.size());
        assertEquals(-5, cache.get(5L));

        cache.put(100_000L, 1); // 上限を超える新しい鍵
        assertEquals(1, cache.size(), "足す前に全てを捨てた");
        assertEquals(1, cache.get(100_000L));
        assertNull(cache.get(5L));
        for (int i = 0; i < 10; i++) cache.put(i, i); // 捨てた後も同じ器で使える
        assertEquals(11, cache.size());
        assertEquals(9, cache.get(9L));
    }

    @Test
    void lookupsDoNotAllocate() {
        LongKeyedCache<String> cache = new LongKeyedCache<>(4_097);
        for (int i = 0; i < 1_000; i++) cache.put(((long) i << 32) | 0x41200000L, "g" + i);
        var mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long sum = 0;
        for (int round = 0; round < 50; round++) for (int i = 0; i < 1_000; i++) sum += cache.get(((long) i << 32) | 0x41200000L).length();
        long before = mx.getCurrentThreadAllocatedBytes();
        for (int round = 0; round < 200; round++) for (int i = 0; i < 1_000; i++) sum += cache.get(((long) i << 32) | 0x41200000L).length();
        long allocated = mx.getCurrentThreadAllocatedBytes() - before;
        assertEquals(true, sum > 0);
        assertEquals(true, allocated < 4_096, "20 万回の引きで確保が " + allocated + " B（鍵を箱に詰めない）");
    }

    @Test
    void rejectsNullValuesAndBadLimits() {
        assertThrows(NullPointerException.class, () -> new LongKeyedCache<String>(4).put(1L, null));
        assertThrows(IllegalArgumentException.class, () -> new LongKeyedCache<String>(0));
    }
}
