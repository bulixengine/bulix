package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.box.Display;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;
import com.nishiyu.enderframelib.core.layout.model.ScrollState;
import com.nishiyu.enderframelib.common.TestItem;
import com.nishiyu.enderframelib.core.paint.scene.DisplayScene;
import com.nishiyu.enderframelib.core.paint.scene.OofBases;
import com.nishiyu.enderframelib.core.paint.scene.PropertyTrees;
import com.nishiyu.enderframelib.core.paint.scene.SceneChunk;
import com.nishiyu.enderframelib.core.paint.scene.SceneChildren;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.paint.scene.ScrollTree;
import com.nishiyu.enderframelib.core.paint.scene.SceneRun;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * テスト用の補助（M3b-3）: {@link DisplayScene} と {@link PropertyTrees} から箱の配置・寸法を辿る。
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
        private final PropertyTrees dynamic;
        private final float stickyDy;
        /** 祖先の基準の層の子の原点（{@code OofBases}。M9-2C）。 */
        private final OofBases bases;
        private List<Box> kids;

        /** 試験が読む層の要素の名前（節の名前。生成した箱は文字なら {@code #text}、表の匿名の箱は {@code div}、ほかは {@code span}。M9-3C で層から名前を外した）。 */
        private static String tagOf(SceneLayer layer) {
            if (layer.node != null) return layer.node.tag;
            if (layer.box == null) return "";
            return layer.box.kind == com.nishiyu.enderframelib.core.box.BoxKind.TEXT ? "#text" : layer.box.anonymousTableBox() ? "div" : "span";
        }

        private Box(SceneLayer layer, Box parent, float x, float y, PropertyTrees dynamic, float stickyDy, OofBases bases) {
            this.layer = layer;
            this.node = layer.node;
            this.key = layer.key();
            this.tag = tagOf(layer);
            this.generated = layer.node == null ? layer.box != null && layer.box.generated() : layer.node.isPseudoNode();
            this.isAnonymous = layer.anonymous();
            this.parent = parent;
            this.x = x;
            this.y = y;
            this.dynamic = dynamic;
            this.stickyDy = stickyDy;
            this.bases = bases;
        }

        /** 子を置く（式は描画・当たり判定・CSSOM の問いと同じ {@link ScrollTree#place}。M3d-3）。 */
        private Box createChild(SceneLayer c, float chunkOx, float chunkOy) {
            ScrollTree tree = dynamic.scroll;
            Box o = layer.isOrigin() ? this : originParent();
            float ox = o != null ? tree.childOriginX(o.layer, o.x, 0f) : 0f;
            float oy = o != null ? tree.childOriginY(o.layer, o.y, 0f) : 0f;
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
            return new Box(c, this, out[0], out[1], dynamic, out[2], kb);
        }

        public HtmlNode node() { return node; }
        /** 層の文字（文字の節の中身。生成した文字の箱は箱の文字）。 */
        public String text() { return node != null ? node.text() : layer.box != null ? layer.box.text : null; }
        public boolean anonymous() { return isAnonymous; }
        public Display display() { return layer.display; }
        public ComputedStyle style() { return layer.style; }
        public ComputedStyle axisStyle() { return layer.style; }
        public Box paintParent() { return parent; }
        public Box originParent() {
            Box p = parent;
            while (p != null && !p.layer.isOrigin()) p = p.parent;
            return p;
        }
        public List<Box> paintChildren() {
            if (kids == null) {
                SceneChildren sc = layer.children;
                List<Box> out = new ArrayList<>(sc.size);
                for (int k = 0; k < sc.chunks.length; k++) {
                    SceneChunk c = sc.chunks[k];
                    float cx = sc.chunkX[k], cy = sc.chunkY[k];
                    for (SceneLayer child : c.readLayers(false)) out.add(createChild(child, cx, cy)); // 窓の外は入力から組む（M3d-1）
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
        public float bT() { return layer.bT; }
        public float bR() { return layer.bR; }
        public float bB() { return layer.bB; }
        public float bL() { return layer.bL; }
        public float pT() { return layer.pT; }
        public float pR() { return layer.pR; }
        public float pB() { return layer.pB; }
        public float pL() { return layer.pL; }
        public float mT() { return layer.mT; }
        public float mR() { return layer.mR; }
        public float mB() { return layer.mB; }
        public float mL() { return layer.mL; }
        public boolean isScrollContainer() { return layer.isScrollContainer(); }
        public boolean isCollapsedTable() { return layer.isCollapsedTable(); }
        public float scrollWidth() { return layer.scrollWidth; }
        public float scrollHeight() { return layer.scrollHeight; }
        public float lineHeightPx() { return layer.lineHeight; }
        public boolean isAbsolute() { return layer.isAbsolute(); }
        /** 書字方向の根（座標の写し方が親の内容と違い、自分の書字方向で組んだ箱。M8-2）か。 */
        public boolean isWritingRoot() { return layer.box != null && layer.box.orthogonal != 0; }
        public boolean displayNone() { return layer.display != null && layer.display.isNone(); }
        public int displayTraits() {
            Display d = layer.display;
            if (d == null) return 0;
            Display.Inner inner = d.inner();
            return (inner == Display.Inner.TABLE_CELL ? 1 : 0) | (d.isNone() ? 2 : 0)
                    | (d.isInlineLevel() && inner != Display.Inner.FLOW ? 4 : 0)
                    | (inner == Display.Inner.FLEX || inner == Display.Inner.GRID ? 8 : 0);
        }
        public float stickyDy() { return stickyDy; }
        /** 段組の列の間の線（絶対位置の矩形 {x, y, w, h}。無ければ null）。 */
        public float[][] columnRules() {
            float[] r = layer.columnRules();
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
        return new Box(rootLayer, null, 0f, 0f, dyn, 0f, null);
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
        UiDocumentCompiler parser = new UiDocumentCompiler();
        Document doc = parser.parseDocument(html, "", w, h);
        FrameRender.Frame f = FrameRender.document(doc, w, h, Map.of(), new ScrollState(), fonts, new InteractionState());
        return root(f.scene(), f.properties());
    }

    public static List<TestItem> render(String html, int w, int h) {
        UiDocumentCompiler parser = new UiDocumentCompiler();
        Document doc = parser.parseDocument(html, "", w, h);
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
