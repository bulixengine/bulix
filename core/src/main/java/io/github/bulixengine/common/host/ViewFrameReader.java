package io.github.bulixengine.common.host;

import io.github.bulixengine.core.paint.RenderFrame;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.ViewFrames;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** フレームの写しの読み口（公開の {@link ViewFrames}。どのスレッドからでもよい。閉じた後は空）。 */
final class ViewFrameReader implements ViewFrames {
    private final Object handles;
    private final BooleanSupplier closed;
    private final Supplier<RenderFrame> latest;
    /**
     * 最後に包んだ確定したフレームの写し。確定したフレームが同じ（{@code ==}）なら同じ写しを返す（呼ぶたびに当たりの文脈を組み直さず、
     * 読み手は写しの同一性で「確定し直したか」を見られる）。
     */
    private volatile ViewFrameSnapshot lastCommitted;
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

    @Override
    public Optional<FrameSnapshot> committed() {
        RenderFrame f = closed.getAsBoolean() ? null : latest.get();
        if (f == null) return Optional.empty();
        ViewFrameSnapshot last = lastCommitted;
        if (last == null || last.frame() != f) lastCommitted = last = ViewFrameSnapshot.committed(handles, f);
        return Optional.of(last);
    }

    @Override
    public Optional<FrameSnapshot> drawn() {
        return closed.getAsBoolean() ? Optional.empty() : Optional.ofNullable(drawn);
    }
}
