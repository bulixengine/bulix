package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;

/**
 * シーンの補間（{@code @keyframes}・{@code transition}）が描き続けさせる時刻（M3b-4.24b。表示項目の列を組まずに、層の描画命令から読む。
 * 以前はホストが描画器の準備した列を走査していた）。補間を持つ層の印（包含矩形が動く層 {@link SceneLayer#hasDynamicBounds}。祖先へ伝わる）の
 * 無い部分木には下りない。
 */
public final class SceneAnimations {
    private SceneAnimations() {}

    /**
     * シーン {@code scene} の補間を、時刻 {@code nowMs} から描き続ける終わりの時刻（無限に続くものがあれば {@link Long#MAX_VALUE}、無ければ
     * {@code nowMs}）。opacity・transform・色は描画側が補間するので、再レイアウトの後はその長さの間描き続ける。
     */
    public static long until(DisplayScene scene, long nowMs) {
        return scene == null ? nowMs : until(scene.root, nowMs, nowMs, new DrawOps.Cursor());
    }

    private static long until(SceneLayer layer, long nowMs, long until, DrawOps.Cursor c) {
        if (!layer.ops().isEmpty()) {
            for (c.reset(layer.ops()); c.next(); ) {
                AnimationSpec spec = c.animDef();
                if (spec != null && spec.durationMs() > 0 && !spec.frames().isEmpty()) {
                    if (spec.infinite()) return Long.MAX_VALUE;
                    until = Math.max(until, nowMs + spec.delayMs() + (long) Math.ceil(spec.durationMs() * spec.iterationCount()) + 50);
                }
                if (c.transitionDuration() > 0) until = Math.max(until, nowMs + c.transitionDuration() + 50);
            }
        }
        for (SceneChunk chunk : layer.children.chunks) {
            for (SceneLayer child : chunk.layers) {
                if (!child.hasDynamicBounds()) continue;
                until = until(child, nowMs, until, c);
                if (until == Long.MAX_VALUE) return until;
            }
        }
        return until;
    }
}