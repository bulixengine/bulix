package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 不変の {@link DisplayScene} と {@link PropertyTrees} から要素の位置・寸法・索引を直接答える
 * 状態を持たない静的問い合わせユーティリティ（M3b-3。旧 {@code SceneBox}/{@code PaintBox} を置き換える）。
 */
public final class SceneQuery {
    private SceneQuery() { }

    /**
     * 要素 {@code path[0]} に対応する最初の非匿名要素を返す（無ければ null）。{@code path} は要素とその祖先（文書の根まで。DOM を辿るのは
     * 問う側のホスト。描画の型は DOM を読まない〔M8-8 ②〕）。スクロールの窓の外の組んでいないチャンクにある要素は、そのチャンクだけを
     * その場で組んで答える（{@link SceneChunk#readLayers}。M3d-1。以下の 2 つも同じ）。
     */
    public static SceneLocation locate(DisplayScene scene, PropertyTrees properties, HtmlNode[] path) {
        if (scene == null || path == null || path.length == 0 || path[0] == null) return null;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        return findFirst(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, path, null, 0, new float[3], null);
    }

    /** 節の鍵（{@link HtmlNode#key()}。{@code id} 属性があればその値）が {@code id} の最初の非匿名要素を返す。 */
    public static SceneLocation locateById(DisplayScene scene, PropertyTrees properties, String id) {
        if (scene == null || id == null || id.isEmpty()) return null;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        return findFirst(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, null, id, 0, new float[3], null);
    }

    /** 文書内の一意な数値 {@code nodeId} で要素を引く（無ければ null）。 */
    public static SceneLocation locateByNodeId(DisplayScene scene, PropertyTrees properties, int nodeId) {
        if (scene == null || nodeId <= 0) return null;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        return findFirst(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, null, null, nodeId, new float[3], null);
    }

    /** 組んでいないチャンク {@code c} の子の部分木に、問いの要素がありうるか（あれば組んで下りる。箱の木と問いの祖先の並びだけを読む）。 */
    private static boolean mayHold(SceneChunk c, HtmlNode[] path, String targetId, int targetNodeId) {
        for (int i = 0; i < c.latest.length; i++) {
            if (holds(c.latest[i], path, targetId, targetNodeId)) return true;
        }
        return false;
    }

    /** ID は {@link HtmlNode#key()}（{@code id} 属性があればその値）で照らす。 */
    private static boolean holds(com.nishiyu.enderframelib.core.box.BoxNode b, HtmlNode[] path, String targetId, int targetNodeId) {
        if (path != null) { // 子の箱の節が問いの要素か祖先なら、その子の下にある
            if (b.node == null) return false;
            for (HtmlNode n : path) if (n == b.node) return true;
            return false;
        }
        HtmlNode n = b.generated() ? null : b.node;
        if (n != null && (n.nodeId() == targetNodeId || (targetId != null && targetId.equals(n.key())))) return true;
        for (int i = 0, k = b.children.size(); i < k; i++) {
            if (holds(b.children.get(i), null, targetId, targetNodeId)) return true;
        }
        return false;
    }

