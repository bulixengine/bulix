package io.github.bulixengine.core.l1_base.primitives.offheap_memory;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** 64 バイト境界に揃ったオフヒープの {@code float} 列（BX-357 B6 で {@code OffHeapColumns.Floats} を畳んだ唯一の列）。 */
class OffHeapFloatColumnTest {

    @Test
    void floatsRoundTripAreAlignedAndZeroed() {
        OffHeapFloatColumn f = new OffHeapFloatColumn(1000);
        assertTrue(f.isAligned());
        assertEquals(0f, f.get(0));
        assertEquals(0f, f.get(999));
        for (int i = 0; i < 1000; i++) f.set(i, i * 0.5f);
        for (int i = 0; i < 1000; i++) assertEquals(i * 0.5f, f.get(i));
        f.fill(7f);
        assertEquals(7f, f.get(500));
    }

    @Test
    void neighbouringElementsDoNotBleed() {
        OffHeapFloatColumn f = new OffHeapFloatColumn(4);
        f.set(1, Float.intBitsToFloat(0xFFFFFFFF));
        assertEquals(0f, f.get(0));
        assertEquals(0f, f.get(2));
    }

    @Test
    void outOfRangeThrows() {
        OffHeapFloatColumn f = new OffHeapFloatColumn(4);
        assertThrows(IndexOutOfBoundsException.class, () -> f.get(4));
        assertThrows(IndexOutOfBoundsException.class, () -> f.set(-1, 1f));
        assertThrows(IndexOutOfBoundsException.class, () -> new OffHeapFloatColumn(2).get(2));
    }

    @Test
    void bulkCopyMatches() {
        OffHeapFloatColumn f = new OffHeapFloatColumn(37);
        float[] src = new float[37];
        for (int i = 0; i < 37; i++) src[i] = i * 1.25f;
        f.copyFrom(src, 37);
        for (int i = 0; i < 37; i++) assertEquals(src[i], f.get(i));
    }

    @Test
    void zeroLengthAndHugeSizeAreHandled() {
        assertEquals(0, new OffHeapFloatColumn(0).length());
        assertThrows(IllegalArgumentException.class, () -> new OffHeapFloatColumn(Integer.MAX_VALUE));
    }

    @Test
    void prefixCopyMovesOnlyTheHeadAndChecksBothLengths() {
        OffHeapFloatColumn src = new OffHeapFloatColumn(5);
        for (int i = 0; i < 5; i++) src.set(i, i + 1f);
        OffHeapFloatColumn dst = new OffHeapFloatColumn(8);
        dst.fill(Float.NaN);
        dst.copyPrefixFrom(src, 3);
        assertEquals(1f, dst.get(0));
        assertEquals(3f, dst.get(2));
        assertTrue(Float.isNaN(dst.get(3)), "写した頭の後ろはそのまま");
        dst.copyPrefixFrom(src, 0);
        assertThrows(IndexOutOfBoundsException.class, () -> dst.copyPrefixFrom(src, 6), "元より長い");
        assertThrows(IndexOutOfBoundsException.class, () -> new OffHeapFloatColumn(2).copyPrefixFrom(src, 3), "先より長い");
    }
}
