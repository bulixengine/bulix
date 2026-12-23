package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.dom.element.ElementRole;

import java.util.List;

/**
 * 3D の場面（{@code <scene-3d>}）の中の板 {@code <ui-panel-3d>} の中身を組む（P6c）。板はそれぞれ独立した整形の根で、包含ブロックは場面の内容
 * ボックス（% の基準）、幅の既定は中身の幅（{@code ua.css} の {@code width: max-content}）。3D の置き場所は世界が決めるので、ここでは全ての板を
 * 内容ボックスの左上に重ねて置く（板の中の座標と文書の座標のずれは、どの板でもこの左上になる）。
 */
final class ScenePanelFlow {
    private ScenePanelFlow() { }

    /** 場面 {@code scene} の板の並び（内容ボックスは {@code cw × ch}）。板が無ければ null。{@code prior} は場面の前回の断片。 */
    static ChunkedFlow layout(BoxNode scene, float cw, float ch, LayoutFragment prior, LayoutSession s) {
        if (!scene.flow.hasBlock() && !scene.flow.hasContents()) return null;
        List<BoxNode> kids = scene.flow.toList();
        PlacedFlow out = null;
        PriorChildren before = null;
        for (int i = 0, n = kids.size(); i < n; i++) {
            BoxNode k = kids.get(i);
            if (k.def.role() != ElementRole.SCENE_PANEL || !k.kind.blockLevel()) continue;
            if (out == null) {
                out = new PlacedFlow(2);
                before = PriorChildren.items(prior, s);
            }
            out.add(s.cache().layout(k, s.space(cw, Float.NaN, Float.NaN, ch, ConstraintSpace.FORMATTING_ROOT), PriorChildren.take(before, k), s), 0, 0);
        }
        return out == null ? null : out.flow(null);
    }
}
