package io.github.bulixengine.core.l1_base.media.container_demux.byte_source;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;

/**
 * 応答の遅い入力（HTTP）の、続きの塊の先読みと取り直し（BX-368）。{@link MediaReader} が塊を 1 つ読むたびに次の {@link #AHEAD} 塊を裏の
 * スレッドで取っておくので、復号のスレッドは塊の境目で応答を待たない（以前は映像の包みが尽きかけてから同じスレッドで取り、配信元の応答が
 * 映像の先読みより長いと境目ごとに止まった）。1 度でも読めた入力の失敗は、間を置いて {@code retryWaits} の数だけ取り直す（以前は 1 度の失敗で
 * 動画を終わりにした）。最初の読みの失敗は取り直さない（無い・許されない URL）。
 *
 * <p>読むのは 1 本のスレッド。元の入力の {@code read} は裏のスレッドからも同時に呼ぶ。覚えるのは {@link #KEPT} 塊まで。</p>
 */
public final class ReadAheadSource implements ByteSource {
    /** 先に取っておく塊の数。 */
    static final int AHEAD = 2;
    /** 使われていない先読みを覚える数（頭を読んで末尾の索引へ跳び、頭の続きへ戻る読み方で捨てない）。 */
    static final int KEPT = 4;

    private final ByteSource source;
    private final Executor executor;
    private final long[] retryWaits;
    /** 先読みの塊（位置 → 取得。読むスレッドだけが触る）。 */
    private final Map<Long, FutureTask<byte[]>> blocks = new LinkedHashMap<>();
    private final Object lock = new Object();
    private int blockBytes;
    private volatile boolean worked;
    private volatile boolean closed;

    /**
     * @param executor   先読みを動かす実行器（待つ仕事なので、描画と論理のスレッドの外。{@code RejectedExecutionException} なら先読みしない）
     * @param retryWaits 取り直す前に待つ時間（ミリ秒。数が取り直す回数）
     */
    public ReadAheadSource(ByteSource source, Executor executor, long... retryWaits) {
        this.source = source;
        this.executor = executor;
        this.retryWaits = retryWaits.clone();
    }

    @Override
    public long length() throws IOException {
        return source.length();
    }

    /** 閉じた後は投げる（先読みを始め直さない）。 */
    @Override
    public int read(long pos, byte[] dst, int off, int len) throws IOException {
        if (closed) throw new IOException("閉じた入力");
        FutureTask<byte[]> ready = blocks.remove(pos);
        byte[] got = ready != null ? take(ready) : null;
        int n;
        if (got != null && got.length > 0) {
            n = Math.min(len, got.length);
            System.arraycopy(got, 0, dst, off, n);
        } else n = readRetrying(pos, dst, off, len);
        worked = true;
        blockBytes = Math.max(blockBytes, len);
        if (n == len) readAhead(pos + len);
        return n;
    }

    /** {@code pos} から続く塊のうち、まだ頼んでいないものを頼む。 */
    private void readAhead(long pos) throws IOException {
        long end = source.length();
        for (int i = 0; i < AHEAD; i++, pos += blockBytes) {
            if (end != UNKNOWN && pos >= end) return;
            if (blocks.containsKey(pos)) continue;
            if (blocks.size() >= KEPT) {
                Iterator<FutureTask<byte[]>> it = blocks.values().iterator();
                it.next().cancel(true);
                it.remove();
            }
            long at = pos;
            int want = blockBytes;
            FutureTask<byte[]> t = new FutureTask<>(() -> {
                byte[] b = new byte[want];
                int n = readRetrying(at, b, 0, want);
                return n == want ? b : Arrays.copyOf(b, Math.max(0, n));
            });
            try {
                executor.execute(t);
            } catch (RejectedExecutionException e) {
                return; // 先読みは要らない仕事: 読むスレッドがその時に取る（覚えると、動かない先読みを待ち続ける）
            }
            blocks.put(at, t);
        }
    }

    /** 先読みの結果。失敗していれば null（読むスレッドが改めて取る）。 */
    private static byte[] take(FutureTask<byte[]> t) throws IOException {
        try {
            return t.get();
        } catch (ExecutionException | CancellationException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("先読みを待つ間に割り込まれた");
        }
    }

    private int readRetrying(long pos, byte[] dst, int off, int len) throws IOException {
        for (int i = 0; ; i++) {
            try {
                return source.read(pos, dst, off, len);
            } catch (IOException e) {
                if (!worked || closed || i >= retryWaits.length) throw e;
                pause(retryWaits[i]);
            }
        }
    }

    private void pause(long ms) throws IOException {
        if (ms <= 0) return;
        synchronized (lock) {
            if (closed) return;
            try {
                lock.wait(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("取り直しを待つ間に割り込まれた");
            }
        }
    }

    @Override
    public void close() throws IOException {
        synchronized (lock) {
            closed = true;
            lock.notifyAll();
        }
        for (FutureTask<byte[]> t : blocks.values()) t.cancel(true);
        blocks.clear();
        source.close();
    }
}
