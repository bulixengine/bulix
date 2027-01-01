package io.github.bulixengine.test_support.page_samples;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.OofBases;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollTree;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.SceneRun;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * テスト用の補助（BX-197）: {@link DisplayScene} と {@link PropertyTrees} から箱の配置・寸法を辿る。
 */
public final class TestBoxes {
    private TestBoxes() { }

    /** {@link SceneLayer} に絶対位置と親子を持たせたテスト用の見え方。 */
    public static final class Box {
        public final SceneLayer layer;
        /** 層の DOM の節（生成した箱は null。{@link SceneLayer#node}）。 */
        public final HtmlNode node;
        /** 層の鍵（{@link SceneLayer#key()}。生成した箱は {@code 持ち主_before} など）と要素の名前（{@link SceneLayer#tag}）。 */
        public final String key, tag;
        /** 生成した箱（疑似要素・マーカー・その中の文字・表の匿名の箱）か、文書の外の仮の節（マーカーの画像）の層か。 */
        public final boolean generated;
        public final boolean isAnonymous;
        private final Box parent;
        private final float x, y;
        /** 層の座標の原点（行の中の層の断片の基準。{@code PlacedLayer#originX} と同じ）。 */
        private final float originX, originY;
        private final PropertyTrees dynamic;
        private final float stickyDy;
        /** 祖先の基準の層の子の原点（{@code OofBases}。BX-313C）。 */
        private final OofBases bases;
        private List<Box> kids;

        /** 試験が読む層の要素の名前（節の名前。生成した箱は文字なら {@code #text}、表の匿名の箱は {@code div}、ほかは {@code span}。BX-323C で層から名前を外した）。 */
        private static String tagOf(SceneLayer layer) {
            if (layer.node() != null) return layer.node().tag;
            return layer.source().box.kind == io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind.TEXT ? "#text" : layer.source().box.anonymousTableBox() ? "div" : "span";
        }

        private Box(SceneLayer layer, Box parent, float x, float y, float originX, float originY, PropertyTrees dynamic, float stickyDy, OofBases bases) {
            this.layer = layer;
            this.node = layer.node();
            this.key = layer.key();
            this.tag = tagOf(layer);
            this.generated = layer.node() == null ? layer.source().box.generated() : layer.node().isPseudoNode();
            this.isAnonymous = layer.anonymous();
            this.parent = parent;
            this.x = x;
            this.y = y;
            this.originX = originX;
            this.originY = originY;
            this.dynamic = dynamic;
            this.stickyDy = stickyDy;
            this.bases = bases;
        }

        /** 子を置く（式は描画・当たり判定・CSSOM の問いと同じ {@link ScrollTree#place}。BX-279）。 */
        private Box createChild(SceneLayer c, float chunkOx, float chunkOy) {
            ScrollTree tree = dynamic.scroll;
            boolean origin = layer.isOrigin();
            float ox = origin ? tree.childOriginX(layer, x, 0f) : originX;
            float oy = origin ? tree.childOriginY(layer, y, 0f) : originY;
            float portX = 0f, portY = 0f, portW = dynamic.viewportW(), portH = dynamic.viewportH();
            Box port = this;
            while (port != null && !port.isScrollContainer()) port = port.parent;
            if (port != null) {
                portX = ScrollTree.childPortX(port.layer, port.x, portX);
                portY = ScrollTree.childPortY(port.layer, port.y, portY);
                portW = ScrollTree.childPortW(port.layer, portW);
                portH = ScrollTree.childPortH(port.layer, portH);
            }
            float[] out = new float[3];
            OofBases kb = OofBases.enter(layer, ox, oy, bases);
            tree.place(layer, x, y, ox, oy, portX, portY, portW, portH, chunkOx, chunkOy, c, kb, out);
            return new Box(c, this, out[0], out[1], ox + chunkOx, oy + chunkOy, dynamic, out[2], kb);
        }

