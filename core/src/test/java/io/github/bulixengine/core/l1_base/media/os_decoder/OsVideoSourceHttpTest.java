package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.HttpByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HTTP の動画の入力の組み立て（{@link OsVideoSource#overHttp}）: 続きを裏で取り、途中の失敗で動画を終わりにしない（BX-368 の実機の操作の  V-5）。 */
class OsVideoSourceHttpTest {
    private static final int CHUNK = 4096;

    @Test
    void theNextChunkIsRequestedWhileTheFirstIsPlayingAndAFailureInTheMiddleIsRetried() throws Exception {
        byte[] file = new byte[CHUNK * 5 + 77];
        for (int i = 0; i < file.length; i++) file[i] = (byte) (i * 31 >> 3);
        CountDownLatch second = new CountDownLatch(1);
        AtomicBoolean failed = new AtomicBoolean();
        HttpByteSource.RangeStreamer good = OsVideoSourceContract.server(file);
        MediaReader r = new MediaReader(OsVideoSource.overHttp("https://media.test/a.mp4", (url, max, range, consumer) -> {
            if (range.startsWith("bytes=" + CHUNK + "-")) second.countDown();
            if (range.startsWith("bytes=" + 2 * CHUNK + "-") && failed.compareAndSet(false, true)) throw new IOException("connection reset");
            good.streamRange(url, max, range, consumer);
        }, Long.MAX_VALUE), CHUNK, 8);
        r.u8(0);
        assertTrue(second.await(10, TimeUnit.SECONDS), "最初の塊を読んだだけで、次の塊を頼む");
        byte[] all = new byte[file.length];
        r.readFully(0, all, 0, all.length);
        assertArrayEquals(file, all);
        assertTrue(failed.get());
        r.close();
    }
}
