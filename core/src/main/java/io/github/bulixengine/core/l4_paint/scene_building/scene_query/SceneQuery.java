package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.OofBases;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollTree;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.TransformTree;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 不変の {@link DisplayScene} と {@link PropertyTrees} から要素の位置・寸法・索引を直接答える
 * 状態を持たない静的問い合わせユーティリティ（BX-197。旧 {@code SceneBox}/{@code PaintBox} を置き換える）。
 */
public final class SceneQuery {
    private SceneQuery() { }

    /**
     * 要素 {@code path[0]} に対応する最初の非匿名要素を返す（無ければ null）。{@code path} は要素とその祖先（文書の根まで。DOM を辿るのは
     * 問う側のホスト。描画の型は DOM を読まない〔BX-330 ②〕）、{@code number} はその要素の節の番号（ホストが節から読む。無ければ 0）。根から、
     * 番号を含む部分木（チャンクと層が子から作って持つ番号の範囲 {@link SceneChunk#nodeLo}・{@link SceneLayer#nodeLo}。BX-237B）だけへ
     * 下り、全層の索引を作らない（BX-352。決定 DP。費用は道の深さ × 道の上のチャンクの数で、文書の大きさに比例しない）。スクロールの窓の外の
     * 組んでいないチャンク（番号の範囲を持たない）にある要素は、祖先の並びを持ちうるチャンクだけをその場で組んで答える（{@link SceneChunk#readLayers}。
     * BX-271。{@link #locateAll} も同じ）。
     */
    public static SceneLocation locate(DisplayScene scene, PropertyTrees properties, HtmlNode[] path, int number) {
        if (scene == null || path == null || path.length == 0 || path[0] == null) return null;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        return findFirst(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, path, null, 0, number, new float[3], null, null);
    }

    /** 層の鍵（{@link SceneLayer#key()}。箱が写した節の鍵で、{@code id} 属性があればその値）が {@code id} の最初の非匿名要素を返す。 */
    public static SceneLocation locateById(DisplayScene scene, PropertyTrees properties, String id) {
        if (scene == null || id == null || id.isEmpty()) return null;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        return findFirst(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, null, id, 0, 0, new float[3], null, null);
    }

    /**
     * 番号 {@code nodeId} の層とその祖先の層の位置（根から順。最後が問いの層。無ければ空）。{@code node} が null でなければ層の節が
     * それと同じ実体のものだけを当てる（番号を再利用した別の節と取り違えない。節は不透明な参照で、中身は読まない）。
     * 番号の範囲で部分木を絞る（費用は道の深さ × 道の上のチャンクの数）。公開のフレームの照会（BX-362。{@code FrameSnapshot}）が、
     * 当たり判定と同じ祖先の変形で矩形を写し、文字の当たりから持ち主の要素を引くのに使う。
     */
    public static List<SceneLocation> pathTo(DisplayScene scene, PropertyTrees properties, int nodeId, Object node) {
        if (scene == null || nodeId <= 0) return List.of();
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        java.util.ArrayDeque<SceneLocation> trail = new java.util.ArrayDeque<>();
        SceneLocation hit = findFirst(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, null, null, nodeId,
                nodeId, new float[3], null, new Trail(trail, node));
        if (hit == null) return List.of();
        List<SceneLocation> out = new ArrayList<>(trail.size() + 1);
        out.addAll(trail);
        out.add(hit);
        return out;
    }

    /**
     * 道 {@code path}（{@link #pathTo}。根から要素まで）の最後の要素の枠の箱を、道の上の層の今の姿勢（変形の木。補間の途中の姿勢を含む）で
     * 前向きに写した外接矩形 {@code {x, y, w, h}}（CSS px。当たり判定が点を戻すのと同じ層と同じ姿勢）。段組の列ごとに切り出した要素は全部の
     * 断片の矩形を合わせる。道が空なら null。
     */
    public static float[] bounds(DisplayScene scene, PropertyTrees properties, List<SceneLocation> path) {
        if (path.isEmpty()) return null;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        float[] r = borderBox(scene, dyn, path);
        double[] xs = {r[0], r[0] + r[2], r[0] + r[2], r[0]};
        double[] ys = {r[1], r[1], r[1] + r[3], r[1] + r[3]};
        float[] pose = new float[TransformTree.POSE];
        boolean transformed = false;
        for (int i = path.size() - 1; i >= 0; i--) {
            SceneLocation at = path.get(i);
            if (!dyn.transform.local(at.layer(), pose)) continue;
            TransformTree.forward(xs, ys, at.x(), at.y(), at.layer().w, at.layer().h, pose);
            transformed = true;
        }
        return transformed ? TransformTree.hull(xs, ys) : r;
    }

