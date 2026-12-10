package com.nishiyu.enderframelib.core.layout.fragment;

/**
 * 包含ブロックが置いた流れの外の断片（{@code position: absolute / fixed}）。{@code x}, {@code y} は包含ブロックの断片の
 * border-box 基準の、この断片の border-box の左上。不変。
 *
 * <p>{@code margins} は {@code position-try} の候補が余白を入れ替えたときの使った余白 {上, 右, 下, 左}（{@code flip-block} など。G8）。
 * スタイルどおりなら null。{@code follow} はスクロールコンテナの中のアンカーに合わせて置いた箱のスクロールへの追従の入力
 * （{@link AnchorScrollInput}。G8）。それ以外は null。</p>
 *
 * <p>{@code via} は包含ブロックの流れの子のうち、この箱を含むもの（直下の子なら箱そのもの。{@link OutOfFlow.Pending#via}）。描画は流れの外の層を
 * 子の並びの文書の順の位置へ差し込むのにこれを使う（DOM の順を引かない。M8-8 ②）。</p>
 */
public record PlacedFragment(LayoutFragment frag, float x, float y, float[] margins, AnchorScrollInput follow,
                             com.nishiyu.enderframelib.core.box.BoxNode via) {
    public PlacedFragment(LayoutFragment frag, float x, float y) {
        this(frag, x, y, null, null, frag.box);
    }

    /** 包含ブロックの流れの子 {@code via} の中の箱を置いた断片。 */
    public PlacedFragment(LayoutFragment frag, float x, float y, com.nishiyu.enderframelib.core.box.BoxNode via) {
        this(frag, x, y, null, null, via);
    }
}
