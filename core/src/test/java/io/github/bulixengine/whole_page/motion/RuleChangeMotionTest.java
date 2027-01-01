package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 規則の変更と走っている補間（BX-370）: シートを読み直すと {@code @keyframes} の実体が替わり、名前も中身も同じアニメーションが初めへ戻っていた
 * （x が 161.6 → 0）。同じ名前の間は、中身が替わっても開始時刻を保つ（CSS Animations 1 §3。Chrome・Firefox と同じ）。
 */
class RuleChangeMotionTest {
    private static final String CSS = "body{margin:0} #m,#w,#b,#t{height:10px;width:20px}"
            + " @keyframes slide{from{transform:translateX(0)}to{transform:translateX(100px)}}"
            + " @keyframes grow{from{width:0}to{width:100px}}"
            + " #m{animation:slide 1000ms linear} #w{animation:grow 1000ms linear}"
            + " #b{width:fit-content} #b::before{content:'';display:block;height:2px;animation:grow 1000ms linear}"
            + " #t{transition:margin-left 1000ms linear,opacity 1000ms linear} #t.on{margin-left:100px;opacity:0}";

    /** 1 つの文書と、決めた時刻のフレーム。 */
    private static final class Page implements AutoCloseable {
        final StandaloneHost view;
        final MutationScenario.NoDraw none = new MutationScenario.NoDraw();
        final HtmlDocument doc;
        static final long T0 = 10_000;

        Page(String extra) {
            view = new StandaloneHost("<!DOCTYPE html><html><head><style>" + CSS + "</style><style id=s>" + extra + "</style></head><body>"
                    + "<div id=m></div><div id=w></div><div id=b></div><div id=t></div><p id=p class=x>x</p></body></html>", 400, 300, FontResolver.FALLBACK);
            view.clock(new Clock.Manual());
            doc = (HtmlDocument) view.root();
            at(0);
        }

        /** 始まりから {@code ms} 後のフレーム。 */
        void at(long ms) { view.frame(T0 + ms, none, true); }

        double x(String id) { return doc.getElementById(id).getBoundingClientRect().getX(); }

        double width(String id) { return doc.getElementById(id).getBoundingClientRect().getWidth(); }

        double opacity(String id) {
            return Double.parseDouble(doc.window().getComputedStyle(doc.getElementById(id)).getPropertyValue("opacity"));
        }

        @Override public void close() {
            view.close();
            none.close();
        }
    }

    @Test
    void addingAndRemovingARuleKeepsRunningAnimationsAndTransitions() {
        try (Page p = new Page("")) {
            p.doc.getElementById("t").setAttribute("class", "on");
            p.at(0);
            p.at(400);
            CSSStyleSheet sheet = p.doc.window().newCSSStyleSheet();
            sheet.replaceSync(".x { color: red }");
            p.doc.setAdoptedStyleSheets(List.of(sheet));
            p.at(500);
            check(p, 50, "規則を足した");
            sheet.deleteRule(0);
            p.at(600);
            check(p, 60, "規則を消した");
            p.doc.getElementById("s").setTextContent(".y { color: blue }");
            p.at(700);
            check(p, 70, "<style> の中身を替えた");
        }
    }

    private static void check(Page p, double expected, String what) {
        assertEquals(expected, p.x("m"), 0.01, what + ": 変形のアニメーション");
        assertEquals(expected, p.width("w"), 0.01, what + ": 幅のアニメーション");
        assertEquals(expected, p.width("b"), 0.01, what + ": 疑似要素のアニメーション");
        assertEquals(expected, p.x("t"), 0.01, what + ": 余白の遷移");
        assertEquals(1 - expected / 100, p.opacity("t"), 0.001, what + ": 不透明度の遷移");
    }

    /** {@code @keyframes} の中身が替わったら、走っているアニメーションは新しい段を、同じ開始時刻で読む。 */
    @Test
    void changedKeyframesReplaceTheStepsAndKeepTheStartTime() {
        try (Page p = new Page("@keyframes slide{from{transform:translateX(0)}to{transform:translateX(200px)}}")) {
            p.at(250);
            assertEquals(50, p.x("m"), 0.01);
            p.doc.getElementById("s").setTextContent("@keyframes slide{from{transform:translateX(100px)}to{transform:translateX(300px)}}"
                    + " @keyframes grow{from{width:100px}to{width:300px}}");
            p.at(500);
            assertEquals(200, p.x("m"), 0.01, "描画の側の段が替わり、時刻は続く");
            assertEquals(200, p.width("w"), 0.01, "論理の側の段が替わり、時刻は続く");
            assertEquals(200, p.width("b"), 0.01, "疑似要素も同じ");
            p.doc.getElementById("s").setTextContent("");
            p.at(600);
            assertEquals(60, p.x("m"), 0.01, "消すと前の @keyframes に戻り、時刻は続く");
            assertEquals(60, p.width("w"), 0.01);
        }
    }

    /** 名前の無かった {@code @keyframes} を足すと、その名前を挙げていた要素がその時に始まり、消すと止まる。 */
    @Test
    void keyframesAddedLaterStartTheElementsThatNameThem() {
        try (Page p = new Page("#p{width:10px;animation:late 1000ms linear}")) {
            p.at(300);
            assertEquals(10, p.width("p"), 0.01);
            CSSStyleSheet sheet = p.doc.window().newCSSStyleSheet();
            sheet.replaceSync("@keyframes late{from{width:100px;opacity:0}to{width:200px;opacity:1}}");
            p.doc.setAdoptedStyleSheets(List.of(sheet));
            p.at(400);
            assertEquals(100, p.width("p"), 0.01, "足したフレームで始まる");
            p.at(900);
            assertEquals(150, p.width("p"), 0.01);
            assertEquals(0.5, p.opacity("p"), 0.001);
            assertTrue(p.view.needsFrame(), "動いている間は次のフレームが要る");
            p.doc.setAdoptedStyleSheets(List.of());
            p.at(1000);
            assertEquals(10, p.width("p"), 0.01, "消すと止まる");
            assertEquals(1, p.opacity("p"), 0.001);
        }
    }

    /** 描画の側だけの段が論理の側の段に替わっても、同じアニメーションの続きとして同じ開始時刻で読む。 */
    @Test
    void stepsThatMoveToAnotherSideKeepTheStartTime() {
        try (Page p = new Page("@keyframes slide{from{opacity:0}to{opacity:1}}")) {
            p.at(400);
            assertEquals(0.4, p.opacity("m"), 0.001);
            p.doc.getElementById("s").setTextContent("@keyframes slide{from{width:0}to{width:100px}}");
            p.at(500);
            assertEquals(50, p.width("m"), 0.01);
            assertEquals(1, p.opacity("m"), 0.001);
            p.doc.getElementById("s").setTextContent("@keyframes slide{from{opacity:0}to{opacity:1}}");
            p.at(600);
            assertEquals(20, p.width("m"), 0.01);
            assertEquals(0.6, p.opacity("m"), 0.001);
        }
    }
}
