package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;

/**
 * ブロックの流れの塊を出るときの状態（{@link FlowChunk#facts}。BX-369）: 流れの箱が始まったか、続く余白 {@code (pos, neg)} が親の下の余白と相殺しないか
 * （{@code ChunkBuilder#cleared}）、この塊で始まったなら最初の
 * 箱の上で相殺した余白 {@code (leadPos, leadNeg)}、外側のマーカーを揃える行がまだ無いか、流れの中のブロックも行も無いか、最後の中身
 * （{@link FlowEntry.Behind}。無ければ null）、この塊が置いた float（塊の原点から）。次の塊はここから {@link FlowEntry} を作る。
 */
public record FlowExit(boolean started, boolean cleared, float pos, float neg, float leadPos, float leadNeg, boolean unmarked, boolean blank, FlowEntry.Behind behind,
                FloatSpace floats) {
}