    /** 道 {@code path} の最後の要素の枠の箱 {@code {x, y, w, h}}（変形の前。段組の列ごとに切り出した要素は、全部の断片を合わせた矩形）。 */
    static float[] borderBox(DisplayScene scene, PropertyTrees dyn, List<SceneLocation> path) {
        SceneLocation box = path.get(path.size() - 1);
        float fx0 = box.x(), fy0 = box.y(), fx1 = box.x() + box.w(), fy1 = box.y() + box.h();
        if (box.layer().columnSlice()) {
            List<HtmlNode> nodes = new ArrayList<>(path.size());
            for (int i = path.size() - 1; i >= 0; i--) if (path.get(i).layer().node() != null) nodes.add(path.get(i).layer().node());
            for (SceneLocation f : locateAll(scene, dyn, nodes.toArray(HtmlNode[]::new), box.nodeId())) {
                fx0 = Math.min(fx0, f.x());
                fy0 = Math.min(fy0, f.y());
                fx1 = Math.max(fx1, f.x() + f.w());
                fy1 = Math.max(fy1, f.y() + f.h());
            }
        }
        return new float[] {fx0, fy0, fx1 - fx0, fy1 - fy0};
    }

    /** {@link #pathTo} の道の記録（下りた祖先の位置）と、当てる節の実体（null なら番号だけ）。 */
    private record Trail(java.util.ArrayDeque<SceneLocation> stack, Object node) { }

    /** 組んでいないチャンク {@code c} の子の部分木に、問いの要素がありうるか（あれば組んで下りる。箱の木と問いの祖先の並びだけを読む）。 */
    private static boolean mayHold(SceneChunk c, HtmlNode[] path, String targetId, int targetNodeId) {
        for (int i = 0; i < c.latest.length; i++) {
            if (holds(c.latest[i], path, targetId, targetNodeId)) return true;
        }
        return false;
    }

    /** ID は箱が写した鍵（{@code BoxNode#key()}。{@code id} 属性があればその値。BX-323D）で照らす。 */
    private static boolean holds(io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode b, HtmlNode[] path, String targetId, int targetNodeId) {
        if (path != null) { // 子の箱の節が問いの要素か祖先なら、その子の下にある
            if (b.node == null) return false;
            for (HtmlNode n : path) if (n == b.node) return true;
            return false;
        }
        if (!b.generated() && b.node != null && (b.number == targetNodeId || (targetId != null && targetId.equals(b.key())))) return true;
        for (int i = 0, k = b.children.size(); i < k; i++) {
            if (holds(b.children.get(i), null, targetId, targetNodeId)) return true;
        }
        return false;
    }

