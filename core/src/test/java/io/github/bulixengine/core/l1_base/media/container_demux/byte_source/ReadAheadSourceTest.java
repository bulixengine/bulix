package io.github.bulixengine.core.l1_base.media.container_demux.byte_source;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HTTP の動画の先読みと取り直し（{@link ReadAheadSource}。BX-368）。裏の仕事は手で動かし、時刻に依らない。 */
class ReadAheadSourceTest {
    private static final int BLOCK = 16;

    private final byte[] data = new byte[BLOCK * 8 + 5];
    private final List<Long> requests = new ArrayList<>();
    private final ArrayDeque<Runnable> background = new ArrayDeque<>();
    private int failures;
    private boolean closed;

    ReadAheadSourceTest() {
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i * 7);
    }

    private final ByteSource server = new ByteSource() {
        @Override public long length() { return data.length; }

        @Override
        public int read(long pos, byte[] dst, int off, int len) throws IOException {
            requests.add(pos);
            if (failures > 0) {
                failures--;
                throw new IOException("HTTP 503");
            }
            return ByteSource.of(data).read(pos, dst, off, len);
        }

        @Override public void close() { closed = true; }
    };

    private void runBackground() {
        while (!background.isEmpty()) background.poll().run();
    }

    @Test
    void theNextBlocksAreFetchedBeforeTheReaderNeedsThem() throws IOException {
        ReadAheadSource src = new ReadAheadSource(server, background::add);
        byte[] buf = new byte[BLOCK];
        List<Byte> got = new ArrayList<>();
        for (long pos = 0; pos < data.length; pos += BLOCK) {
            int before = requests.size();
            int n = src.read(pos, buf, 0, (int) Math.min(BLOCK, data.length - pos));
            if (pos > 0) assertEquals(before, requests.size(), "塊 " + pos + " は先に取ってある（読むスレッドは要求しない）");
            for (int i = 0; i < n; i++) got.add(buf[i]);
            assertTrue(background.size() <= ReadAheadSource.AHEAD);
            runBackground();
        }
        assertEquals(data.length, got.size());
        for (int i = 0; i < data.length; i++) assertEquals(data[i], got.get(i), "位置 " + i);
        assertEquals(9, requests.size(), "同じ塊を 2 度取らず、終わりの先を求めない: " + requests);
    }

    @Test
    void readAheadSurvivesAJumpToTheIndexAtTheEnd() throws IOException {
        ReadAheadSource src = new ReadAheadSource(server, background::add);
        byte[] buf = new byte[BLOCK];
        src.read(0, buf, 0, BLOCK);
        runBackground();
        src.read(BLOCK * 7, buf, 0, BLOCK); // 末尾の moov
        runBackground();
        int before = requests.size();
        assertEquals(BLOCK, src.read(BLOCK, buf, 0, BLOCK));
        assertEquals(before, requests.size(), "頭の続きは残っている");
        assertArrayEquals(Arrays.copyOfRange(data, BLOCK, 2 * BLOCK), buf);
    }

    @Test
    void aFailureInTheMiddleIsRetriedButTheFirstReadIsNot() throws IOException {
        ReadAheadSource src = new ReadAheadSource(server, background::add, 0, 0);
        byte[] buf = new byte[BLOCK];
        failures = 1;
        assertThrows(IOException.class, () -> src.read(0, buf, 0, BLOCK), "開けない URL は取り直さない");
        assertEquals(1, requests.size());

        src.read(0, buf, 0, BLOCK);
        failures = 2;
        runBackground(); // 裏の取得が 2 度失敗し、3 度目で取れる
        assertEquals(BLOCK, src.read(BLOCK, buf, 0, BLOCK));
        assertArrayEquals(Arrays.copyOfRange(data, BLOCK, 2 * BLOCK), buf);

        failures = Integer.MAX_VALUE;
        runBackground();
        assertEquals(BLOCK, src.read(2 * BLOCK, buf, 0, BLOCK), "失敗の前に取れた塊");
        runBackground();
        assertThrows(IOException.class, () -> src.read(3 * BLOCK, buf, 0, BLOCK), "取り直しても取れなければ失敗を伝える");
        failures = 0;
        assertEquals(BLOCK, src.read(3 * BLOCK, buf, 0, BLOCK), "後で直れば読める");
    }

    @Test
    void closingDropsTheReadAhead() throws IOException {
        ReadAheadSource src = new ReadAheadSource(server, background::add);
        src.read(0, new byte[BLOCK], 0, BLOCK);
        src.close();
        runBackground();
        assertEquals(List.of(0L), requests, "閉じた後に取得を始めない");
        assertTrue(closed);
    }

    /** 不具合（BX-389）: 先読みのスレッドを始められないと読みが失敗し、次にその位置を読むと、動かない先読みを待ち続けた。 */
    @Test
    void aRefusedReadAheadDoesNotStopTheReader() throws IOException {
        ReadAheadSource src = new ReadAheadSource(server, task -> {
            throw new java.util.concurrent.RejectedExecutionException("始められない");
        });
        byte[] buf = new byte[BLOCK];
        for (long pos = 0; pos + BLOCK <= data.length; pos += BLOCK) {
            assertEquals(BLOCK, src.read(pos, buf, 0, BLOCK));
            assertArrayEquals(Arrays.copyOfRange(data, (int) pos, (int) pos + BLOCK), buf);
        }
    }

    /** 閉じた後の読みは投げ、先読みを始め直さない。2 度閉じてよい。 */
    @Test
    void aClosedSourceStartsNoReadAhead() throws IOException {
        ReadAheadSource src = new ReadAheadSource(server, background::add);
        src.read(0, new byte[BLOCK], 0, BLOCK);
        background.clear();
        src.close();
        src.close();
        assertTrue(closed);
        assertThrows(IOException.class, () -> src.read(BLOCK, new byte[BLOCK], 0, BLOCK));
        assertEquals(0, background.size());
    }
}
