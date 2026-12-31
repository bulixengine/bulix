package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Group;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Resolved;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.CompositeOp;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.PaintParts;

import java.util.ArrayList;
import java.util.List;

/**
 * マスクの層を挟んだグループの鎖の作り手（{@link SceneWalker} の部品。1 回の走査の間だけ状態を持つ。BX-399C で走査から分けた）: マスク画像の項目の鎖
 * （{@link #maskChain}）と、{@code background-clip: text} の背景とその文字の鎖（{@link #clipTextChain}）。
 */
final class MaskGroups {
    /** 開いている {@code background-clip: text} の層（背景の並び 1 つ分）・その親の錨・層とマスクの鎖・マスクの文字を描き始めたか（BX-323B ②）。 */
    private Group clipText;
    private WalkAnchor clipTextParent;
    private List<Group> clipTextChain, clipTextMaskChain;
    private boolean clipTextInMask;
    private int clipTextSeq;

    /** 走査の終わり: 錨への参照と番号を捨てる。 */
    void reset() {
        clipText = null;
        clipTextParent = null;
        clipTextChain = clipTextMaskChain = null;
        clipTextSeq = 0;
    }

    /** 文字の形で切る層に続かない項目を描く（次の {@code background-clip: text} の背景は新しい層）。 */
    void closeClipText() { clipText = null; }

    /**
     * {@code background-clip: text} の項目（{@code DrawOps#CLIP_TEXT}）の鎖（BX-323B ②）: 背景の項目は祖先のグループの鎖の後ろに文字の形で切る層を
     * 足し（続けて並ぶ背景は同じ層、マスクの文字の後の背景は次の層）、マスクの文字はその層のマスクの層に描く。組み立てが背景の並びの直後に
     * 同じ親の錨で文字を差し込む（{@code ItemComposer#composeAll}）。切る層が無い（背景を描かなかった）文字は描かない（null）。
     */
    List<Group> clipTextChain(Resolved r, WalkAnchor parent, boolean mask) {
        if (mask) {
            if (clipText == null || parent != clipTextParent) return null;
            clipTextInMask = true;
            return clipTextMaskChain;
        }
        if (clipText == null || clipTextInMask || parent != clipTextParent) {
            clipTextSeq += 2;
            Matrix2D pose = r.pose();
            double[] map = {pose.a(), pose.b(), pose.c(), pose.d()};
            List<Group> base = r.groups();
            clipText = new Group(0, -1, clipTextSeq, 1f, LayerSpec.CLIP_TEXT, map, false, pose, null, true);
            clipTextParent = parent;
            clipTextInMask = false;
            clipTextChain = new ArrayList<>(base.size() + 1);
            clipTextChain.addAll(base);
            clipTextChain.add(clipText);
            clipTextMaskChain = new ArrayList<>(base.size() + 2);
            clipTextMaskChain.addAll(clipTextChain);
            clipTextMaskChain.add(new Group(0, -1, clipTextSeq + 1, 1f, null, map, true, pose, null, true));
        }
        return clipTextChain;
    }

    /**
     * マスク画像を描く項目の鎖: 祖先のグループの鎖の、マスクを持つ箱（項目の親の錨 {@code owner}）のグループの後ろにマスクの層を挟む（BX-230）。
     * 層の中身は錨の子孫なので、ほかの項目の鎖は親子の鎖のまま。{@code mask-composite} が {@code add} でないマスクの層（鍵 {@code key} の
     * 項目の層）は、マスクの層の中の層にまとめ、閉じるときに層の全体を演算で下の層の結果へ重ねる（BX-323B ②。層は下から順に描く）。
     */
    static List<Group> maskChain(WalkPoses poses, WalkAnchor owner, List<Group> base, long key) {
        if (owner == null) return base;
        int seq = poses.seqOf(owner);
        for (int gi = 0, gn = base.size(); gi < gn; gi++) {
            Group g = base.get(gi);
            if (g.anchor() != seq || g.spec() == null || !g.spec().masked()) continue;
            List<Group> out = new ArrayList<>(gn + 1);
            out.addAll(base.subList(0, gi + 1));
            out.add(new Group(g.box(), g.anchor(), 1, 1f, null, g.map(), true, g.pose(), null, true));
            List<CompositeOp> ops = g.spec().maskComposites();
            int layer = ops.isEmpty() ? -1 : PaintParts.maskLayerOf(key);
            CompositeOp op = layer >= 0 && layer < ops.size() ? ops.get(layer) : CompositeOp.ADD;
            if (op != CompositeOp.ADD) {
                out.add(new Group(g.box(), g.anchor(), 2 + layer, 1f, LayerSpec.maskLayer(op), g.map(), false, g.pose(), null, true));
            }
            out.addAll(base.subList(gi + 1, gn));
            return out;
        }
        return base;
    }
}