    private static SceneLocation findFirst(SceneLayer layer, float lx, float ly, float parentOriginX, float parentOriginY,
                                     float portX, float portY, float portW, float portH, float stickyDy, OofBases bases,
                                     PropertyTrees properties, HtmlNode[] path, String targetId, int targetNodeId, int number,
                                     float[] tmp3, List<SceneLocation> every, Trail trail) {
        HtmlNode targetNode = path != null ? path[0] : null;
        if (!layer.anonymous()) {
            if (targetNode != null && layer.node() == targetNode && !layer.source().virtualNode()) {
                SceneLocation hit = new SceneLocation(layer, lx, ly, parentOriginX, parentOriginY, portX, portY, portW, portH, stickyDy, bases);
                if (every == null) return hit;
                every.add(hit); // 1 対多（段組の列ごとの断片。BX-185）: 全部を集める
            }
            if (targetNodeId > 0 && layer.nodeId() == targetNodeId && (trail == null || trail.node() == null || trail.node() == layer.node())) {
                return new SceneLocation(layer, lx, ly, parentOriginX, parentOriginY, portX, portY, portW, portH, stickyDy, bases);
            }
            if (targetId != null && layer.node() != null && !layer.source().virtualNode() && targetId.equals(layer.key())) {
                return new SceneLocation(layer, lx, ly, parentOriginX, parentOriginY, portX, portY, portW, portH, stickyDy, bases);
            }
        }
        SceneChildren sc = layer.children;
        if (sc.chunks.length == 0) return null;
        ScrollTree tree = properties.scroll;
        float cox = tree.childOriginX(layer, lx, parentOriginX), coy = tree.childOriginY(layer, ly, parentOriginY);
        float px = ScrollTree.childPortX(layer, lx, portX), py = ScrollTree.childPortY(layer, ly, portY);
        float pw = ScrollTree.childPortW(layer, portW), ph = ScrollTree.childPortH(layer, portH);
        OofBases kb = OofBases.enter(layer, cox, coy, bases);
        if (trail != null) trail.stack().addLast(new SceneLocation(layer, lx, ly, parentOriginX, parentOriginY, portX, portY, portW, portH, stickyDy, bases));
        for (int k = 0; k < sc.chunks.length; k++) {
            SceneChunk c = sc.chunks[k];
            if (number > 0 && !c.unbuiltBelow && !covers(number, c.nodeLo, c.nodeHi)) continue; // 番号を含まない部分木へ下りない
            if (c.isUnbuilt() && !mayHold(c, path, targetId, targetNodeId)) continue;
            float cx = sc.chunkX[k], cy = sc.chunkY[k];
            for (SceneLayer child : c.readLayers(false)) {
                if (number > 0 && !child.children.unbuiltBelow && !covers(number, child.nodeLo(), child.nodeHi())) continue;
                tree.place(layer, lx, ly, cox, coy, px, py, pw, ph, cx, cy, child, kb, tmp3);
                SceneLocation hit = findFirst(child, tmp3[0], tmp3[1], cox + cx, coy + cy, px, py, pw, ph, tmp3[2], kb,
                        properties, path, targetId, targetNodeId, number, tmp3, every, trail);
                if (hit != null) return hit;
            }
        }
        if (trail != null) trail.stack().removeLast();
        return null;
    }

    /** 番号 {@code id} が範囲 {@code [lo, hi]} にあるか（範囲は部分木の番号を必ず含む。無い範囲は {@code lo > hi}）。 */
    private static boolean covers(int id, int lo, int hi) {
        return id >= lo && id <= hi;
    }

    /**
     * 文書の全要素（疑似要素を除く）の索引。組んでいないチャンクも命令なしでその場で組んで含める（BX-271。費用は文書の大きさに比例するので、
     * 全部を巡る問い〔フォーカスの巡回〕だけが使う。組んだ層は記憶しない）。
     */
    public static Map<HtmlNode, SceneLocation> indexAllElements(DisplayScene scene, PropertyTrees properties) {
        Map<HtmlNode, SceneLocation> out = new IdentityHashMap<>();
        if (scene == null) return out;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        walk(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, loc -> {
            if (loc.layer().node() != null && !loc.layer().source().virtualNode()) {
                out.putIfAbsent(loc.layer().node(), loc);
            }
        }, new float[3], true);
        return out;
    }

    /**
     * 要素 {@code path[0]}（{@code path}・{@code number} は {@link #locate} と同じ）の層の全部（描く順。段組の列ごとに切り出した断片は同じ要素の層が複数ある。BX-185）。{@link #locate} と同じたどり方で、
     * 組んでいないチャンクは箱の木で要素を持ちうるものだけへ下りるが、最初の層で止まらず最後までたどるので、断片に分かれた要素
     * （{@link SceneLayer#columnSlice}）の問いだけが使う。
     */
    public static List<SceneLocation> locateAll(DisplayScene scene, PropertyTrees properties, HtmlNode[] path, int number) {
        List<SceneLocation> out = new ArrayList<>(2);
        if (scene == null || path == null || path.length == 0 || path[0] == null) return out; // 使い捨ての節の層は findFirst が当てない
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        findFirst(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, path, null, 0, number, new float[3], out, null);
        return out;
    }

    /** シーン内の組んだ {@link SceneLayer} を解決済み位置つきで走査する（描く範囲。窓の外の組んでいないチャンクは含まない。BX-271）。 */
    public static void forEachElement(DisplayScene scene, PropertyTrees properties, Consumer<SceneLocation> visitor) {
        if (scene == null || visitor == null) return;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        walk(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, visitor, new float[3], false);
    }

