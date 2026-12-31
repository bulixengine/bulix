package io.github.bulixengine.core.l4_paint.scene_building.scene_layer;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.LayerEffects;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;

/** 層の値（命令・子・飾り）から決まる大きさと長さの純粋関数。シーンを組むときも、組み終えた層を読むときも同じ式を使う。 */
public final class LayerMeasures {
    private LayerMeasures() { }

    /** 自分の変形の前の包含矩形（{@link SceneLayer#contentBounds}）を {@code b} へ書く。{@code clips} は子孫を全て枠の中に描くか。 */
    public static void contentInto(float[] b, DrawOps.Cursor cursor, DrawOps ops, float x, float y, float w, float h, int flags, boolean runsFromSelf, boolean clips,
                            SceneChildren children, LayerEffects effects) {
        b[0] = 0f; b[1] = 0f; b[2] = Math.max(0f, w); b[3] = Math.max(0f, h);
        ops.inkInto(cursor, b, runsFromSelf ? 0f : -x, runsFromSelf ? 0f : -y);
        if (!clips && children.chunks.length > 0) {
            boolean origin = (flags & SceneLayer.FLAG_IS_ORIGIN) != 0;
            float fx = origin ? 0f : -x, fy = origin ? 0f : -y;
            for (int k = 0; k < children.chunks.length; k++) {
                SceneChunk c = children.chunks[k];
                if (c.layers.length == 0) continue;
                float cx = children.chunkX[k] + fx, cy = children.chunkY[k] + fy;
                if (cx + c.minX < b[0]) b[0] = cx + c.minX;
                if (cy + c.minY < b[1]) b[1] = cy + c.minY;
                if (cx + c.maxX > b[2]) b[2] = cx + c.maxX;
                if (cy + c.maxY > b[3]) b[3] = cy + c.maxY;
            }
        }
        float reach = effects != null ? effects.filterReach() : 0f;
        b[0] -= reach;
        b[1] -= reach;
        b[2] += reach;
        b[3] += reach;
    }

    /**
     * 命令 {@code ops} の補間が描き続けさせる長さ（{@link SceneLayer#motionMs}。キーフレームは遅れ＋長さ×回数、遷移は長さに、それぞれ 50 ms を足す。
     * 無限に続けば {@link SceneLayer#MOTION_FOREVER}）。
     */
    public static int ownMotionMs(DrawOps ops, DrawOps.Cursor c) {
        if (ops == null || ops.isEmpty()) return 0;
        if (c == null) c = new DrawOps.Cursor();
        long ext = 0;
        for (c.reset(ops); c.nextEntry(); ) { // 箱の変形・不透明度の補間は錨の記録が持つ
            AnimationSpec spec = c.animDef();
            if (spec != null && spec.durationMs() > 0 && !spec.frames().isEmpty()) {
                if (spec.infinite()) return SceneLayer.MOTION_FOREVER;
                ext = Math.max(ext, spec.delayMs() + (long) Math.ceil(spec.durationMs() * spec.iterationCount()) + 50);
            }
            if (c.transitionDuration() > 0) ext = Math.max(ext, c.transitionDuration() + 50L);
        }
        return (int) Math.min(ext, SceneLayer.MOTION_FOREVER - 1L);
    }
}
