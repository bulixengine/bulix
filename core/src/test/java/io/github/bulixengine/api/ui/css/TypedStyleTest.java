package io.github.bulixengine.api.ui.css;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.cssom.CSSRuleList;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.ui.css.Keyword.AlignItems;
import io.github.bulixengine.api.ui.css.Keyword.BorderStyle;
import io.github.bulixengine.api.ui.css.Keyword.Display;
import io.github.bulixengine.api.ui.css.Keyword.FontWeight;
import io.github.bulixengine.api.ui.css.Keyword.JustifyContent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.bulixengine.api.signal.Signals.computed;
import static io.github.bulixengine.api.signal.Signals.signal;
import static io.github.bulixengine.api.ui.UI.*;
import static io.github.bulixengine.api.ui.css.Css.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Java だけで書いた CSS（{@link CssClass}・{@link CustomProperty}・{@link NestedRule}）が、文書へ採用された規則としてカスケードに乗り、
 * 描画まで届くこと。型付き・文字列・文書のシートで同じ算出値になること（計画書 §2.5 の BX-364B の完了条件）。
 */
class TypedStyleTest {

    static final CustomProperty<Color> SURFACE = CustomProperty.of("surface");
    static final CustomProperty<Color> ACCENT = CustomProperty.of("accent");

    /** テーマはカスタムプロパティを宣言するクラス。 */
    static final CssClass DARK = CssClass.of("theme-dark", SURFACE.is(hex(0x102030)));
    static final CssClass LIGHT = CssClass.of("theme-light", SURFACE.is(hex(0xf0e0d0)));

    static final CssClass BOX = CssClass.of("box", display(Display.BLOCK), width(px(100)), height(px(40)));
    static final CssClass PANEL = CssClass.of("panel", BOX, background(SURFACE));
    /** 状態は普通のクラス（{@code active}）と複合セレクタ。 */
    static final CssClass CHIP = CssClass.of("chip", BOX, background(hex(0x445566)), nested("&.active", background(ACCENT)));

    @Test
    void classesThemesCustomPropertiesAndStatesReachThePixels() {
        try (View surface = BulixEngine.empty().size(320, 200).clearColor(0xFFFFFFFF).build()) {
            Document doc = surface.window().getDocument();
            Element body = doc.getBody();
            var dark = signal(true);
            var accent = signal(hex(0x38bdf8));
            var active = signal(false);
            DARK.adopt(doc);
            LIGHT.adopt(doc);

            render(div(className(computed(dark, d -> d ? DARK.className() : LIGHT.className())),
                    inline(margin(ZERO), ACCENT.is(accent)),
                    div(id("panel"), PANEL),
                    div(id("chip"), CHIP, toggleClass("active", active))), body);
            surface.frame(0, true);

            Element panel = doc.getElementById("panel");
            Element chip = doc.getElementById("chip");
            assertEquals("box panel", panel.getClassName(), "土台のクラスも付く");
            assertEquals(100, panel.getBoundingClientRect().getWidth(), 0.5, "土台の宣言（width）が効く");
            assertRgb(0x102030, sample(surface, panel), "テーマのクラスが配るカスタムプロパティ（ダーク）");
            assertRgb(0x445566, sample(surface, chip), "状態なしのチップ");

            dark.set(false);
            surface.frame(16, false);
            assertRgb(0xf0e0d0, sample(surface, panel), "テーマのクラスを替えるとカスタムプロパティの値が変わる");

            active.set(true);
            surface.frame(32, false);
            assertEquals("box chip active", chip.getClassName());
            assertRgb(0x38bdf8, sample(surface, chip), "複合セレクタの宣言が効き、値はインラインのカスタムプロパティから");

            accent.set(hex(0xf59e0b));
            surface.frame(48, false);
            assertRgb(0xf59e0b, sample(surface, chip), "インラインに結んだカスタムプロパティを変えると追従する");
        }
    }

    @Test
    void sameNameWithDifferentRulesIsRejected() {
        try (View surface = BulixEngine.empty().size(100, 100).build()) {
            Element body = surface.window().getDocument().getBody();
            CssClass a = CssClass.of("dup", width(px(1)));
            CssClass b = CssClass.of("dup", width(px(2)));
            render(fragment(div(a), div(a)), body);
            assertThrows(IllegalStateException.class, () -> render(div(b), body));
        }
    }

    @Test
    void misuseFailsWhereItIsWritten() {
        var w = signal(px(10));
        assertThrows(IllegalArgumentException.class, () -> CssClass.of("bad", width(w)), "Signal の宣言はインラインだけ");
        assertThrows(IllegalArgumentException.class, () -> CssClass.of("bad", "color: red } .x { color: blue"), "文字列で規則を閉じない");
        assertThrows(IllegalArgumentException.class, () -> CssClass.of("bad", "no colon"), "prop: value の形");
        assertThrows(IllegalArgumentException.class, () -> nested(".x:hover", opacity(0.5)), "入れ子には & が要る");
        assertThrows(IllegalArgumentException.class, () -> CssClass.of("1bad"), "クラス名");
        assertThrows(IllegalArgumentException.class, () -> CustomProperty.of("--x"), "名前は -- を除く");
    }

