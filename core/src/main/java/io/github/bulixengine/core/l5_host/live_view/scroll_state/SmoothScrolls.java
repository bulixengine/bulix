package io.github.bulixengine.core.l5_host.live_view.scroll_state;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollCurve;
import java.util.ArrayList;
import org.jetbrains.annotations.Nullable;

/**
 * 減速して近づけるスクロール（ホイール・アンカーへの移動・{@code scroll-behavior: smooth} の箱へのプログラムからのスクロール）。
 * 文書ごとに 1 つ（{@code EngineView#smoothScrolls}）。目標は整数の px に揃える。
 *
 * <p>持つのは箱ごとの曲線（{@link ScrollCurve}）だけで、量はビューの時刻で曲線から引く（BX-371 ①）。論理の側はフレームごとに引いて
 * {@link ScrollState} へ書き（{@link #advanceTo}）、確定したフレームは同じ曲線（{@link #curves}）を持つので、描画の側は論理の側が塞がっている間も
 * 進める。どちらも同じ時刻に同じ量になるので、描画の側が進めた量を知らせ合わない。</p>
 */
public final class SmoothScrolls {

    private final ScrollState scroll;
    private final Runnable onMoved;

    /** 動かしている最中の箱と、その目標・今の曲線（次のフレームが始めるまで null。目標を置き直したら、次のフレームまで前の目標への曲線）。 */
    private static final class Moving {
        final HtmlNode node;
        final float[] target = new float[2];
        @Nullable ScrollCurve curve;

        Moving(HtmlNode node) { this.node = node; }
    }

    /** 動かしている最中の箱（1 度に数個。着いたか、文書から外れたら抜く）。 */
    private final ArrayList<Moving> moving = new ArrayList<>(2);
    private static final ScrollCurve[] NONE = {};
    /** {@link #curves} の答え（曲線が変わったら null にして、次の問いで作る）。 */
    private ScrollCurve @Nullable [] curves = NONE;
    /** 直前に進めた時刻（まだ進めていなければ {@code Double#NEGATIVE_INFINITY}）。 */
    private double lastMs = Double.NEGATIVE_INFINITY;

    /** @param onMoved スクロール量を動かしたときに呼ぶ（位置の決め直しと描き直しを求める） */
    public SmoothScrolls(ScrollState scroll, Runnable onMoved) {
        this.scroll = scroll;
        this.onMoved = onMoved;
    }

    /** 動かしている最中の箱が無いか。 */
    public boolean isEmpty() {
        return moving.isEmpty();
    }

    /** その箱の目標（動かしていなければ null）。続けて回したホイールは、今の位置ではなくこの目標から積む。 */
    @Nullable
    public float[] target(HtmlNode node) {
        Moving m = find(node);
        return m != null ? m.target : null;
    }

    @Nullable
    private Moving find(HtmlNode node) {
        for (int i = 0, n = moving.size(); i < n; i++) if (moving.get(i).node == node) return moving.get(i);
        return null;
    }

    /** 目標を置く（整数の px に揃えて {@code 0..max} に収める）。次のフレームから動く。 */
    public void scrollTo(HtmlNode node, float x, float y, float maxX, float maxY) {
        Moving m = find(node);
        if (m == null) moving.add(m = new Moving(node));
        m.target[0] = snap(clamp(x, maxX), maxX);
        m.target[1] = snap(clamp(y, maxY), maxY);
    }

    /** その箱の目標を捨てる（即時のスクロールが上書きした）。 */
    public void cancel(HtmlNode node) {
        if (moving.removeIf(m -> m.node == node)) curves = null;
    }

    /** 部分木 {@code subtree} が文書から外れた: 中の箱はもう動かさない。 */
    public void removed(HtmlNode subtree) {
        if (!moving.isEmpty() && moving.removeIf(m -> subtree.contains(m.node))) curves = null;
    }

    /** 動いている最中の曲線（変わるまで同じ実体で、作った後は書かない。確定するフレームに載せる）。 */
    public ScrollCurve[] curves() {
        if (curves != null) return curves;
        int n = 0;
        for (int i = 0; i < moving.size(); i++) if (moving.get(i).curve != null) n++;
        ScrollCurve[] now = n == 0 ? NONE : new ScrollCurve[n];
        for (int i = moving.size() - 1; n > 0; i--) if (moving.get(i).curve != null) now[--n] = moving.get(i).curve;
        return curves = now;
    }

    /**
     * 画素比 {@code dpr} の装置の、時刻 {@code nowMs} の量にする。新しい目標への曲線は 1 フレーム前（長くても {@link ScrollCurve#STEP_MS} 前）に
     * 始めたことにし、止まっていた箱も目標を置いた次のフレームで動き出す。前の目標へ動いていた箱は、その途中の位置と時刻から続ける。
     */
    public void advanceTo(double nowMs, float dpr) {
        double from = nowMs - Math.clamp(nowMs - lastMs, 0, ScrollCurve.STEP_MS);
        lastMs = nowMs;
        boolean moved = false;
        for (int i = moving.size() - 1; i >= 0; i--) {
            Moving m = moving.get(i);
            HtmlNode node = m.node;
            float x = scroll.getScrollX(node), y = scroll.getScrollY(node), toX = m.target[0], toY = m.target[1];
            ScrollCurve c = m.curve;
            if (c == null || c.startMs > nowMs) { // 時計が戻った（差し替えた）なら、今の位置から始め直す
                m.curve = new ScrollCurve(node, node.paintHandle(), x, y, toX, toY, from, dpr);
            } else if (c.toX != toX || c.toY != toY) {
                m.curve = c.towards(toX, toY, from, dpr);
            }
            if (m.curve != c) curves = null;
            float nx = m.curve.xAt(nowMs), ny = m.curve.yAt(nowMs);
            if (nx != x || ny != y) {
                scroll.setScroll(node, nx, ny);
                moved = true;
            }
            if (!m.curve.activeAt(nowMs)) {
                moving.remove(i);
                curves = null;
            }
        }
        if (moved) onMoved.run();
    }

    public static float clamp(float v, float max) {
        return Math.max(0, Math.min(max, v));
    }

    /** スクロール先を整数の px に揃える（範囲の端を越えない側へ）。 */
    public static float snap(float v, float max) {
        float s = Math.round(v);
        return s > max ? (float) Math.floor(max) : Math.max(0, s);
    }
}
