package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.platform.OwnedResources;

/**
 * {@link GlDevice} の永続マップの面ごとのフェンス（M6a-14 で {@link GlDevice} から分けた）: フレームの終わりにその面のフェンスを置き、同じ面を
 * 次に使うフレームの始まりで待つ。永続マップのバッファが 1 つもできていなければ何もしない。フェンスは {@link #fences} の欄だけが持ち、
 * 消す前に欄から外す（同じフェンスを 2 度消さない）。
 */
final class GlFences implements AutoCloseable {
    private final GlApi gl;
    private long[] fences = new long[1];
    private int cur;
    private boolean active;
    private int waits, placed;

    GlFences(GlApi gl) {
        this.gl = gl;
    }

    /** 永続マップの面を {@code size} 枚で回し始める（もう回していれば何もしない）。 */
    void activate(int size) {
        if (active) return;
        fences = new long[size];
        cur = 0;
        active = true;
    }

    /** 今のフレームが書く面。 */
    int current() { return cur; }
    int waits() { return waits; }
    int placed() { return placed; }

    /** 今の面を使った前のフレームを GPU が読み終えるのを待つ。待てなければ投げる（時間切れならフェンスを残し、次の呼び出しでまた待つ）。 */
    void awaitCurrent() {
        if (fences[cur] == 0L) return;
        int r = gl.glClientWaitSync(fences[cur], GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000L);
        if (r == GL_TIMEOUT_EXPIRED) throw new IllegalStateException("GPU が 1 秒以内に前フレームを読み終えない");
        drop(cur);
        if (r == GL_WAIT_FAILED) throw new IllegalStateException("前フレームのフェンスを待てない"); // 捨てたので次のフレームは始められる
        waits++;
    }

    /** 今のフレームの命令の後にフェンスを置いて次の面へ進む。置けなければ、その場で使い終わるまで待つ（待たずに同じ面へ書かない）。 */
    void end() {
        if (!active) return;
        drop(cur);
        try {
            fences[cur] = gl.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        } finally {
            if (fences[cur] == 0L) gl.glFinish();
        }
        placed++;
        cur = (cur + 1) % fences.length;
    }

    private void drop(int i) {
        long fence = fences[i];
        fences[i] = 0L;
        if (fence != 0L) gl.glDeleteSync(fence);
    }

    /** 残っているフェンスを全て消す。 */
    @Override
    public void close() {
        OwnedResources all = new OwnedResources();
        for (int i = 0; i < fences.length; i++) {
            int slot = i;
            all.own(() -> drop(slot));
        }
        all.close();
    }
}