        public HtmlNode node() { return node; }
        /** 層の文字（文字の節の中身。生成した文字の箱は箱の文字）。 */
        public String text() { return node != null ? node.text() : layer.source().box.text; }
        public boolean anonymous() { return isAnonymous; }
        public Display display() { return layer.source().display(); }
        public ComputedStyle style() { return new ComputedStyle(layer.source().style()); }
        public ComputedStyle axisStyle() { return style(); }
        public Box paintParent() { return parent; }
        /** 断片（{@link #runs}）の座標の基準: 文字の層は自分の左上、それ以外は層の座標の原点。 */
        public float runsX() { return layer.runsFromSelf() ? x : originX; }
        public float runsY() { return layer.runsFromSelf() ? y : originY; }
        public List<Box> paintChildren() {
            if (kids == null) {
                SceneChildren sc = layer.children;
                List<Box> out = new ArrayList<>(sc.size);
                for (int k = 0; k < sc.chunks.length; k++) {
                    SceneChunk c = sc.chunks[k];
                    float cx = sc.chunkX[k], cy = sc.chunkY[k];
                    for (SceneLayer child : c.readLayers(false)) out.add(createChild(child, cx, cy)); // 窓の外は入力から組む（BX-271）
                }
                kids = out;
            }
            return kids;
        }
        public List<SceneRun> runs() { return layer.ops().runList(); }
        public float x() { return x; }
        public float y() { return y; }
        public float w() { return layer.w; }
        public float h() { return layer.h; }
        public float bT() { return layer.bT(); }
        public float bR() { return layer.bR(); }
        public float bB() { return layer.bB(); }
        public float bL() { return layer.bL(); }
        public float pT() { return layer.pT(); }
        public float pR() { return layer.pR(); }
        public float pB() { return layer.pB(); }
        public float pL() { return layer.pL(); }
        public float mT() { return layer.mT(); }
        public float mR() { return layer.mR(); }
        public float mB() { return layer.mB(); }
        public float mL() { return layer.mL(); }
        public boolean isScrollContainer() { return layer.isScrollContainer(); }
        public boolean isCollapsedTable() { return layer.isCollapsedTable(); }
        public float scrollWidth() { return layer.scrollWidth(); }
        public float scrollHeight() { return layer.scrollHeight(); }
        public boolean isAbsolute() { return layer.isAbsolute(); }
        /** 書字方向の根（座標の写し方が親の内容と違い、自分の書字方向で組んだ箱。BX-307）か。 */
        public boolean isWritingRoot() { return layer.source().box.orthogonal != 0; }
        public boolean displayNone() { return layer.displayNone(); }
        public int displayTraits() {
            Display d = layer.source().display();
            if (d == null) return 0;
            Display.Inner inner = d.inner();
            return (inner == Display.Inner.TABLE_CELL ? 1 : 0) | (d.isNone() ? 2 : 0)
                    | (d.isInlineLevel() && inner != Display.Inner.FLOW ? 4 : 0)
                    | (inner == Display.Inner.FLEX || inner == Display.Inner.GRID ? 8 : 0);
        }
        public float stickyDy() { return stickyDy; }
        /** 段組の列の間の線（絶対位置の矩形 {x, y, w, h}。無ければ null）。 */
        public float[][] columnRules() {
            float[] r = layer.source().columnRules();
            if (r == null) return null;
            float[][] out = new float[r.length / 4][];
            for (int i = 0; i < out.length; i++) out[i] = new float[]{x + r[i * 4], y + r[i * 4 + 1], r[i * 4 + 2], r[i * 4 + 3]};
            return out;
        }
        /** 段組の列で切り出した断片か（同じ節の箱が列ごとにある）。 */
        public boolean columnSlice() { return layer.columnSlice(); }
        public Box renderedLegend() {
            for (Box c : paintChildren()) {
                if (layer.children.isRenderedLegend(c.layer)) return c.displayNone() ? null : c;
            }
            return null;
        }
    }

    public static Box root(DisplayScene scene) {
        return root(scene, (PropertyTrees) null);
    }

    public static Box root(DisplayScene scene, PropertyTrees dynamic) {
        return scene != null ? root(scene.root, dynamic) : null;
    }

    public static Box root(SceneLayer rootLayer, PropertyTrees dynamic) {
        if (rootLayer == null) return null;
        PropertyTrees dyn = dynamic != null ? dynamic : PropertyTrees.of(null, rootLayer.w, rootLayer.h);
        return new Box(rootLayer, null, 0f, 0f, 0f, 0f, dyn, 0f, null);
    }

    public static Box root(FrameRender.Frame frame) {
        return frame != null ? root(frame.scene(), frame.properties()) : null;
    }

    public static Box root(DisplayScene scene, ScrollState scroll, int w, int h) {
        return scene != null ? root(scene, PropertyTrees.of(scroll != null ? scroll.offsets() : null, w, h)) : null;
    }

    public static Box root(EngineView ui) {
        return ui != null ? root(ui.scene(), ui.propertyTrees()) : null;
    }

    public static Box layout(String html, int w, int h) {
        return layout(html, w, h, FontResolver.FALLBACK);
    }

    public static Box layout(String html, int w, int h, FontResolver fonts) {
        Document doc = DocumentLoader.parseDocument(html, "", w, h);
        FrameRender.Frame f = FrameRender.document(doc, w, h, Map.of(), new ScrollState(), fonts, new InteractionState());
        return root(f.scene(), f.properties());
    }

    public static List<TestItem> render(String html, int w, int h) {
        Document doc = DocumentLoader.parseDocument(html, "", w, h);
        return TestItems.of(FrameRender.document(doc, w, h, FontResolver.FALLBACK));
    }

    public static Box find(Box root, String id) {
        if (root == null) return null;
        if (!root.isAnonymous && !root.generated && root.node != null && id.equals(root.node.getAttribute("id"))) return root;
        for (Box c : root.paintChildren()) {
            Box hit = find(c, id);
            if (hit != null) return hit;
        }
        return null;
    }

    /** {@code id} の要素の箱の全部（段組の列ごとの断片を含む。描く順）。 */
    public static List<Box> findAll(Box root, String id) {
        List<Box> out = new ArrayList<>();
        collectById(root, id, out);
        return out;
    }

    private static void collectById(Box box, String id, List<Box> out) {
        if (box == null) return;
        if (!box.isAnonymous && !box.generated && box.node != null && id.equals(box.node.getAttribute("id"))) out.add(box);
        for (Box c : box.paintChildren()) collectById(c, id, out);
    }

    public static Box byNode(Box root, HtmlNode node) {
        if (root == null) return null;
        if (!root.isAnonymous && !root.generated && root.node == node) return root;
        for (Box c : root.paintChildren()) {
            Box hit = byNode(c, node);
            if (hit != null) return hit;
        }
        return null;
    }

    public static List<Box> elements(Box box) {
        List<Box> out = new ArrayList<>();
        collectElements(box, out);
        return out;
    }

    private static void collectElements(Box box, List<Box> out) {
        for (Box c : box.paintChildren()) {
            if (c.isAnonymous) {
                if (!c.key.endsWith("_marker")) collectElements(c, out);
            } else if (c.node != null || c.generated) {
                out.add(c);
            }
        }
    }

    public static List<Box> elementBoxes(Box box) {
        List<Box> out = new ArrayList<>(elements(box));
        out.removeIf(b -> b.node != null ? b.node.nodeType != NodeType.ELEMENT : "#text".equals(b.tag));
        return out;
    }
}
