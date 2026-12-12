package com.nishiyu.enderframelib.core.layout.fragment;

/**
 * 包含ブロックが置いた流れの外の断片（{@code position: absolute / fixed}）。{@code x}, {@code y} は包含ブロックの断片の
 * border-box 基準の、この断片の border-box の左上。不変。
 *
 * <p>{@code margins} は {@code position-try} の候補が余白を入れ替えたときの使った余白 {上, 右, 下, 左}（{@code flip-block} など。G8）。
 * スタイルどおりなら null。{@code follow} はスクロールコンテナの中のアンカーに合わせて置いた箱のスクロールへの追従の入力
 * （{@link AnchorScrollInput}。G8）。それ以外は null。</p>
 *
 * <p>{@code path} は包含ブロックの流れの子からこの箱までの道（{@link OofPath}。流れの外の箱だけが持ち、{@code <legend>}・外側のマーカー・行の中の
 * 原子は null）。描画は流れの外の層を子の並びの文書の順の位置（道の先頭 {@link #via}）へ差し込み（DOM の順を引かない。M8-8 ②）、道の上の
 * 重ねの文脈の層の子に置く（M9-2 ①）。</p>
 */
public record PlacedFragment(LayoutFragment frag, float x, float y, float[] margins, AnchorScrollInput follow, OofPath path) {
    public PlacedFragment(LayoutFragment frag, float x, float y) {
        this(frag, x, y, null, null, null);
    }

    /** 包含ブロックの流れの子から箱までの道 {@code path} の箱を置いた断片。 */
    public PlacedFragment(LayoutFragment frag, float x, float y, OofPath path) {
        this(frag, x, y, null, null, path);
    }

    /** 包含ブロックの流れの子のうちこの箱を含むもの（道の先頭。道が無ければ箱そのもの）。 */
    public com.nishiyu.enderframelib.core.box.BoxNode via() {
        return path != null ? path.box : frag.box;
    }
}
