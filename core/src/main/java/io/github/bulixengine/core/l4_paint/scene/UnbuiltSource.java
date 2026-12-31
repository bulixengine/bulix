package io.github.bulixengine.core.l4_paint.scene;

import io.github.bulixengine.core.l3_layout.fragment.LayoutSession;

/**
 * 組んでいないチャンク（{@link SceneChunk#isUnbuilt}。BX-271）を読み手が層に組む文脈。1 つのシーンを組んだ {@link SceneEmitter} の値
 * （書体の会話・命令の口・ビューポート）を写した不変の値で、組むたびに新しい組み立て器を作るので、シーンを組む側の
 * 作業領域を共有しない。組んだ層は記憶しない。
 */
final class UnbuiltSource {
    private final LayoutSession session;
    private final SceneEmitter.OpsSource ops;
    final int vw, vh;

    UnbuiltSource(LayoutSession session, SceneEmitter.OpsSource ops, int vw, int vh) {
        this.session = session;
        this.ops = ops;
        this.vw = vw;
        this.vh = vh;
    }

    /** 同じ文脈（命令の口とビューポート）か。組み立て器は同じなら前の値を渡す。 */
    boolean same(SceneEmitter.OpsSource o, int w, int h) {
        return ops == o && vw == w && vh == h;
    }

    /** チャンク {@code c} の層を、入力から窓を掛けずに組む（{@code withOps} なら描画命令も）。 */
    SceneLayer[] build(SceneChunk c, boolean withOps) {
        SceneEmitter e = new SceneEmitter(session);
        if (withOps && ops != null) e.opsSource(ops);
        return e.materialize(c, vw, vh);
    }
}
