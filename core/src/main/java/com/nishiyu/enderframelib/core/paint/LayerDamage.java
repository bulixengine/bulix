package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.DrawOps;
import com.nishiyu.enderframelib.core.paint.scene.LayerEffects;
import com.nishiyu.enderframelib.core.paint.scene.Layerization;
import com.nishiyu.enderframelib.core.paint.scene.SceneChildren;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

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
    /** 前の走査と保つ層の鍵の列が違う（{@link #renewed}）。 */
    private boolean renewed;

    /**
     * 層割り {@code now} の範囲を空にして始める。前の走査の層割り {@code prev}（無ければ null）と保つ層の鍵の列が同じなら、同じ位置の層の
     * 実体が違う層（部分木がシーンの違いで変わった）と画素にする倍率が違う層（補間が途中から始まり直した）を全面にする。鍵の列が違えば
     * 全部を全面にする（層を出入りした中身が根の段と層の間を移る。描画側も全てを描き直す）。シーンの違い {@code scene}（null は同じフレームの
     * 描き直し）で層の部分木の中のコンテナがスクロールした層も全面にする（M9-2F。中身の画素が動く。スクロールの中身の層は自分のスクロールを
     * 重ねる位置で表すので数えない）。
     */
    void reset(Layerization now, Layerization prev, SceneDamage.Rects scene) {
        layers = now;
        int n = now.size();
        if (rects.length < n) {
            SceneDamage.Rects[] grown = java.util.Arrays.copyOf(rects, n);
            for (int i = rects.length; i < n; i++) grown[i] = new SceneDamage.Rects();
            rects = grown;
        }
        boolean same = prev != null && java.util.Arrays.equals(prev.shape().keys(), now.shape().keys());
        renewed = !same;
        for (int i = 0; i < n; i++) {
            rects[i].clear();
            if (!same) rects[i].setFull("layers-changed");
            else if (!sameContent(prev.layer(i), now.layer(i))) rects[i].setFull("layer-changed");
            else if (prev.scale(i) != now.scale(i)) rects[i].setFull("layer-scaled");
            else if (scene != null && scene.scrolled.within(now.layer(i), !now.isScroll(i))) rects[i].setFull("scrolled-inside");
        }
    }

    /**
     * 作り直した層 {@code b} の中身の画素が前の層 {@code a} と同じか（M3g-11）: 子のチャンクが同じ実体（{@code ==}。部分木ごと使い回した）で同じ
     * 位置、自分の描画命令が箱の錨の姿勢（変形・不透明度。重ねるときに掛ける）を除いて同じ（{@link DrawOps#samePaintIgnoringPose}）、大きさと層の
     * 効果（不透明度を除く）が同じ。変形・位置・不透明度だけを変えたスタイルの変化（利用者の Java の口が {@code will-change} の層を動かす）は
     * 中身を描き直さず重ね直すだけ。比べるのは構造の入力の {@code ==} と自分の命令の語だけ（部分木を下りない）。
     */
    static boolean sameContent(SceneLayer a, SceneLayer b) {
        if (a == b) return true;
        if (a.x != b.x || a.y != b.y || a.w != b.w || a.h != b.h || a.clip != null || b.clip != null || a.style == null || b.style == null) return false;
        if (!sameChunks(a.children, b.children) || !sameEffects(a.effects, b.effects)) return false;
        if (!LayerFrames.sameClip(a.corners, b.corners)) return false; // 子を切る内側の角丸（自分を描かない層でも中身が変わる。M9-1 ⑥）
        if (a.ops().isEmpty() && a.hasSelf()) return false; // 命令を持たない（毎フレーム作る）層は比べない
        return a.ops().samePaintIgnoringPose(b.ops()) && a.values() == b.values();
    }

    private static boolean sameChunks(SceneChildren a, SceneChildren b) {
        if (a == b) return true;
        if (a.chunks.length != b.chunks.length || a.legend != b.legend || a.window != b.window) return false;
        for (int k = 0; k < a.chunks.length; k++) if (a.chunks[k] != b.chunks[k]) return false;
        return java.util.Arrays.equals(a.chunkX, b.chunkX) && java.util.Arrays.equals(a.chunkY, b.chunkY);
    }

    private static boolean sameEffects(LayerEffects a, LayerEffects b) {
        if (a == b) return true;
        LayerEffects x = a != null ? a : PLAIN, y = b != null ? b : PLAIN;
        return x.filters().equals(y.filters()) && x.blendMode() == y.blendMode() && x.isolate() == y.isolate() && x.masked() == y.masked()
                && x.luminanceMask() == y.luminanceMask() && x.backdropFilters().equals(y.backdropFilters())
                && LayerFrames.sameClip(x.backdropShape(), y.backdropShape()); // フィルターは値で比べる記録・図形は値で（M9-1 ⑥）
    }

    private static final LayerEffects PLAIN = new LayerEffects(1f, null, null, false, false, false, null, null);

    /** 全ての保つ層を全面にする（根の段の範囲が無い・フレームの単位の全面。{@link SceneDamage.Rects#everything}）。 */
    void setAllFull(String why) {
        for (int i = 0, n = layers.size(); i < n; i++) rects[i].setFull(why);
    }

    /** 走査の層割り。 */
    public Layerization layers() { return layers; }

    /**
     * 前の走査と保つ層の鍵の列が違うか: 前の走査の層の位置は今の層割りの位置ではない。残る層は全面で、抜けた層の範囲は描画側が根の段で描き直す
     * （{@code RetainedLayers}。M9-2F）ので、前の走査の層の中の項目の範囲は振り分けない。
     */
    public boolean renewed() { return renewed; }

    /** 保つ層の数（{@link #layers} の大きさ）。 */
    public int size() { return layers.size(); }

    /** {@code i} 番目の保つ層の描き直す範囲（層の画素の座標）。 */
    public SceneDamage.Rects of(int i) { return rects[i]; }

    /** 走査の終わりに、シーンの値を持ち続けないよう層割りを放す。 */
    void release() { layers = Layerization.NONE; }
}
