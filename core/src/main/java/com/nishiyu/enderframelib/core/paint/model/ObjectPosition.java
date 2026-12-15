package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.css.LayerPositions;

/**
 * 画像・キャンバス・動画の項目の中身の置き場所（{@code object-position}。CSS Images 3 §5.6）を、余白（箱 − 中身）の一次式に解いた値（M9-3B ②）。
 * 中身の左端 = 横の余白 × {@code fx} + {@code ox}、上端 = 縦の余白 × {@code fy} + {@code oy}（px）。長さの単位（{@code em}・{@code vw} ほか）は
 * 描画がシーンを組むときに要素の字の大きさとビューポートで解いてあり、中身の大きさ（描画器が画像を読んで知る）を待たずに描画器へ渡せる。
 *
 * <p>何が壊れていたか: 以前は算出値の文字列を項目の属性の表に入れ、描画器と当たり判定が置くたびに空白で区切って読み直した。{@code em} は
 * 字の大きさを渡しても 16px で読み、{@code calc()} と {@code vw} は読めずに中央へ戻った。</p>
 */
public record ObjectPosition(float fx, float ox, float fy, float oy) {

    /** 初期値 {@code 50% 50%}。 */
    public static final ObjectPosition CENTER = new ObjectPosition(0.5f, 0f, 0.5f, 0f);

    /** 横の余白 {@code freeX} の中の、中身の左端（px）。 */
    public float x(float freeX) {
        return freeX * fx + ox;
    }

    /** 縦の余白 {@code freeY} の中の、中身の上端（px）。 */
    public float y(float freeY) {
        return freeY * fy + oy;
    }

    /**
     * 算出値の {@code object-position}（宣言を読んだときに型にした値。null は初期値）を、要素の字の大きさ {@code fontPx}・根の字の大きさ
     * {@code rootFontPx}・ビューポート {@code vw}×{@code vh} で余白の一次式に解く。1 つの軸は余白 0 と 100 の位置から係数を求める（% と長さの
     * 和の {@code calc()} はちょうど。% を {@code min()}・{@code max()} に入れた式は、余白 0〜100 の間の直線で近似する）。
     */
    public static ObjectPosition of(LayerPositions value, float vw, float vh, float fontPx, float rootFontPx) {
        if (value == null) return CENTER;
        LayerPositions.Position p = LayerPositions.at(value, 0);
        float ox = p.x().resolve(0, vw, vh, fontPx, rootFontPx), oy = p.y().resolve(0, vw, vh, fontPx, rootFontPx);
        float fx = (p.x().resolve(100, vw, vh, fontPx, rootFontPx) - ox) / 100f;
        float fy = (p.y().resolve(100, vw, vh, fontPx, rootFontPx) - oy) / 100f;
        ObjectPosition out = new ObjectPosition(fx, ox, fy, oy);
        return out.equals(CENTER) ? CENTER : out;
    }
}
