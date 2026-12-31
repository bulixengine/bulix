package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * 減速して近づけるスクロール 1 つの、時刻から量を引く不変の曲線（BX-371 ①）。論理の側（{@code SmoothScrolls}）が作って自分の時刻で引き、同じ曲線を
 * 確定したフレームに載せて（{@link ScrollMotion}）描画の側も自分の時刻で引く。残りは {@link #STEP_MS} ごとに 7 割になる。
 *
 * <p>途中の量は装置の画素に揃える（中身の節を画素の途中へ動かすと、縁が 1 画素ぼける）。残りが装置の画素の半分より小さければ目標に着く。</p>
 */
public final class ScrollCurve {
    /** 残りが {@link #KEEP} 倍になる時間（ms。60 Hz の 1 フレーム）。 */
    public static final double STEP_MS = 1000.0 / 60.0;
    private static final double KEEP = 0.7;

    /** スクロールする箱の節（描画の側は中身を読まない）と、曲線を作ったときの番号（{@code HtmlNode#paintHandle}）。 */
    public final HtmlNode node;
    public final int number;
    private final float fromX, fromY;
    public final float toX, toY;
    public final double startMs;
    /** 目標に着く時刻。 */
    public final double endMs;
    private final float dpr;

    /** 時刻 {@code startMs} の量 {@code (fromX, fromY)} から目標 {@code (toX, toY)} への、画素比 {@code dpr} の装置の曲線。 */
    public ScrollCurve(HtmlNode node, int number, float fromX, float fromY, float toX, float toY, double startMs, float dpr) {
        this.node = node;
        this.number = number;
        this.fromX = fromX;
        this.fromY = fromY;
        this.toX = toX;
        this.toY = toY;
        this.startMs = startMs;
        this.dpr = dpr;
        double rest = Math.max(Math.abs(toX - fromX), Math.abs(toY - fromY)) * dpr;
        this.endMs = rest < 0.5 ? startMs : startMs + STEP_MS * Math.log(0.5 / rest) / Math.log(KEEP);
    }

    /** 時刻 {@code ms} にいる所（丸める前）から、別の目標へ続ける曲線。 */
    public ScrollCurve towards(float x, float y, double ms, float dpr) {
        return new ScrollCurve(node, number, eased(fromX, toX, ms), eased(fromY, toY, ms), x, y, ms, dpr);
    }

    /** 時刻 {@code ms} の量。 */
    public float xAt(double ms) { return onPixel(eased(fromX, toX, ms), toX); }

    public float yAt(double ms) { return onPixel(eased(fromY, toY, ms), toY); }

    /** 時刻 {@code ms} にまだ動いているか。 */
    public boolean activeAt(double ms) { return ms < endMs; }

    private float eased(float from, float to, double ms) {
        if (ms >= endMs) return to;
        return ms <= startMs ? from : (float) (to + (from - to) * Math.pow(KEEP, (ms - startMs) / STEP_MS));
    }

    private float onPixel(float v, float to) {
        return Math.abs(to - v) * dpr < 0.5f ? to : Math.round(v * dpr) / dpr;
    }
}
