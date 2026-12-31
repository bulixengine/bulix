package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import io.github.bulixengine.core.l4_paint.renderer_ports.LayerStore;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;

/**
 * 保つ層の置き場が層割りを保てなかった理由と、再び試す入力（BX-313E。計画書 §3.5 BX-313E・§2.3 の L4b）: CPU と GPU の置き場が共有する簿記
 * {@link RetainedLayers} の 1 層のメモ（直近の 1 件だけ）。置き場は前のフレームの拒否を覚えず、{@link LayerStore#GIVE_UP} の理由と範囲と
 * 入力を答えるだけ（{@link LayerStore#refusal}・{@link LayerStore#inputs}）。以前は置き場ごとに層割りの形の鍵だけを覚え、鍵が同じ間は
 * 背景が不透明になっても、変形や切り抜きが変わっても試さなかった。
 *
 * <p>同じ層割りを保たないのは、次の全てが拒否したときと同じ間だけ: 形（{@link Layerization.Shape}。鍵と倍率の値等価）・理由ごとの範囲に依らない
 * 入力（塗りの色と根の分離・作業用の層の予算の空き。資源は増えたら試す）・シーンの違い（このフレームの {@link SceneDamage} が全面でなく、拒否した
 * 範囲〈背景を読んだ範囲・受け取れなかった層の範囲〉に掛からない）。補間だけで動くフレームはシーンが変わらないので試さない（毎フレーム 2 度
 * 走査しない）。試して保てれば記録を捨て、また保てなければ新しい理由と入力で覚え直す。採否が画素を変えることはない（保てない層割りは、その
 * フレームを層を保たずに描き直す）ので、入力を細かく見ない場合の損は 2 度の走査だけ。</p>
 *
 * <p>スレッドセーフではない。</p>
 */
final class RetainRefusal {
    /** 理由（0 は覚えていない）。 */
    private int reason;
    private Layerization.Shape shape;
    private long inputs;
    /** 拒否した範囲（デバイス画素 {@code {x0, y0, x1, y1}}。{@code x1 <= x0} は範囲に依らない）。 */
    private final int[] area = new int[4];
    /** 置き場が拒否した回数（診断と試験。走査をやり直した回数）。 */
    long count;

    /** 今のフレームに聞かれた層割りの形（{@link #record} が覚える。{@link #holds} が書く）。 */
    private Layerization.Shape asked;

    /**
     * 層割り {@code wanted} を、前の拒否と同じ事情として保たないか。{@code damage} はこのフレームのシーンの違い（CSS px。null は違いを知らない:
     * 同じフレームの描き直しと試験の問い合わせ）。{@code evaluate} なら、拒否が成り立たないときに記録を捨てる（走査の始め）。
     */
    boolean holds(Layerization wanted, SceneDamage.Rects damage, LayerStore store, float dpr, boolean evaluate) {
        if (evaluate) asked = wanted.shape();
        if (reason == 0) return false;
        boolean same = wanted.shape().equals(shape) && !inputsChanged(store.inputs(reason)) && !sceneChanged(damage, dpr);
        if (!same && evaluate) reason = 0;
        return same;
    }

    /** 置き場が今のフレームの層割りを拒んだ: 理由と範囲と入力を覚える（{@link #holds} で聞かれた形の組として）。 */
    void record(LayerStore store) {
        count++;
        int why = store.refusal(area);
        if (why == 0 || asked == null) return; // 理由の無い拒否は覚えない（次のフレームにまた試す）
        reason = why;
        shape = asked;
        inputs = store.inputs(why);
    }

    /** 範囲に依らない入力が変わったか（資源は増えたときだけ。減ればなおさら足りない）。 */
    private boolean inputsChanged(double now) {
        return reason == LayerStore.RESOURCE ? now > inputs : now != inputs;
    }

    /** シーンの違いが拒否した範囲に掛かるか（全面の違いはいつも掛かる）。 */
    private boolean sceneChanged(SceneDamage.Rects damage, float dpr) {
        if (damage == null || damage.isEmpty()) return false;
        if (damage.full()) return true;
        if (area[2] <= area[0] || area[3] <= area[1]) return false;
        float k = 1f / dpr;
        return damage.intersects(area[0] * k, area[1] * k, area[2] * k, area[3] * k);
    }

    /** 覚えている理由（0 は無い。試験）。 */
    int reason() { return reason; }
}
