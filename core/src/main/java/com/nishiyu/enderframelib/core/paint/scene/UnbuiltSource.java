package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.layout.fragment.LayoutSession;

import java.util.Map;

/**
 * 組んでいないチャンク（{@link SceneChunk#isUnbuilt}。M3d-1）を読み手が層に組む文脈。1 つのシーンを組んだ {@link SceneEmitter} の値
 * （書体の会話・キーフレーム・命令の口・ビューポート）を写した不変の値で、組むたびに新しい組み立て器を作るので、シーンを組む側の
 * 作業領域を共有しない。組んだ層は記憶しない。
 */
final class UnbuiltSource {
    private final LayoutSession session;
    private final Map<String, Keyframes> keyframes;
    private final SceneEmitter.OpsSource ops;
    final int vw, vh;

    UnbuiltSource(LayoutSession session, Map<String, Keyframes> keyframes, SceneEmitter.OpsSource ops, int vw, int vh) {
        this.session = session;
        this.keyframes = keyframes;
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
        SceneEmitter e = new SceneEmitter(session, keyframes);
        if (withOps && ops != null) e.opsSource(ops);
        return e.materialize(c, vw, vh);
    }
}
