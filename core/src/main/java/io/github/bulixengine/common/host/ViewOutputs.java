package io.github.bulixengine.common.host;

import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.host.ElementHandle;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.TextureHandle;
import io.github.bulixengine.host.ViewOutput;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * ビューの追加の出力（公開の {@code View#openOutput}。M6f-7B）の集まり。ビューごとに 1 つで、出力は描画の側だけが開き・描き・閉じる。
 * 出力はそれぞれ自分の描画器と、前に描いたもの（{@link DrawTarget}）を持ち、確定したフレームをビューの描画器と同じ経路
 * （{@link Draw}）で描く。大きさはビューに従い（{@link #resize}）、ビューを閉じれば閉じる（{@link #closeAll}）。
 */
final class ViewOutputs {
    /** 描画器 {@code b} へ、前に描いたもの {@code target} と比べて描く（ビューの描画器と同じ経路）。 */
    @FunctionalInterface
    interface Draw {
        boolean on(RenderBackend b, DrawTarget target, FrameSnapshot frame, double drawTimeMs,
                   Collection<? extends ElementHandle> hidden);
    }

    private final ViewSetup.BackendFactory backends;
    private final BiFunction<RenderBackend, Float, Optional<TextureHandle>> textures;
    private final Draw draw;
    /** 出力を開いた・閉じた・作り直した（起床の判定。M6f-11）。 */
    private final Runnable changed;
    private final List<Output> open = new CopyOnWriteArrayList<>();

    ViewOutputs(ViewSetup.BackendFactory backends, BiFunction<RenderBackend, Float, Optional<TextureHandle>> textures, Draw draw,
                Runnable changed) {
        this.backends = backends;
        this.textures = textures;
        this.draw = draw;
        this.changed = changed;
    }

    ViewOutput open(float devicePixelRatio, int width, int height) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        Output o = new Output(devicePixelRatio, backends.create(width, height, devicePixelRatio));
        open.add(o);
        changed.run();
        return o;
    }

    /** ビューの大きさが変わった: 出力の描画器を同じ細かさで作り直す（次の描画は全面）。 */
    void resize(int width, int height) {
        for (Output o : open) {
            RenderBackend old = o.backend;
            o.backend = backends.create(width, height, o.dpr);
            o.target = new DrawTarget();
            old.close();
        }
        if (!open.isEmpty()) changed.run();
    }

    /** ビューを閉じる: 全ての出力を閉じる（1 つが投げても残りを閉じ、失敗は {@code failures} へ足す。M6f-7H-1）。 */
    void closeAll(CloseFailures failures) {
        for (Output o : open) failures.attempt(o::close);
    }

    /** 出力 1 つ。 */
    private final class Output implements ViewOutput {
        final float dpr;
        volatile RenderBackend backend;
        volatile DrawTarget target = new DrawTarget();
        private volatile boolean closed;

        Output(float dpr, RenderBackend backend) {
            this.dpr = dpr;
            this.backend = backend;
        }

        @Override public float devicePixelRatio() { return dpr; }

        @Override
        public boolean render(FrameSnapshot frame, double drawTimeMs, Collection<? extends ElementHandle> hidden) {
            if (closed) {
                java.util.Objects.requireNonNull(frame, "frame");
                return false;
            }
            return draw.on(backend, target, frame, drawTimeMs, hidden);
        }

        @Override public Optional<TextureHandle> texture() { return closed ? Optional.empty() : textures.apply(backend, dpr); }
        @Override public int[] pixels() { return backend.pixmap().pixels(); }
        @Override public int pixelWidth() { return backend.pixmap().width(); }
        @Override public int pixelHeight() { return backend.pixmap().height(); }
        @Override public boolean isClosed() { return closed; }

        @Override
        public synchronized void close() {
            if (closed) return;
            closed = true;
            open.remove(this);
            changed.run();
            backend.close();
        }
    }
}
