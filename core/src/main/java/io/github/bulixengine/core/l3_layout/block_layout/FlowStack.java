package io.github.bulixengine.core.l3_layout.block_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;

/**
 * ブロックの流れを縦に積んだ結果（{@link FlowChunks} が作り、{@link BlockFlow} が箱の高さと外へ出る余白を決めるのに読む。1 回の整形の間だけ）。
 */
final class FlowStack {
    /** 塊と、塊の原点の内容ボックスの上端からの位置（行だけの流れは null）。 */
    final FlowChunk[] chunks;
    final float[] chunkY;
    float contentH;
    /** 流れの箱が始まったか（始まらなければ、余白は箱の上下で隣り合う）。 */
    final boolean started;
    /** 親の上・下の余白と相殺する余白（相殺しなければ 0）。 */
    final float leadPos, leadNeg, trailPos, trailNeg;
    /** 子と子孫が置いた float（内容ボックス基準。外から受け取った分は含まない）。 */
    final FloatSpace floats;

    /** 行だけの流れ（高さ {@code contentH}）。 */
    FlowStack(float contentH) {
        this(null, null, contentH, contentH > 0, 0, 0, 0, 0, FloatSpace.EMPTY);
    }

    FlowStack(FlowChunk[] chunks, float[] chunkY, float contentH, boolean started, float leadPos, float leadNeg, float trailPos, float trailNeg, FloatSpace floats) {
        this.chunks = chunks;
        this.chunkY = chunkY;
        this.contentH = contentH;
        this.started = started;
        this.leadPos = leadPos;
        this.leadNeg = leadNeg;
        this.trailPos = trailPos;
        this.trailNeg = trailNeg;
        this.floats = floats;
    }
}
