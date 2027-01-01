package io.github.bulixengine.api.devtools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api_bridge.InspectableView;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 診断の口 {@code Inspector.of(view)}（計画書 §2.5 の BX-362C）: 一致した規則と勝った宣言、箱・包含ブロック・断片、層・変換・
 * クリップ、ビューごとの段の時間、組み直した量、資源。公開 API だけを使う。
 */
class InspectorTest {

    private static final String PAGE = "<html><head><style>"
            + "#a { color: red }"
            + "div { margin-top: 9px }"
            + ".c { color: blue !important; margin: 4px; border: 3px solid black }"
            + "@layer base { div.c { padding: 1px } }"
            + "</style></head><body style='margin:0'>"
            + "<div id='a' class='c' style='color: green; padding: 2px'>styled</div>"
            + "<div id='rel' style='position:relative; width:200px; height:100px'>"
            + "  <div id='abs' style='position:absolute; left:10px; top:10px; width:20px; height:20px'></div>"
            + "  <p id='flow' style='margin:0'>text</p>"
            + "</div>"
            + "<div style='columns:2; column-gap:0; column-fill:auto; width:200px; height:40px'><div id='split' style='height:70px; background:#ccc'></div></div>"
            + "<div id='turned' style='position:relative; z-index:2; width:100px; height:20px; transform: rotate(45deg)'></div>"
            + "<div id='clip' style='overflow:hidden; width:50px; height:50px; clip-path: inset(5px)'></div>"
            + "<div id='gone' style='display:none'></div>"
            + "</body></html>";

