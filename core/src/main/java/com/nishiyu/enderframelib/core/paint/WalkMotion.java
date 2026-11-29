package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.MovingLayers;
import com.nishiyu.enderframelib.core.paint.scene.SceneChunk;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

/**
 * 1 回の走査の、補間でカリングから外す範囲（M3b-4.26。計画書 §1.4 決定 Y）: いま動いている節から根まで（{@link MovingLayers}）と、
 * シーンが変わったフレームで前に描いたシーンと違う（{@code !=}）チャンクのうち補間を宣言しているもの。
 *
 * <p>補間は描くときに目標の変化で始まる（{@link CssAnimator#stateFor}）ので、見えない節も目標が変わったフレームには組む（画面の外から入る・外へ
 * 出る補間）。同じシーンのフレーム（スクロール・補間だけ）では目標が変わらないので、宣言だけの節は見える範囲で決まる。前に描いたシーンと
 * 同じ実体のチャンクは中の層も同じなので、宣言があっても組まない（費用はシーンの変更に比例する）。</p>
 */
final class WalkMotion {
    /** 走査器の外の走査（テストの道具・ホストの中身の集め手）: 補間を宣言したチャンクを全部組む（前に描いたシーンを知らない）。 */
    static final WalkMotion ALL_DECLARED = new WalkMotion(true, null, MovingLayers.NONE);

    /** 前に描いたシーンから変わったか（変わっていなければ、宣言だけの節は見える範囲で決まる）。 */
    final boolean changed;
    /** 前に描いたシーンの根（変わったフレームで対にする相手。無ければ null）。 */
    final SceneLayer prevRoot;
    final MovingLayers moving;

    WalkMotion(boolean changed, SceneLayer prevRoot, MovingLayers moving) {
        this.changed = changed;
        this.prevRoot = changed ? prevRoot : null;
        this.moving = moving != null ? moving : MovingLayers.NONE;
    }

    /** 補間が動いている節がチャンク {@code c} の下にあるか（描く範囲の外でも全部組む）。 */
    boolean moving(SceneChunk c) {
        return moving.contains(c);
    }

    /**
     * 描く範囲の外のチャンク {@code c}（前のシーンの同じ位置のチャンク {@code prev}。無ければ null）の中に、このフレームに補間が始まりうる層が
     * あるか（あれば {@link #starts} で層ごとに選ぶ。無ければチャンクを飛ばす）。
     */
    boolean mayStart(SceneChunk c, SceneChunk prev) {
        return changed && c.declaresMotion && prev != c;
    }

    /**
     * 描く範囲の外の層 {@code l}（前のシーンで対にした層 {@code prev}）で、このフレームに補間が始まりうるか: 補間を宣言し、前に描いたシーンと
     * 違う実体（M3b-4.27）。チャンクが作り直されても（1 つの塊の流れを分けたチャンクは毎回新しい）、前と同じ実体の層は目標が変わらない。
     */
    boolean starts(SceneLayer l, SceneLayer prev) {
        return l.declaresMotion() && prev != l;
    }

    /** 層 {@code l}（前のシーンで対にした層 {@code prev}）の下で、補間が動いている・始まりうるか。 */
    boolean below(SceneLayer l, SceneLayer prev) {
        return moving.contains(l) || (changed && l.declaresMotion() && prev != l);
    }

    /**
     * 前のシーンで対にする子: 前と同じ実体のチャンクなら同じ層、違うチャンクなら同じ位置で同じ節の層（無ければ null。対にならない子の下は
     * 宣言のあるチャンクを全部組む）。
     */
    SceneLayer pair(SceneChunk prevChunk, SceneChunk c, int i, SceneLayer child) {
        if (!changed || prevChunk == null) return null;
        if (prevChunk == c) return child;
        if (i >= prevChunk.layers.length || child.node == null || child.anonymous()) return null;
        SceneLayer p = prevChunk.layers[i];
        return p.node == child.node ? p : null;
    }
}
