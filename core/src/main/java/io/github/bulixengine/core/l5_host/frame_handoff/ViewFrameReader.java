package io.github.bulixengine.core.l5_host.frame_handoff;

import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.api.frame.ViewFrames;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.CommittedFrame;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** フレームの写しの読み口（公開の {@link ViewFrames}。どのスレッドからでもよい。閉じた後は空）。 */
public final class ViewFrameReader implements ViewFrames {
    private final Object handles;
    private final BooleanSupplier closed;
    /** 今の文書の、最後に確定したフレームの欄（渡した写しもここに残る。文書が替われば欄ごと替わる）。 */
    private final Supplier<CommittedFrame> latest;
    /** 描画の側が最後に描き終えたフレームの写し（最初に描く前・閉じた後は null。次を描くまでは、替わる前の文書のもの）。 */
    private volatile ViewFrameSnapshot drawn;

    /** @param handles ハンドルとフレームの写しの持ち主の印 */
    public ViewFrameReader(Object handles, BooleanSupplier closed, Supplier<CommittedFrame> latest) {
        this.handles = handles;
        this.closed = closed;
        this.latest = latest;
    }

    /** 描き終えたフレームの写しを公開する（閉じるときは null で忘れる）。 */
    public void drawn(ViewFrameSnapshot frame) {
        drawn = frame;
    }

    @Override
    public Optional<FrameSnapshot> committed() {
        if (closed.getAsBoolean()) return Optional.empty();
        return Optional.ofNullable((ViewFrameSnapshot) latest.get().lend(f -> ViewFrameSnapshot.committed(handles, f)));
    }

    @Override
    public Optional<FrameSnapshot> drawn() {
        return closed.getAsBoolean() ? Optional.empty() : Optional.ofNullable(drawn);
    }
}
