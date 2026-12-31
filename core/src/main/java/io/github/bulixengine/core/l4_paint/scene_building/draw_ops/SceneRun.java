package io.github.bulixengine.core.l4_paint.scene_building.draw_ops;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;

/**
 * {@code SceneLayer} が持つ、行に置かれた断片 1 つ（文字の片〈行の中で同じ文字の節が続く範囲。BX-221A で語から片にした〉、またはインライン要素の行ごとの箱。BX-196）。
 * 座標は層の座標の原点（最も近い原点の箱の、層を含む塊の位置。{@code ScrollTree#childOriginX}）から。物理の矩形（縦書きの行の片は縦長）で、{@link #writingMode} は片を置いた行の
 * 書字方向（{@code WritingModes} の定数。描画が字の向きを決める。BX-307）。不変。
 */
public final class SceneRun {
    private final float x, y, w, h, baseline;
    private final String text;
    private final boolean startEdge, endEdge;
    private final ComputedStyle firstLine;
    private final int writingMode;

    public SceneRun(float x, float y, float w, float h, String text, float baseline, boolean startEdge, boolean endEdge) {
        this(x, y, w, h, text, baseline, startEdge, endEdge, null);
    }

    public SceneRun(float x, float y, float w, float h, String text, float baseline, boolean startEdge, boolean endEdge,
                    ComputedStyle firstLine) {
        this(x, y, w, h, text, baseline, startEdge, endEdge, firstLine, 0);
    }

    public SceneRun(float x, float y, float w, float h, String text, float baseline, boolean startEdge, boolean endEdge,
                    ComputedStyle firstLine, int writingMode) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        this.text = text;
        this.baseline = baseline;
        this.startEdge = startEdge;
        this.endEdge = endEdge;
        this.firstLine = firstLine;
        this.writingMode = writingMode;
    }

    public float x() { return x; }
    public float y() { return y; }
    public float w() { return w; }
    public float h() { return h; }
    public float baseline() { return baseline; }
    public String text() { return text; }
    public boolean isText() { return text != null; }
    public boolean startEdge() { return startEdge; }
    public boolean endEdge() { return endEdge; }
    public int writingMode() { return writingMode; }

    public ComputedStyle firstLineStyle() {
        return firstLine;
    }
}