    private static View view() {
        View v = BulixEngine.html(PAGE).size(400, 600).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static Element byId(View v, String id) {
        return v.window().getDocument().getElementById(id);
    }

    private static ElementHandle handle(View v, String id) {
        return v.elements().handle(byId(v, id));
    }

    private static ElementReport report(View v, String id) {
        return Inspector.of(v).element(handle(v, id)).orElseThrow();
    }

    /** 組はカスケードが重ねる順（UA → 作者の層 → 作者 → style 属性 → !important）で、宣言の名前ごとに後ろの組が勝つ。 */
    @Test
    void rulesAndWinningDeclarationsFollowTheCascade() {
        try (View v = view()) {
            ElementReport r = report(v, "a");
            assertEquals("div#a.c", r.selector());
            List<MatchedRule> rules = r.rules();
            assertEquals(MatchedRule.Origin.USER_AGENT, rules.getFirst().origin(), "最初は UA の規則（div { display: block }）");
            int layered = indexOf(rules, "div.c", false), idRule = indexOf(rules, "#a", false), important = indexOf(rules, ".c", true);
            assertEquals(List.of("base"), rules.get(layered).layer(), "層の名前");
            assertTrue(layered < idRule, "層の中の規則は層の外の規則より弱い（詳細度が高くても）");
            int inline = -1;
            for (int i = 0; i < rules.size(); i++) if (rules.get(i).source() == MatchedRule.Source.STYLE_ATTRIBUTE) inline = i;
            assertTrue(idRule < inline && inline < important, "style 属性は作者の通常の規則の後、作者の !important の前");
            Map<String, Declaration> d = r.declarations();
            assertEquals("blue", d.get("color").value(), "!important が style 属性に勝つ");
            assertEquals(important, d.get("color").rule());
            assertEquals("2px", d.get("padding").value(), "style 属性が層の中の規則に勝つ");
            assertEquals("4px", d.get("margin").value());
            assertFalse(d.containsKey("margin-top"), "後から重ねたショートハンド（.c の margin）が消した弱いロングハンド（div の margin-top）は勝っていない");
            assertEquals(new BoxEdges(4, 4, 4, 4), r.margin());
            assertEquals(new BoxEdges(3, 3, 3, 3), r.border());
            assertEquals(new BoxEdges(2, 2, 2, 2), r.padding());
            DOMRect b = r.borderBox();
            assertEquals(4, b.getX(), 1e-3, "margin の内側");
            assertEquals(400 - 8, b.getWidth(), 1e-3);
        }
    }

    private static int indexOf(List<MatchedRule> rules, String selector, boolean important) {
        for (int i = 0; i < rules.size(); i++) {
            MatchedRule m = rules.get(i);
            if (m.source() == MatchedRule.Source.RULE && selector.equals(m.selector()) && m.important() == important) return i;
        }
        throw new AssertionError("組が無い: " + selector + " " + important + " / " + rules);
    }

    /** 包含ブロックは配置の仕方で決まり、列に分かれた箱は断片ごとの矩形を持つ。 */
    @Test
    void containingBlocksAndFragments() {
        try (View v = view()) {
            assertEquals(handle(v, "rel"), report(v, "abs").containingBlock(), "絶対配置は位置指定の祖先");
            assertEquals(handle(v, "rel"), report(v, "flow").containingBlock(), "流れの中の箱は最も近いブロック容器");
            assertEquals(v.elements().handle(v.window().getDocument().getBody()), report(v, "rel").containingBlock());
            List<DOMRect> parts = report(v, "split").fragments();
            assertEquals(2, parts.size(), "段組で 2 つの列に分かれた箱は列ごとの断片");
            assertTrue(parts.get(1).getX() > parts.get(0).getX(), "2 つ目の断片は右の列");
            assertEquals(1, report(v, "a").fragments().size());
        }
    }

    /** 層は描く順の種類・変形・切り抜きを持ち、変形を掛けた外接矩形はフレームの写しの値と同じ。 */
    @Test
    void layersReportStackingTransformAndClip() {
        try (View v = view()) {
            LayerReport turned = report(v, "turned").layer();
            assertTrue(turned.stackingContext(), "z-index のある位置指定の箱は重ね合わせの文脈");
            assertEquals(2, turned.zIndex());
            assertTrue(turned.transformed());
            assertTrue(turned.transformedBounds().getHeight() > 50, "45° 回した 100×20 の外接矩形は高い: " + turned.transformedBounds().getHeight());
            DOMRect drawn = v.frames().committed().orElseThrow().bounds(handle(v, "turned")).orElseThrow();
            assertEquals(drawn.getHeight(), turned.transformedBounds().getHeight(), 1e-3, "FrameSnapshot#bounds と同じ");
            LayerReport clip = report(v, "clip").layer();
            assertTrue(clip.clipsDescendants());
            assertTrue(clip.clipPath());
            assertFalse(clip.transformed());
            LayerReport plain = report(v, "flow").layer();
            assertFalse(plain.stackingContext());
            assertFalse(plain.clipsDescendants() || plain.clipPath() || plain.transformed());
        }
    }

    /** 段の時間はビューごとで、入れたときだけ測る。止めても集計は残り、消せる。 */
    @Test
    void stagesAreMeasuredPerViewOnlyWhileProfiling() {
        try (View a = view(); View b = view()) {
            Inspector ia = Inspector.of(a);
            assertSame(ia, Inspector.of(a), "1 つのビューに 1 つ");
            assertTrue(ia.stages().isEmpty(), "既定は測らない");
            ia.profile(true);
            byId(a, "a").setAttribute("style", "color: green; padding: 5px");
            byId(b, "a").setAttribute("style", "color: green; padding: 6px");
            a.frame(16, false);
            b.frame(16, false);
            List<String> names = ia.stages().stream().map(StageTime::stage).toList();
            assertTrue(names.contains("box-tree") && names.contains("layout") && names.contains("paint-tree"), "論理の側の段: " + names);
            assertTrue(names.contains("paint(cpu)"), "描画の段: " + names);
            assertTrue(Inspector.of(b).stages().isEmpty(), "もう片方のビューの段は混ざらない");
            ia.profile(false);
            long layouts = count(ia, "layout");
            byId(a, "a").setAttribute("style", "color: green; padding: 7px");
            a.frame(32, false);
            assertEquals(layouts, count(ia, "layout"), "止めた後は測らない");
            ia.resetStages();
            assertTrue(ia.stages().isEmpty());
        }
    }

    private static long count(Inspector in, String stage) {
        return in.stages().stream().filter(s -> s.stage().equals(stage)).mapToLong(StageTime::count).sum();
    }

    /** 組み直した量は確定したフレームと一緒に進み、変えた分だけ増える。資源はビューの使用量と同じ。 */
    @Test
    void workCountsCommittedFramesAndRebuilds() {
        try (View v = view()) {
            Inspector in = Inspector.of(v);
            FrameWork before = in.work();
            assertEquals(v.frames().committed().orElseThrow().frameNumber(), before.frame());
            byId(v, "a").setAttribute("style", "color: green; padding: 9px");
            v.frame(16, false);
            FrameWork after = in.work();
            assertEquals(before.frame() + 1, after.frame());
            assertTrue(after.restyledNodes() > before.restyledNodes(), "スタイルを解き直した");
            assertTrue(after.laidOutBoxes() > before.laidOutBoxes(), "置き直した");
            assertEquals(v.resourceUsage().cpuBytes(), in.resources().cpuBytes());
        }
    }

    /** 箱の無い要素・外した要素・前の文書の要素は空、他のビューのハンドルと Bulix の外のビューは断る。 */
    @Test
    void absentStaleAndForeignElements() {
        try (View v = view(); View other = view()) {
            Inspector in = Inspector.of(v);
            assertTrue(in.element(handle(v, "gone")).isEmpty(), "display: none");
            ElementHandle removed = handle(v, "abs");
            byId(v, "abs").remove();
            assertTrue(in.element(removed).isEmpty(), "外した要素");
            ElementHandle old = handle(v, "a");
            v.load("<div id='a'>new</div>");
            v.frame(16, true);
            assertTrue(in.element(old).isEmpty(), "前の文書の要素");
            assertTrue(in.element(handle(v, "a")).isPresent());
            assertThrows(IllegalArgumentException.class, () -> in.element(handle(other, "a")), "他のビューのハンドル");
            assertTrue(v instanceof InspectableView, "Bulix のビューは診断の口を持つ（Inspector.of の橋）");
            View fake = (View) Proxy.newProxyInstance(View.class.getClassLoader(), new Class<?>[]{View.class}, (p, m, args) -> null);
            assertThrows(IllegalArgumentException.class, () -> Inspector.of(fake));
        }
    }

    /** 要素と量の診断は論理の側から（ワーカー方式は post の中）。段の時間と資源はどのスレッドからでも。 */
    @Test
    void elementReportsAreReadOnTheLogicSide() throws Exception {
        try (View v = BulixEngine.html(PAGE).size(400, 600).manualTime().workerThread().build()) {
            v.frame(0, true);
            Inspector in = Inspector.of(v);
            ElementHandle[] a = new ElementHandle[1];
            v.post(w -> a[0] = v.elements().handle(w.getDocument().getElementById("a"))).join();
            assertThrows(IllegalStateException.class, () -> in.element(a[0]), "論理の側の外");
            assertThrows(IllegalStateException.class, in::work);
            String[] selector = new String[1];
            ElementHandle[] cb = new ElementHandle[1];
            v.post(w -> {
                ElementReport r = in.element(a[0]).orElseThrow();
                selector[0] = r.selector();
                cb[0] = r.containingBlock();
            }).join();
            assertEquals("div#a.c", selector[0]);
            assertTrue(cb[0] != null, "流れの中の箱は body の中");
            in.profile(true);
            assertTrue(in.stages() != null && in.resources() != null);
        }
    }
}
