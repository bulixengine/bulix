package io.github.bulixengine.spi.gpu;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.bulixengine.spi.gpu.description.DirtyRanges;
import org.junit.jupiter.api.Test;

import java.util.Random;

/**
 * GPU バッファの未転送の範囲は {@link DirtyRanges} の 1 か所（BX-357 C3。GL と Vulkan のバッファが同じ記録・併合・消去を持っていた）。
 * 印が無ければ毎回全体、長さ 0 の印でも以後は範囲だけ、範囲は全ての面へ併合し、写した面の範囲だけを消す。
 */
class DirtyRangesTest {

    private static String range(DirtyRanges d, int seg) {
        long r = d.pending(seg);
        return r < 0 ? "-" : DirtyRanges.offset(r) + "+" + DirtyRanges.length(r);
    }

    @Test
    void withoutMarksEveryFlushCopiesTheWholeBuffer() {
        DirtyRanges d = new DirtyRanges(3, 256);
        assertEquals("0+256", range(d, 1));
        d.flushed(1);
        assertEquals("0+256", range(d, 1), "範囲を知らない使い手には毎回全体");
    }

    @Test
    void aZeroLengthMarkSwitchesToExplicitRanges() {
        DirtyRanges d = new DirtyRanges(2, 256);
        d.mark(100, 0);
        assertEquals("-", range(d, 0), "長さ 0 でも以後は印の範囲だけ（写すものは無い）");
        assertEquals("-", range(d, 1));
    }

    @Test
    void rangesMergeIntoEverySegmentAndClearOnlyWhereFlushed() {
        DirtyRanges d = new DirtyRanges(3, 256);
        d.mark(64, 16);
        d.mark(8, 8);
        assertEquals("8+72", range(d, 0), "2 つの印は 1 つの範囲に併合");
        d.flushed(0);
        assertEquals("-", range(d, 0));
        assertEquals("8+72", range(d, 1), "他の面の未転送の範囲は残る");
        d.mark(200, 56);
        assertEquals("200+56", range(d, 0));
        assertEquals("8+248", range(d, 2), "写していない面は前の範囲と併合");
    }

    @Test
    void marksOutsideTheBufferAreRejected() {
        DirtyRanges d = new DirtyRanges(1, 16);
        assertThrows(IllegalArgumentException.class, () -> d.mark(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> d.mark(0, -1));
        assertThrows(IllegalArgumentException.class, () -> d.mark(8, 9));
        d.mark(0, 16);
        assertEquals("0+16", range(d, 0));
    }

    /**
     * 持ち越した範囲で写した結果が、全体を写し直した結果と同じ（ゼロから作った結果との比較。cross-frame-state.txt の CARRY）。CPU 側の写しを
     * 乱数で書き換えては印を付け、リングの面を順に（GL・Vulkan のフレームと同じく）写す。写した直後の面は、毎回全体を写した面と一致する。
     */
    @Test
    void randomWritesThroughTheRingMatchAFullCopyOnEverySegment() {
        Random r = new Random(7);
        for (int ring : new int[]{1, 3}) {
            int size = 97;
            byte[] shadow = new byte[size];
            byte[][] segs = new byte[ring][size];
            DirtyRanges d = new DirtyRanges(ring, size);
            for (int frame = 0; frame < 200; frame++) {
                boolean marking = frame >= 20; // 初めの 20 フレームは印を付けない使い手（毎回全体を写す）
                if (frame == 20) d.mark(0, size); // 印を付け始める使い手は、まず全体に印を付ける
                int writes = r.nextInt(4);
                for (int w = 0; w < writes; w++) {
                    int off = r.nextInt(size), len = r.nextInt(size - off + 1);
                    for (int k = off; k < off + len; k++) shadow[k] = (byte) r.nextInt();
                    if (marking) d.mark(off, len);
                }
                int seg = frame % ring;
                long range = d.pending(seg);
                if (range >= 0) {
                    int off = DirtyRanges.offset(range), len = DirtyRanges.length(range);
                    System.arraycopy(shadow, off, segs[seg], off, len);
                    d.flushed(seg);
                }
                assertArrayEquals(shadow, segs[seg], "ring=" + ring + " frame=" + frame);
            }
        }
    }
}
