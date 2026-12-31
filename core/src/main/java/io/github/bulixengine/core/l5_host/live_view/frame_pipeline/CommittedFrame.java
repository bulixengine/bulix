package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * 文書 1 つの、論理の側が最後に確定したフレーム（BX-273）と、外へ最後に渡したその写し。どのスレッドからでも読める。
 *
 * <p>どちらも、次に替えるまで読めるように 3D の写しを確保しておく（{@link RenderFrame#retain}）。文書が替わる・ビューが閉じるときは、文書のほかの状態と
 * 一緒に丸ごと手放す（BX-382）: 3D の世界も一緒に終わって形を書き換えないので、確保は返さなくてよく、ホストが描いている途中の写しも読める。</p>
 */
public final class CommittedFrame {
    /** 渡した写しと、その元のフレーム。 */
    private record Lent(RenderFrame of, Object copy) {
    }

    private volatile RenderFrame frame;
    private final AtomicReference<Lent> lent = new AtomicReference<>();

    public CommittedFrame() {
    }

    /** 最後に確定したフレーム（まだ無ければ null）。 */
    @Nullable
    public RenderFrame frame() { return frame; }

    /** 論理の側: {@code next} を確定する。今組んだので必ず読める。 */
    public void commit(RenderFrame next) {
        RenderFrame was = frame;
        next.retain();
        frame = next;
        if (was != null) was.release();
    }

    /**
     * 最後に確定したフレームを {@code wrap} で包んだ写し（まだ無ければ null）。確定したフレームが同じ（{@code ==}）なら同じ写しを返す（読み手は写しの
     * 同一性で「確定し直したか」を見られる）。渡した写しは、次を渡すまで読める（ホストが後から描く）。
     */
    @Nullable
    public Object lend(Function<RenderFrame, Object> wrap) {
        while (true) {
            RenderFrame f = frame;
            if (f == null) return null;
            Lent last = lent.get();
            if (last != null && last.of == f) return last.copy;
            if (!f.retain()) continue; // 読む間に、論理の側が次を確定した
            Lent next = new Lent(f, wrap.apply(f));
            if (lent.compareAndSet(last, next)) {
                if (last != null) last.of.release();
                return next.copy;
            }
            f.release(); // ほかのスレッドが先に渡した
        }
    }
}
