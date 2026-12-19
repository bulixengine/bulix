package io.github.bulixengine.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 変更した直後の CSSOM の問い（PUBLIC_API_DESIGN の M6f-3B「CSSOM」。決定 DP: 論理の側の位置の問いは反映していない変更を解き、通知や
 * フレームの確定を二重に行わない）。公開 API だけを使う。期待値は CSSOM §6（getComputedStyle）・CSSOM View §6〜7（矩形と offset*）。
 */
class CssomContractTest {

    private static final String PAGE = "<html><head><style>.wide { width: 300px }</style></head><body style='margin:0'>"
            + "<div id='outer' style='width:400px'><div id='box' style='width:100px;height:20px'></div>"
            + "<div id='pct' style='width:50%;height:10px'></div></div></body></html>";

    private static View view() {
        return BulixEngine.html(PAGE).size(600, 200).manualTime().build();
    }

    /** 枠と余白の無いブロックの幅を 100 → 200 px にすると、直後の問いも次のフレームの後の問いも 200。 */
    @Test
    void anInlineStyleChangeIsVisibleImmediatelyAndAfterTheNextFrame() {
        try (View view = view()) {
            Window w = view.window();
            HTMLElement box = assertInstanceOf(HTMLElement.class, w.getDocument().getElementById("box"));
            view.frame(0, true);
            assertEquals(100, box.getOffsetWidth());
            box.getStyle().setProperty("width", "200px");
            assertEquals(200, box.getOffsetWidth(), "直後（フレームの前）");
            assertEquals(200, box.getBoundingClientRect().getWidth(), 0.01);
            assertEquals(200, box.getClientWidth());
            assertEquals("200px", w.getComputedStyle(box).getPropertyValue("width"));
            view.frame(16, false);
            assertEquals(200, box.getOffsetWidth(), "次のフレームの後");
            assertEquals("200px", w.getComputedStyle(box).getPropertyValue("width"));
        }
    }

    /** クラスの付け替え・構築したシートの規則・親の幅の変更も、同じタスクの中の次の問いに出る。 */
    @Test
    void selectorSheetAndAncestorChangesAreVisibleImmediately() {
        try (View view = view()) {
            Window w = view.window();
            Document doc = w.getDocument();
            HTMLElement box = (HTMLElement) doc.getElementById("box");
            HTMLElement pct = (HTMLElement) doc.getElementById("pct");
            HTMLElement outer = (HTMLElement) doc.getElementById("outer");
            view.frame(0, true);
            box.getStyle().removeProperty("width");
            box.getClassList().add("wide");
            assertEquals(300, box.getOffsetWidth(), "クラスで当たる規則");

            CSSStyleSheet sheet = w.newCSSStyleSheet();
            sheet.insertRule("#box.wide { width: 120px }", 0);
            doc.setAdoptedStyleSheets(List.of(sheet));
            assertEquals(120, box.getOffsetWidth(), "採用した構築したシート（詳細度が高い）");
            sheet.deleteRule(0);
            assertEquals(300, box.getOffsetWidth(), "採用中のシートの規則を消した");

            outer.getStyle().setProperty("width", "240px");
            assertEquals(120, pct.getOffsetWidth(), "親の幅を変えた直後の 50%");
            view.frame(16, false);
            assertEquals(120, pct.getOffsetWidth());
            assertEquals(300, box.getOffsetWidth());
        }
    }

    /** 問いの前に組んだ配置は、次のフレームで大きさの観測者へ 1 回だけ知らせる（問いが通知を前倒しせず、フレームが二重に知らせない）。 */
    @Test
    void queryingBeforeTheFrameDoesNotNotifyTwice() {
        try (View view = view()) {
            Window w = view.window();
            HTMLElement box = (HTMLElement) w.getDocument().getElementById("box");
            List<Double> widths = new ArrayList<>();
            w.newResizeObserver((entries, obs) -> {
                for (ResizeObserverEntry e : entries) widths.add(e.getContentRect().getWidth());
            }).observe(box);
            view.frame(0, true);
            assertEquals(List.of(100.0), widths, "観測を始めた最初の知らせ");

            box.getStyle().setProperty("width", "200px");
            assertEquals(200, box.getOffsetWidth()); // 問いが配置を組む
            assertEquals(List.of(100.0), widths, "問いは観測者へ知らせない");
            view.frame(16, false);
            assertEquals(List.of(100.0, 200.0), widths, "次のフレームで 1 回");
            view.frame(32, false);
            assertEquals(List.of(100.0, 200.0), widths, "変わらなければ知らせない");
        }
    }

    /** 変形は境界の矩形を変え、レイアウトの幅（offset*）と後ろの兄弟の位置を変えない。直後も次のフレームの後も同じ。 */
    @Test
    void transformsChangeTheRectButNotTheLayout() {
        try (View view = view()) {
            Window w = view.window();
            HTMLElement box = (HTMLElement) w.getDocument().getElementById("box");
            HTMLElement pct = (HTMLElement) w.getDocument().getElementById("pct");
            view.frame(0, true);
            box.getStyle().setProperty("transform-origin", "0 0");
            box.getStyle().setProperty("transform", "scale(3, 2)");
            assertEquals(new DOMRect(0, 0, 300, 40), box.getBoundingClientRect());
            assertEquals(100, box.getOffsetWidth());
            assertEquals(20, box.getOffsetHeight());
            assertEquals(20, pct.getOffsetTop(), "後ろの兄弟はレイアウトの高さの後");
            view.frame(16, false);
            assertEquals(new DOMRect(0, 0, 300, 40), box.getBoundingClientRect());
            assertEquals(100, box.getOffsetWidth());
        }
    }
}