    /** 長さの許容値は宣言の表の文法から決まる（割合を受けない・負を受けないプロパティ）。 */
    @Test
    void lengthRangesComeFromTheDeclaredGrammar() {
        assertThrows(IllegalArgumentException.class, () -> borderTopWidth(pct(10)), "<line-width> は割合を受けない");
        assertThrows(IllegalArgumentException.class, () -> borderTopWidth(px(-1)), "<line-width> は負を受けない");
        assertThrows(IllegalArgumentException.class, () -> width(px(-5)), "width は負を受けない");
        assertThrows(IllegalArgumentException.class, () -> columnWidth(pct(50)), "column-width は割合を受けない");
        assertEquals("width: 50%", width(pct(50)).toString());
        assertEquals("outline-offset: -2px", outlineOffset(px(-2)).toString(), "outline-offset は負を受ける");
        assertEquals("letter-spacing: 10%", letterSpacing(pct(10)).toString(), "letter-spacing は割合を受ける");
        assertEquals("width: var(--surface)", width(CustomProperty.<Length>of("surface")).toString(), "var() は確かめない");
    }

    /** 型付きの宣言は構築されたシート 1 枚の規則になり、文書の {@code adoptedStyleSheets} の末尾へ 1 度だけ載る。 */
    @Test
    void rulesAreAdoptedAsOneConstructedSheet() {
        CssClass card = CssClass.of("card", padding(px(9), px(16)), border(px(1), BorderStyle.SOLID, SURFACE),
                nested("&:hover", opacity(0.9)));
        try (View surface = BulixEngine.empty().size(100, 100).build()) {
            Document doc = surface.window().getDocument();
            Element body = doc.getBody();
            render(fragment(div(card), div(card)), body);
            List<CSSStyleSheet> sheets = doc.getAdoptedStyleSheets();
            assertEquals(1, sheets.size(), "同じクラスを何度使ってもシートは 1 枚");
            CSSRuleList rules = sheets.get(0).getCssRules();
            assertEquals(2, rules.getLength());
            assertEquals(".card { padding: 9px 16px; border: 1px solid var(--surface); }", rules.item(0).getCssText());
            assertEquals(".card:hover { opacity: 0.9; }", rules.item(1).getCssText());
            render(div(card), body);
            assertEquals(1, doc.getAdoptedStyleSheets().size(), "描き直しても足さない");
        }
    }

    /** 同じ見た目を、型付きの宣言・宣言の文字列・文書のシート（読み込んだ HTML の {@code <style>}）の 3 通りで書くと、算出値と配置が同じになる。 */
    @Test
    void typedStringAndDocumentSheetsGiveTheSameComputedValues() {
        CssClass typed = CssClass.of("typed", display(Display.FLEX), alignItems(AlignItems.CENTER),
                justifyContent(JustifyContent.SPACE_BETWEEN), width(px(180)), padding(px(4), px(6)), gap(px(8)),
                border(px(2), BorderStyle.SOLID, hex(0x334455)), background(hex(0x112233)), fontWeight(FontWeight.BOLD),
                transitionDuration(ms(150)), gridTemplateColumns(raw("40px 60px")), nested("&.on", opacity(0.5)));
        String text = "display: flex; align-items: center; justify-content: space-between; width: 180px; padding: 4px 6px; "
                + "gap: 8px; border: 2px solid #334455; background: #112233; font-weight: bold; transition-duration: 150ms; "
                + "grid-template-columns: 40px 60px";
        CssClass string = CssClass.of("string", text, nested("&.on", "opacity: 0.5"));
        String html = "<style>.sheet { " + text + " } .sheet.on { opacity: 0.5 }</style><div id=host></div>";
        try (View surface = BulixEngine.html(html).size(320, 200).build()) {
            Document doc = surface.window().getDocument();
            render(fragment(
                    div(id("typed"), typed, className("on"), span("a"), span("b")),
                    div(id("string"), string, className("on"), span("a"), span("b")),
                    div(id("sheet"), className("sheet on"), span("a"), span("b"))), doc.getElementById("host"));
            surface.frame(0, true);
            var expected = surface.window().getComputedStyle(doc.getElementById("sheet"));
            for (String id : List.of("typed", "string")) {
                Element el = doc.getElementById(id);
                var actual = surface.window().getComputedStyle(el);
                for (String p : List.of("display", "align-items", "justify-content", "width", "padding-top", "padding-left",
                        "column-gap", "border-top-width", "border-top-color", "background-color", "font-weight",
                        "transition-duration", "grid-template-columns", "opacity")) {
                    assertEquals(expected.getPropertyValue(p), actual.getPropertyValue(p), id + " の " + p);
                }
                assertEquals(doc.getElementById("sheet").getBoundingClientRect().getHeight(), el.getBoundingClientRect().getHeight(), 0.01);
            }
            assertEquals("0.5", expected.getPropertyValue("opacity"), "複合セレクタの規則も効いている");
        }
    }

    private static int sample(View surface, Element el) {
        DOMRect r = el.getBoundingClientRect();
        assertFalse((r.getWidth() <= 0 || r.getHeight() <= 0), "要素がレイアウトされていること");
        int x = (int) Math.round(r.getX() + r.getWidth() / 2);
        int y = (int) Math.round(r.getY() + r.getHeight() / 2);
        return surface.pixels()[y * surface.pixelWidth() + x];
    }

    private static void assertRgb(int expected, int argb, String message) {
        assertEquals(String.format("%06x", expected), String.format("%06x", argb & 0xffffff), message);
    }
}