    private static SceneLocation findFirst(SceneLayer layer, float lx, float ly, float parentOriginX, float parentOriginY,
                                     float portX, float portY, float portW, float portH, float stickyDy, OofBases bases,
                                     PropertyTrees properties, HtmlNode[] path, String targetId, int targetNodeId, float[] tmp3,
                                     List<SceneLocation> every) {
        HtmlNode targetNode = path != null ? path[0] : null;
        if (!layer.anonymous()) {
            if (targetNode != null && layer.node == targetNode && !targetNode.isPseudoNode()) {
                SceneLocation hit = new SceneLocation(layer, lx, ly, parentOriginX, parentOriginY, portX, portY, portW, portH, stickyDy, bases);
                if (every == null) return hit;
                every.add(hit); // 1 対多（段組の列ごとの断片。M3c）: 全部を集める
            }
            if (targetNodeId > 0 && layer.nodeId == targetNodeId) {
                return new SceneLocation(layer, lx, ly, parentOriginX, parentOriginY, portX, portY, portW, portH, stickyDy, bases);
            }
            if (targetId != null && layer.node != null && !layer.node.isPseudoNode() && targetId.equals(layer.node.key())) {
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
        for (int k = 0; k < sc.chunks.length; k++) {
            SceneChunk c = sc.chunks[k];
            float cx = sc.chunkX[k], cy = sc.chunkY[k];
            if (c.isUnbuilt() && !mayHold(c, path, targetId, targetNodeId)) continue;
            for (SceneLayer child : c.readLayers(false)) {
                tree.place(layer, lx, ly, cox, coy, px, py, pw, ph, cx, cy, child, kb, tmp3);
                SceneLocation hit = findFirst(child, tmp3[0], tmp3[1], cox, coy, px, py, pw, ph, tmp3[2], kb,
                        properties, path, targetId, targetNodeId, tmp3, every);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    /**
     * 組んだ層の要素（疑似要素を除く）の {@code HtmlNode -> SceneLocation} 索引を 1 パス（O(N)）で作る。スクロールの窓の外の組んでいないチャンクの
     * 要素は含まない（M3d-1。それらは {@link #locate} が引く。全部が要る読み手は {@link #indexAllElements}）。
     */
    public static Map<HtmlNode, SceneLocation> indexElements(DisplayScene scene, PropertyTrees properties) {
        return index(scene, properties, false);
    }

    /**
     * 文書の全要素（疑似要素を除く）の索引。組んでいないチャンクも命令なしでその場で組んで含める（M3d-1。費用は文書の大きさに比例するので、
     * 全部を巡る問い〔フォーカスの巡回〕だけが使う。組んだ層は記憶しない）。
     */
    public static Map<HtmlNode, SceneLocation> indexAllElements(DisplayScene scene, PropertyTrees properties) {
        return index(scene, properties, true);
    }

    private static Map<HtmlNode, SceneLocation> index(DisplayScene scene, PropertyTrees properties, boolean all) {
        Map<HtmlNode, SceneLocation> out = new IdentityHashMap<>();
        if (scene == null) return out;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        walk(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, loc -> {
            if (loc.layer().node != null && !loc.layer().node.isPseudoNode()) {
                out.putIfAbsent(loc.layer().node, loc);
            }
        }, new float[3], all);
        return out;
    }

    /**
     * 要素 {@code path[0]}（{@code path} は {@link #locate} と同じ）の層の全部（描く順。段組の列ごとに切り出した断片は同じ要素の層が複数ある。M3c）。{@link #locate} と同じたどり方で、
     * 組んでいないチャンクは箱の木で要素を持ちうるものだけへ下りるが、最初の層で止まらず最後までたどるので、断片に分かれた要素
     * （{@link SceneLayer#columnSlice}）の問いだけが使う。
     */
    public static List<SceneLocation> locateAll(DisplayScene scene, PropertyTrees properties, HtmlNode[] path) {
        List<SceneLocation> out = new ArrayList<>(2);
        if (scene == null || path == null || path.length == 0 || path[0] == null || path[0].isPseudoNode()) return out;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, properties);
        findFirst(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), 0f, null, dyn, path, null, 0, new float[3], out);
        return out;
    }

    /** シーン内の組んだ {@link SceneLayer} を解決済み位置つきで走査する（描く範囲。窓の外の組んでいないチャンクは含まない。M3d-1）。 */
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
                walk(child, tmp3[0], tmp3[1], cox, coy, px, py, pw, ph, tmp3[2], kb, properties, visitor, tmp3, all);
            }
        }
    }

    /**
     * 1 つの親 {@link SceneLocation} の直接の子一覧を位置解決して返す（テスト・木走査補助用。組んでいないチャンクの子はその場で組む）。子の枠
     * （原点と最も近いポート）は親の位置が持つ枠から {@link ScrollTree} が求める（M3d-3。以前はポートを持たず、sticky をビューポートで近似していた）。
     */
    public static List<SceneLocation> children(SceneLocation parent, PropertyTrees properties) {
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
            for (SceneLayer child : c.readLayers(false)) {
                tree.place(layer, lx, ly, cox, coy, px, py, pw, ph, cx, cy, child, kb, tmp3);
                out.add(new SceneLocation(child, tmp3[0], tmp3[1], cox, coy, px, py, pw, ph, tmp3[2], kb));
            }
        }
        return out;
    }

    /** {@code <fieldset>} 内の描画される {@code <legend>}（無ければ null）。 */
    public static SceneLocation renderedLegend(SceneLocation fieldset, PropertyTrees properties) {
        for (SceneLocation c : children(fieldset, properties)) {
            if (fieldset.layer().children.isRenderedLegend(c.layer())) {
                return c.layer().display != null && c.layer().display.isNone() ? null : c;
            }
        }
        return null;
    }
}
