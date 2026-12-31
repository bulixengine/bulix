package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.VideoContent;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneNodeSearch;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneWindows;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import java.util.ArrayList;
import java.util.List;

/**
 * シーンにある動画（{@code <video>}・{@code <audio>}・遠くの GIF）の一覧（BX-226）。ホストのメディアの管理（MOD の
 * {@code WebVideos}）が毎ティック読む。表示項目の列を組まずに、層の描画命令から種類と中身の指定を読む（以前はビューの列を走査していた）。
 *
 * <p>スクロールの窓の外の組んでいないチャンク（BX-271）は、箱の木に {@code <video>}・{@code <audio>} があるチャンクだけを命令つきでその場で組んで読む
 * （見えない所の動画も音を出し続ける）。窓の外の GIF は一覧に入れない（見えない所では進めない）。</p>
 */
public final class SceneMedia {
    private SceneMedia() {}

    /** シーン {@code scene} の動画の命令（描く順ではない。無ければ空）。 */
    public static List<SceneVideo> videos(DisplayScene scene) {
        if (scene == null) return List.of();
        List<SceneVideo> out = new ArrayList<>(0);
        DrawOps.Cursor c = new DrawOps.Cursor();
        for (SceneLayer layer : scene.nodeLayers()) read(layer, c, out);
        SceneWindows.forEachUnbuilt(scene.root, chunk -> {
            if (!holdsPlayer(chunk)) return;
            for (SceneLayer l : chunk.readLayers(true)) SceneNodeSearch.forEachNodeLayer(l, n -> read(n, c, out));
        });
        return out.isEmpty() ? List.of() : out;
    }

    private static void read(SceneLayer layer, DrawOps.Cursor c, List<SceneVideo> out) {
        DrawOps ops = layer.ops();
        if (layer.node() == null || ops == null || ops.count() == 0 || !(layer.def().mediaPlayer() || layer.def().role() == ElementRole.IMG)) return;
        c.reset(ops);
        while (c.next()) {
            if (c.type() != ElementType.VIDEO || c.text() == null) continue;
            VideoContent v = c.content() instanceof VideoContent vc ? vc : VideoContent.PLAIN;
            out.add(new SceneVideo(c.text(), v.loop(), v.muted(), v.playback()));
        }
    }

    /** 組んでいないチャンクの箱の木に {@code <video>}・{@code <audio>} があるか。 */
    private static boolean holdsPlayer(SceneChunk chunk) {
        for (BoxNode b : chunk.latest) if (holdsPlayer(b)) return true;
        return false;
    }

    private static boolean holdsPlayer(BoxNode b) {
        if (b.def.mediaPlayer()) return true;
        for (int i = 0, n = b.children.size(); i < n; i++) if (holdsPlayer(b.children.get(i))) return true;
        return false;
    }
}
