package io.github.bulixengine.core.l5_host.frame_handoff;

import io.github.bulixengine.api.ViewOutput;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.api.frame.TextureHandle;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * ビューの追加の出力（公開の {@code View#openOutput}。BX-365B）の集まり。ビューごとに 1 つで、出力は描画の側だけが開き・描き・閉じる。
 * 出力はそれぞれ自分の描画器と、前に描いたもの（{@link DrawTarget}）を持ち、確定したフレームをビューの描画器と同じ経路
 * （{@link Draw}）で描く。大きさはビューに従い（{@link #resize}）、ビューを閉じれば閉じる（{@link #closeAll}）。
 */
public final class ViewOutputs {
    /** ビューの描画器と同じ描く経路。 */
    public interface Draw {
        /** 描画器 {@code b} へ、前に描いたもの {@code target} と比べて描く。 */
        boolean on(RenderBackend b, DrawTarget target, FrameSnapshot frame, double drawTimeMs,
                   Collection<? extends ElementHandle> hidden);

        /** 描画器 {@code b} が最後に描いた {@code target} の画素（引いた画像が揃うのを待つ）。 */
        int[] pixels(RenderBackend b, DrawTarget target);
    }

    /** 描画器の作り手と持ち主（{@code ViewResources}）。 */
    public interface Backends {
        /** 描画器を作る（{@link #closeBackend} かビューを閉じるまで、作り手が持つ）。 */
        RenderBackend createBackend(int width, int height, float dpr);

        void closeBackend(RenderBackend b);

        /** 描画器 {@code b} の色のテクスチャ（{@code width × height} 画素。GPU でなければ空）。 */
        Optional<TextureHandle> texture(RenderBackend b, int width, int height);
    }

    private final Backends backends;
    /** 出力を開いた・閉じた・大きさを変えた（起床の判定。BX-375）。 */
    private final Runnable changed;
    private final List<Output> outputs = new CopyOnWriteArrayList<>();

    public ViewOutputs(Backends backends, Runnable changed) {
        this.backends = backends;
        this.changed = changed;
    }

    /** 出力を開く（{@code draw} はその出力へ描く口）。 */
    public ViewOutput open(float devicePixelRatio, int width, int height, Draw draw) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        Output o = new Output(devicePixelRatio, fresh(draw, backends.createBackend(width, height, devicePixelRatio), width, height, devicePixelRatio));
        outputs.add(o);
        changed.run();
        return o;
    }

    /** 大きさ {@code width × height} の描画器 {@code b}（まだ何も描いていない）で描く出力の中身。 */
    private Open fresh(Draw draw, RenderBackend b, int width, int height, float dpr) {
        return new Open(this, draw, b, new DrawTarget(), pixels(width, dpr), pixels(height, dpr));
    }

    /** CSS px の長さ {@code css} の、細かさ {@code dpr} の描画先での画素の数。 */
    public static int pixels(int css, float dpr) {
        return Math.max(1, Math.round(css * dpr));
    }

    /** ビューの大きさが変わった: 出力の描画器も、同じ細かさのまま変える（次の描画は全面）。 */
    public void resize(int width, int height) {
        for (Output o : outputs) o.resize(width, height);
        if (!outputs.isEmpty()) changed.run();
    }

    /** ビューを閉じる: 全ての出力に、開いている間の物を手放させる（描画器は持ち主が閉じる）。 */
    public void closeAll() {
        for (Output o : outputs) o.open = null;
        outputs.clear();
    }

    private void close(Output o, Open was) {
        outputs.remove(o);
        changed.run();
        backends.closeBackend(was.backend());
    }

    /** 出力 1 つが開いている間だけ持つ物: 集まり・描く口・描画器・前に描いたもの・描画先の画素の大きさ。 */
    private record Open(ViewOutputs all, Draw draw, RenderBackend backend, DrawTarget target, int width, int height) {}

    /** 出力 1 つの取っ手。閉じると {@link #open} を手放すので、取っ手を持ち続けても描いた画素とビューの物は残らない（BX-382）。 */
    private static final class Output implements ViewOutput {
        final float dpr;
        volatile Open open;

        Output(float dpr, Open open) {
            this.dpr = dpr;
            this.open = open;
        }

        private Open open() {
            Open o = open;
            if (o == null) throw new IllegalStateException("閉じた出力");
            return o;
        }

        @Override public float devicePixelRatio() { return dpr; }

        @Override
        public boolean render(FrameSnapshot frame, double drawTimeMs, Collection<? extends ElementHandle> hidden) {
            Objects.requireNonNull(frame, "frame");
            Open o = open;
            return o != null && o.draw().on(o.backend(), o.target(), frame, drawTimeMs, hidden);
        }

        @Override
        public Optional<TextureHandle> texture() {
            Open o = open;
            return o == null ? Optional.empty() : o.all().backends.texture(o.backend(), o.width(), o.height());
        }

        @Override
        public int[] pixels() {
            Open o = open();
            return o.draw().pixels(o.backend(), o.target());
        }

        @Override public int pixelWidth() { return open().width(); }
        @Override public int pixelHeight() { return open().height(); }
        @Override public boolean isClosed() { return open == null; }

        /** 描画器の大きさを変える（閉じた出力は変えない。閉じるのとは重ならない）。 */
        synchronized void resize(int width, int height) {
            Open o = open;
            if (o == null) return;
            o.backend().resize(width, height, dpr);
            open = o.all().fresh(o.draw(), o.backend(), width, height, dpr);
        }

        @Override
        public synchronized void close() {
            Open o = open;
            if (o == null) return;
            open = null;
            o.all().close(this, o);
        }
    }
}
