package io.github.bulixengine.common.host;

import io.github.bulixengine.core.paint.RenderFrame;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.ViewFrames;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** フレームの写しの読み口（公開の {@link ViewFrames}。どのスレッドからでもよい。閉じた後は空）。 */
final class ViewFrameReader implements ViewFrames {
    private final Object handles;
    private final BooleanSupplier closed;
    private final Supplier<RenderFrame> latest;
    /**
     * 最後に包んだ確定したフレームの写し。確定したフレームが同じ（{@code ==}）なら同じ写しを返す（呼ぶたびに当たりの文脈を組み直さず、
     * 読み手は写しの同一性で「確定し直したか」を見られる）。最後に渡した写しは、次を渡すまで読めるように確保しておく（ホストが後から描く）。
     */
    private final AtomicReference<ViewFrameSnapshot> lastCommitted = new AtomicReference<>();
    /** 描画の側が最後に描き終えたフレームの写し（最初に描く前・閉じた後は null）。 */
    private volatile ViewFrameSnapshot drawn;

    /**
     * @param handles ハンドルとフレームの写しの持ち主の印
     * @param latest  最後に確定したフレーム（まだ無ければ null）
     */
    ViewFrameReader(Object handles, BooleanSupplier closed, Supplier<RenderFrame> latest) {
        this.handles = handles;
        this.closed = closed;
        this.latest = latest;
    }

    /** 描き終えたフレームの写しを公開する（null で忘れる）。 */
    void drawn(ViewFrameSnapshot frame) {
        drawn = frame;
    }

    /** ビューが閉じた: 渡した写しを放す（以後は空。閉じたビューの取っ手をホストが持っていても、3D の世界の写しは残さない）。 */
    void close() {
        drawn = null;
        ViewFrameSnapshot last = lastCommitted.getAndSet(null);
        if (last != null) last.frame().release();
    }

    @Override
    public Optional<FrameSnapshot> committed() {
        while (true) {
            RenderFrame f = closed.getAsBoolean() ? null : latest.get();
            if (f == null) return Optional.empty();
            ViewFrameSnapshot last = lastCommitted.get();
            if (last != null && last.frame() == f) return Optional.of(last);
            if (!f.retain()) continue; // 読む間に、論理の側が次を確定した
            ViewFrameSnapshot next = ViewFrameSnapshot.committed(handles, f);
            if (lastCommitted.compareAndSet(last, next)) {
                if (last != null) last.frame().release();
                if (!closed.getAsBoolean()) return Optional.of(next);
                close(); // 包む間に閉じた
                return Optional.empty();
            }
            f.release();
        }
    }

    @Override
    public Optional<FrameSnapshot> drawn() {
        return closed.getAsBoolean() ? Optional.empty() : Optional.ofNullable(drawn);
    }
}
