package io.github.bulixengine.core.l4_paint.box_painting;

import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;

/**
 * 項目の生成器が描いている層 1 つの置き場所（BX-202）と、描画中の部分矩形（インライン断片の背景・{@code <fieldset>} の
 * {@code <legend>} 補正）だけを一時的に差し替える上書き（BX-139 ①）。
 *
 * <p>生成器は {@link BoxPaint} の値だけを読み、層の位置は層に無い（親相対）ので、ここに置いた値から読む。層の記憶（{@code LayerOps}）は
 * 層を位置 0・原点の節 0 に置き、キャンバスの背景・{@code ::backdrop}・{@code background-clip: text} のマスクの文字は、走査の側が今の位置に置く。
 * {@link BoxPaint} 本体の欄は一切書き換えない。</p>
 */
final class PaintBounds {
    private BoxPaint placed;
    private float px, py, originX, originY;

    private BoxPaint target;
    private float x, y, w, h;
    private boolean zeroEdges;

    /**
     * 描く層を置く。
     *
     * @param layer           描く層
     * @param x               層の左上（項目の座標の空間。記憶する命令なら 0）
     * @param y               同じく上
     * @param originX         層の原点の節（文字・インラインの断片の座標の基準）の左上。原点の節が無ければ 0
     * @param originY         同じく上
     */
    void place(BoxPaint layer, float x, float y, float originX, float originY) {
        this.placed = layer;
        this.px = x;
        this.py = y;
        this.originX = originX;
        this.originY = originY;
    }

    /** 層の置き場所を外す（描き終えたら呼ぶ。層を持ち続けない）。 */
    void clear() {
        placed = null;
        px = py = originX = originY = 0f;
    }

    /** 置いた層の左上（上書きに依らない）。 */
    float px() { return px; }
    float py() { return py; }
    /** 置いた層の原点の節の左上。 */
    float originX() { return originX; }
    float originY() { return originY; }
    /** 置いた層の断片の座標の基準（ブロックの文字の層は層自身。{@link BoxPaint#runsFromSelf}。それ以外は原点の節）。 */
    float runsOriginX() { return placed != null && placed.runsFromSelf() ? px : originX; }
    float runsOriginY() { return placed != null && placed.runsFromSelf() ? py : originY; }
    BoxPaint placed() { return placed; }

    void with(BoxPaint box, float tx, float ty, float tw, float th, boolean zero, Runnable action) {
        BoxPaint prevTarget = this.target;
        float ox = this.x, oy = this.y, ow = this.w, oh = this.h;
        boolean pz = this.zeroEdges;
        this.target = box;
        this.x = tx;
        this.y = ty;
        this.w = tw;
        this.h = th;
        this.zeroEdges = zero;
        try {
            action.run();
        } finally {
            this.target = prevTarget;
            this.x = ox;
            this.y = oy;
            this.w = ow;
            this.h = oh;
            this.zeroEdges = pz;
        }
    }

    /** 層 {@code b}（置いた層か上書きの対象）の左上。上書きの対象でなければ置いた位置。 */
    float x(BoxPaint b) { return b == target ? x : px; }
    float y(BoxPaint b) { return b == target ? y : py; }
    float w(BoxPaint b) { return b == target ? w : b.w; }
    float h(BoxPaint b) { return b == target ? h : b.h; }
    float bL(BoxPaint b) { return b == target && zeroEdges ? 0f : b.bL(); }
    float bT(BoxPaint b) { return b == target && zeroEdges ? 0f : b.bT(); }
    float bR(BoxPaint b) { return b == target && zeroEdges ? 0f : b.bR(); }
    float bB(BoxPaint b) { return b == target && zeroEdges ? 0f : b.bB(); }
    float pL(BoxPaint b) { return b == target && zeroEdges ? 0f : b.pL(); }
    float pT(BoxPaint b) { return b == target && zeroEdges ? 0f : b.pT(); }
    float pR(BoxPaint b) { return b == target && zeroEdges ? 0f : b.pR(); }
    float pB(BoxPaint b) { return b == target && zeroEdges ? 0f : b.pB(); }

    BoxDecorations.Rect area(BoxPaint b, io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerBoxes.Box which) {
        return BoxDecorations.boxArea(x(b), y(b), w(b), h(b), bL(b), bT(b), bR(b), bB(b), pL(b), pT(b), pR(b), pB(b), which);
    }
}
