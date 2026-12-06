package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.Layerization;

/**
 * 保つ層ごとの描き直す範囲（M3g-2。計画書 §1.20 決定 CJ ③）: 走査器が、補間・外の事情で変わる項目の範囲を、項目の属する保つ層の画素の座標
 * （{@link Painter#retained} の局所の姿勢で写した画素）へ振り分けたもの。層の部分木がシーンの違いで変わった（層割りの同じ位置の層が前の走査と
 * 別の実体）なら、その層は全面。根の段の範囲は {@link SceneDamage.Rects}（CSS px）が持つ。
 *
 * <p>保つ層自身の変形・不透明度の変化は範囲にしない（描画側が重ね直す）。走査器が 1 つ持ち、走査ごとに空にする（フレームをまたいで値を持たない）。
 * スレッドセーフではない。</p>
 */
public final class LayerDamage {
    private Layerization layers = Layerization.NONE;
    private SceneDamage.Rects[] rects = new SceneDamage.Rects[0];

    /**
     * 層割り {@code now} の範囲を空にして始める。前の走査の層割り {@code prev}（無ければ null）と保つ層の鍵の列が同じなら、同じ位置の層の
     * 実体が違う層（部分木がシーンの違いで変わった）と画素にする倍率が違う層（補間が途中から始まり直した）を全面にする。鍵の列が違えば
     * 全部を全面にする（層を出入りした中身が根の段と層の間を移る。描画側も全てを描き直す）。
     */
    void reset(Layerization now, Layerization prev) {
        layers = now;
        int n = now.size();
        if (rects.length < n) {
            SceneDamage.Rects[] grown = java.util.Arrays.copyOf(rects, n);
            for (int i = rects.length; i < n; i++) grown[i] = new SceneDamage.Rects();
            rects = grown;
        }
        boolean same = prev != null && java.util.Arrays.equals(prev.shape().keys(), now.shape().keys());
        for (int i = 0; i < n; i++) {
            rects[i].clear();
            if (!same) rects[i].setFull("layers-changed");
            else if (prev.layer(i) != now.layer(i)) rects[i].setFull("layer-changed");
            else if (prev.scale(i) != now.scale(i)) rects[i].setFull("layer-scaled");
        }
    }

    /** 全ての保つ層を全面にする（根の段の範囲が無い・フレームの単位の全面。{@link SceneDamage.Rects#everything}）。 */
    void setAllFull(String why) {
        for (int i = 0, n = layers.size(); i < n; i++) rects[i].setFull(why);
    }

    /** 走査の層割り。 */
    public Layerization layers() { return layers; }

    /** 保つ層の数（{@link #layers} の大きさ）。 */
    public int size() { return layers.size(); }

    /** {@code i} 番目の保つ層の描き直す範囲（層の画素の座標）。 */
    public SceneDamage.Rects of(int i) { return rects[i]; }

    /** 走査の終わりに、シーンの値を持ち続けないよう層割りを放す。 */
    void release() { layers = Layerization.NONE; }
}