    private static void walk(SceneLayer layer, float lx, float ly, float parentOriginX, float parentOriginY,
                             float portX, float portY, float portW, float portH, float stickyDy, OofBases bases,
                             PropertyTrees properties, Consumer<SceneLocation> visitor, float[] tmp3, boolean all) {
        visitor.accept(new SceneLocation(layer, lx, ly, parentOriginX, parentOriginY, portX, portY, portW, portH, stickyDy, bases));
        SceneChildren sc = layer.children;
        if (sc.chunks.length == 0) return;
        ScrollTree tree = properties.scroll;
        float cox = tree.childOriginX(layer, lx, parentOriginX), coy = tree.childOriginY(layer, ly, parentOriginY);
        float px = ScrollTree.childPortX(layer, lx, portX), py = ScrollTree.childPortY(layer, ly, portY);
        float pw = ScrollTree.childPortW(layer, portW), ph = ScrollTree.childPortH(layer, portH);
        OofBases kb = OofBases.enter(layer, cox, coy, bases);
        for (int k = 0; k < sc.chunks.length; k++) {
            SceneChunk c = sc.chunks[k];
            float cx = sc.chunkX[k], cy = sc.chunkY[k];
            for (SceneLayer child : all ? c.readLayers(false) : c.layers) {
                tree.place(layer, lx, ly, cox, coy, px, py, pw, ph, cx, cy, child, kb, tmp3);
                walk(child, tmp3[0], tmp3[1], cox + cx, coy + cy, px, py, pw, ph, tmp3[2], kb, properties, visitor, tmp3, all);
            }
        }
    }

    /**
     * 1 つの親 {@link SceneLocation} の直接の子一覧を位置解決して返す（テスト・木走査補助用。組んでいないチャンクの子はその場で組む）。子の枠
     * （原点と最も近いポート）は親の位置が持つ枠から {@link ScrollTree} が求める（BX-279。以前はポートを持たず、sticky をビューポートで近似していた）。
     */
    public static List<SceneLocation> children(SceneLocation parent, PropertyTrees properties) {
        return children(parent, properties, null);
    }

    /** {@link #children(SceneLocation, PropertyTrees)} のうち、包含矩形が {@code near}（null なら全部）に入るチャンクの子（BX-381）。 */
    static List<SceneLocation> children(SceneLocation parent, PropertyTrees properties, SceneLines.Visitor near) {
        if (parent == null || parent.layer().children.chunks.length == 0) return List.of();
        ScrollTree tree = (properties != null ? properties : PropertyTrees.of(null, parent.portW(), parent.portH())).scroll;
        SceneLayer layer = parent.layer();
        float lx = parent.x(), ly = parent.y();
        float cox = tree.childOriginX(layer, lx, parent.originX()), coy = tree.childOriginY(layer, ly, parent.originY());
        float px = ScrollTree.childPortX(layer, lx, parent.portX()), py = ScrollTree.childPortY(layer, ly, parent.portY());
        float pw = ScrollTree.childPortW(layer, parent.portW()), ph = ScrollTree.childPortH(layer, parent.portH());
        SceneChildren sc = layer.children;
        List<SceneLocation> out = new ArrayList<>(sc.size);
        float[] tmp3 = new float[3];
        OofBases kb = OofBases.enter(layer, cox, coy, parent.bases());
        for (int k = 0; k < sc.chunks.length; k++) {
            SceneChunk c = sc.chunks[k];
            float cx = sc.chunkX[k], cy = sc.chunkY[k];
            if (near != null && !c.hasDynamicBounds
                    && !near.near(cox + cx + c.minX, coy + cy + c.minY, cox + cx + c.maxX, coy + cy + c.maxY)) continue;
            for (SceneLayer child : c.readLayers(false)) {
                tree.place(layer, lx, ly, cox, coy, px, py, pw, ph, cx, cy, child, kb, tmp3);
                out.add(new SceneLocation(child, tmp3[0], tmp3[1], cox + cx, coy + cy, px, py, pw, ph, tmp3[2], kb));
            }
        }
        return out;
    }

    /** {@code <fieldset>} 内の描画される {@code <legend>}（無ければ null）。 */
    public static SceneLocation renderedLegend(SceneLocation fieldset, PropertyTrees properties) {
        for (SceneLocation c : children(fieldset, properties)) {
            if (fieldset.layer().children.isRenderedLegend(c.layer())) {
                return c.displayNone() ? null : c;
            }
        }
        return null;
    }
}
