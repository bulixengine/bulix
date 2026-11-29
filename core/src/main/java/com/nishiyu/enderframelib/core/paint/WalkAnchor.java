package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.PaintItem;

/**
 * 走査の節の錨（M3b-4.24b。計画書 §3.4）: 変形・不透明度・グループを子孫へ渡す箱の錨・スクロールの中身の節・つまみの節・文字の影の層の錨。
 * 描かない。走査（{@link SceneTraversal}）が層をたどりながら作り、子孫の項目はこの参照で親を引く（列の位置・項目の鍵で引き直さない）。
 * 走査器（{@link SceneWalker}）は錨ごとに姿勢を 1 度だけ作る。1 回の走査の間だけ有効で、フレームをまたいで持たない。
 */
public final class WalkAnchor {
    final PaintItem item;
    final WalkAnchor parent;
    /** 組み立てた側が足すスクロールの移動量（中身の節・つまみ・中身の中の sticky の箱。{@link #moved} のときだけ）。 */
    float dx, dy;
    boolean moved;

    // ---- 走査器が 1 回の走査の間だけ書く ----
    SceneWalker.Resolved resolved;
    CssAnimator.AnimState state;
    /** 走査の中の通し番号（グループの錨の番号。まだ振っていなければ -1）。 */
    int seq = -1;
    /** グループの部品の数え（{@link SceneWalker} の G_*）。 */
    byte groupSeen;
    boolean resolving;

    WalkAnchor(PaintItem item, WalkAnchor parent) {
        this.item = item;
        this.parent = parent;
    }

    /** 錨の値（節の種類の項目。位置・変形の目標・補間の指定・層の指定。走査の間だけ持つ値で、使い回す読み口ではない）。 */
    public PaintItem item() { return item; }

    /** 親の錨（無ければ null）。 */
    public WalkAnchor parent() { return parent; }

    /** スクロールの移動量を決める（組み立てた側。走査器が姿勢を作るときに足す）。 */
    void move(float dx, float dy) {
        this.dx = dx;
        this.dy = dy;
        this.moved = true;
    }

    @Override
    public String toString() { return "WalkAnchor[" + item.id() + "]"; }
}
