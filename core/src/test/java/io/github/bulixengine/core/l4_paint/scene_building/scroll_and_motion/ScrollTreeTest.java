package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.PlacedLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneQuery;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * スクロールの木（property tree の 1 本。BX-279）: スクロール量・sticky・アンカー追従で層を置く式を 1 か所（{@link ScrollTree#place}）に集めたので、
 * 位置を読む全ての読み手（CSSOM の問い {@link SceneQuery}・描き直す範囲の置き場所 {@link PlacedLayer}・当たり判定 {@link SceneHitTest}・
 * 子の一覧 {@link SceneQuery#children}）が、どのスクロール量でも同じ位置を答える。
 */
class ScrollTreeTest {
    private static final int W = 400, H = 360;

    /** 入れ子のスクロールコンテナ・コンテナの中の sticky（コンテナの子でない sticky を含む）・スクロールに追従する固定配置の箱。 */
    private static final String DOC = "<style>body{margin:0}"
            + ".sc{overflow:auto;border:3px solid #000;padding:4px}"
            + ".st{position:sticky;top:6px;height:20px;background:#c00}"
            + ".row{height:30px;background:#eee}"
            + "#a{width:50px;height:20px;anchor-name:--a;background:#00f}"
            + "#t{position:fixed;width:40px;height:16px;position-anchor:--a;top:anchor(bottom);left:anchor(left);background:#0a0}"
            + "</style>"
            + "<div style='height:40px'></div>"
            + "<div id=outer class=sc style='width:320px;height:220px'>"
            + "  <div class=row></div>"
            + "  <div id=wrap style='padding:2px'>"
            + "    <div id=st1 class=st>s1</div>"
            + "    <div class=row></div><div class=row></div>"
            + "    <div id=inner class=sc style='height:110px;margin-left:10px'>"
            + "      <div class=row></div>"
            + "      <div id=wrap2><div id=st2 class=st style='top:0'>s2</div><div class=row></div><div id=a></div><div class=row></div></div>"
            + "      <div class=row></div><div class=row></div><div class=row></div><div class=row></div>"
            + "    </div>"
            + "    <div class=row></div><div class=row></div><div class=row></div><div class=row></div><div class=row></div>"
            + "  </div>"
            + "  <div class=row></div><div class=row></div><div class=row></div>"
            + "</div><div id=t></div>";

    private record Compiled(Document doc, DisplayScene scene) {
        HtmlElement el(String id) {
            return (HtmlElement) doc.root.getElementById(id);
        }
    }

    private static Compiled compile(String html) {
        Document doc = DocumentLoader.parseDocument(html, "", W, H);
        InteractionState ist = doc.root instanceof HtmlDocument hd && hd.interactionState() instanceof InteractionState s ? s : new InteractionState();
        return new Compiled(doc, FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, ist).scene());
    }

    /**
     * 子の一覧（{@link SceneQuery#children}）は、sticky の子をビューポートではなく最も近いスクロールコンテナのポートで貼り付ける（BX-279 の前は、
     * 一覧を作る口が祖先のポートを持たず、コンテナの子でない sticky をビューポートで近似していた）。
     */
    @Test
    void childrenStickToTheNearestScrollPortNotTheViewport() {
        Compiled c = compile(DOC);
        ScrollState scroll = new ScrollState();
        scroll.setScroll(c.el("outer"), 0f, 70f);
        PropertyTrees props = PropertyTrees.of(scroll.offsets(), W, H);
        SceneLocation wrap = SceneQuery.locateById(c.scene, props, "wrap");
        SceneLocation st1 = SceneQuery.locateById(c.scene, props, "st1");
        assertNotNull(wrap);
        assertNotNull(st1);
        // outer のポートの上端は 40 + 3 = 43。top: 6px なので 49 に貼り付く
        assertEquals(49f, st1.y(), 0.01f, "outer のポートに貼り付く");
        SceneLocation viaChildren = null;
        for (SceneLocation k : SceneQuery.children(wrap, props)) if (k.node() == c.el("st1")) viaChildren = k;
        assertNotNull(viaChildren);
        assertEquals(st1.x(), viaChildren.x(), 0.01f);
        assertEquals(st1.y(), viaChildren.y(), 0.01f, "子の一覧も同じポートで貼り付ける");
    }

    /** どのスクロール量でも、CSSOM の問い・子の一覧・描き直す範囲の置き場所・当たり判定が同じ位置を答える。 */
    @Test
    void everyReaderPlacesLayersAlikeAtRandomScrollOffsets() {
        Compiled c = compile(DOC);
        Random rnd = new Random(31);
        String[] ids = {"outer", "wrap", "st1", "inner", "wrap2", "st2", "a", "t"};
        int hits = 0, stuck = 0;
        for (int round = 0; round < 40; round++) {
            ScrollState scroll = new ScrollState();
            scroll.setScroll(c.el("outer"), 0f, round == 0 ? 0f : rnd.nextInt(260));
            scroll.setScroll(c.el("inner"), 0f, round == 0 ? 0f : rnd.nextInt(140));
            PropertyTrees props = PropertyTrees.of(scroll.offsets(), W, H);
            String what = "round " + round;

            Map<HtmlNode, SceneLocation> query = SceneQuery.indexAllElements(c.scene, props);
            Map<HtmlNode, float[]> placed = placedPositions(c.scene, props);
            Map<HtmlNode, float[]> listed = listedPositions(c.scene, props);
            for (String id : ids) {
                HtmlElement el = c.el(id);
                SceneLocation q = query.get(el);
                assertEquals(q, io.github.bulixengine.core.l5_host.live_view.node_geometry.BoxLayoutQuery.locate(c.scene, props, el), what + " #" + id + " 番号の範囲で絞った道（BX-352）");
                assertNotNull(q, what + " #" + id);
                float[] p = placed.get(el), l = listed.get(el);
                assertNotNull(p, what + " #" + id + " の置き場所");
                assertNotNull(l, what + " #" + id + " の子の一覧");
                assertEquals(q.x(), p[0], 0.001f, what + " #" + id + " x（置き場所）");
                assertEquals(q.y(), p[1], 0.001f, what + " #" + id + " y（置き場所）");
                assertEquals(q.x(), l[0], 0.001f, what + " #" + id + " x（子の一覧）");
                assertEquals(q.y(), l[1], 0.001f, what + " #" + id + " y（子の一覧）");
            }
            // sticky と追従する箱は、見えていれば当たり判定が同じ位置で自分を返す（手前に重なる箱の無い点で）
            for (String id : new String[]{"st1", "st2", "t"}) {
                SceneLocation q = query.get(c.el(id));
                double px = q.x() + 2, py = q.y() + q.h() / 2;
                if (!visibleThroughPorts(c, query, id, px, py)) continue;
                SceneHit hit = SceneHitTest.hitTest(c.scene, SceneHitTest.Context.of(props), px, py);
                assertNotNull(hit, what + " #" + id + " の当たり判定");
                assertTrue(isSelfOrDescendant(hit.layer().node(), c.el(id)), what + " #" + id + " の当たり判定 → " + hit.layer());
                hits++;
            }
            if (query.get(c.el("st2")).stickyDy() > 0f) stuck++;
        }
        assertTrue(hits >= 40, "当たり判定を確かめた数 " + hits);
        assertTrue(stuck >= 5, "入れ子のコンテナで貼り付いた回の数 " + stuck);
    }

    /** 点がスクロールコンテナのポートの中か（ポートの外の sticky は切られて当たらない）。 */
    private static boolean visibleThroughPorts(Compiled c, Map<HtmlNode, SceneLocation> q, String id, double px, double py) {
        if (id.equals("t")) return true;
        SceneLocation t = q.get(c.el("t")); // 固定配置の #t は文書の後ろにあって手前に重なる
        if (px >= t.x() - 1 && px <= t.x() + t.w() + 1 && py >= t.y() - 1 && py <= t.y() + t.h() + 1) return false;
        for (String sc : id.equals("st2") ? new String[]{"outer", "inner"} : new String[]{"outer"}) {
            SceneLocation p = q.get(c.el(sc));
            if (px < p.x() + p.bL() || px > p.x() + p.w() - p.bR() || py < p.y() + p.bT() + 1 || py > p.y() + p.h() - p.bB() - 1) return false;
        }
        // st2 は外の sticky st1（outer のポートの上に貼り付く）に覆われうる
        if (id.equals("st2")) {
            SceneLocation s1 = q.get(c.el("st1"));
            if (py >= s1.y() - 1 && py <= s1.y() + s1.h() + 1) return false;
        }
        return true;
    }

    private static boolean isSelfOrDescendant(HtmlNode n, HtmlNode of) {
        for (HtmlNode p = n; p != null; p = p.parent()) if (p == of) return true;
        return false;
    }

    /** 描き直す範囲がたどる置き場所（{@link PlacedLayer#child}）の位置。 */
    private static Map<HtmlNode, float[]> placedPositions(DisplayScene scene, PropertyTrees props) {
        Map<HtmlNode, float[]> out = new IdentityHashMap<>();
        List<PlacedLayer> todo = new ArrayList<>(List.of(PlacedLayer.root(scene.root, props)));
        while (!todo.isEmpty()) {
            PlacedLayer p = todo.removeLast();
            if (p.layer.node() != null && !p.layer.anonymous()) out.putIfAbsent(p.layer.node(), new float[]{p.x, p.y});
            SceneChildren sc = p.layer.children;
            for (int k = 0; k < sc.chunks.length; k++) {
                for (SceneLayer l : sc.chunks[k].layers) todo.add(p.child(l, sc.chunkX[k], sc.chunkY[k], props));
            }
        }
        return out;
    }

    /** 子の一覧（{@link SceneQuery#children}）を根から重ねて得る位置。 */
    private static Map<HtmlNode, float[]> listedPositions(DisplayScene scene, PropertyTrees props) {
        Map<HtmlNode, float[]> out = new HashMap<>();
        SceneLocation root = SceneQuery.indexAllElements(scene, props).values().stream()
                .filter(l -> l.layer() == scene.root).findFirst().orElseThrow();
        List<SceneLocation> todo = new ArrayList<>(List.of(root));
        while (!todo.isEmpty()) {
            SceneLocation l = todo.removeLast();
            if (l.node() != null && !l.anonymous()) out.putIfAbsent(l.node(), new float[]{l.x(), l.y()});
            todo.addAll(SceneQuery.children(l, props));
        }
        return out;
    }
}
