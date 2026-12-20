package io.github.bulixengine.api.ui.style;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.CSSRuleList;
import io.github.bulixengine.web.CSSStyleSheet;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.api.ui.style.Keyword.BorderStyle;
import io.github.bulixengine.api.ui.style.Keyword.Display;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.bulixengine.ui.Signals.computed;
import static io.github.bulixengine.ui.Signals.signal;
import static io.github.bulixengine.ui.UI.*;
import static io.github.bulixengine.api.ui.style.Css.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Java だけで書いた型付きスタイル（{@link StyleClass}・{@link Theme}・{@link Token}・{@link Modifier}）が、
 * 文書へ採用された規則としてカスケードに乗り、描画まで届くこと。
 */
class TypedStyleTest {

    static final Token<Color> SURFACE = Token.of("surface");
    static final Token<Color> ACCENT = Token.of("accent");
    static final Modifier ACTIVE = Modifier.of("active");

    static final Theme DARK = Theme.of("dark", SURFACE.is(hex(0x102030)));
    static final Theme LIGHT = Theme.of("light", SURFACE.is(hex(0xf0e0d0)));

    static final StyleClass BOX = StyleClass.of("box", display(Display.BLOCK), width(px(100)), height(px(40)));
    static final StyleClass PANEL = StyleClass.of("panel", BOX, background(SURFACE));
    static final StyleClass CHIP = StyleClass.of("chip", BOX, background(hex(0x445566)),
            when(ACTIVE, background(ACCENT)));

    @Test
    void classesThemesTokensAndModifiersReachThePixels() {
        try (View surface = BulixEngine.empty().size(320, 200).clearColor(0xFFFFFFFF).build()) {
            Element body = surface.window().getDocument().getBody();
            var dark = signal(true);
            var accent = signal(hex(0x38bdf8));
            var active = signal(false);

            render(div(Theme.select(computed(dark, d -> d ? DARK : LIGHT)), ACCENT.bind(accent), inline(margin(ZERO)),
                    div(id("panel"), PANEL),
                    div(id("chip"), CHIP, CHIP.is(ACTIVE, active))), body);
            surface.frame(0, true);

            Element panel = surface.window().getDocument().getElementById("panel");
            Element chip = surface.window().getDocument().getElementById("chip");
            assertEquals("box panel", panel.getClassName(), "土台のクラスも付く");
            assertEquals(100, panel.getBoundingClientRect().getWidth(), 0.5, "土台の宣言（width）が効く");
            assertRgb(0x102030, sample(surface, panel), "テーマのトークン（ダーク）");
            assertRgb(0x445566, sample(surface, chip), "状態なしのチップ");

            dark.set(false);
            surface.frame(16, false);
            assertRgb(0xf0e0d0, sample(surface, panel), "テーマを切り替えるとトークンの値が変わる");

            active.set(true);
            surface.frame(32, false);
            assertTrue(chip.getClassList().contains("chip--active"));
            assertRgb(0x38bdf8, sample(surface, chip), "状態の宣言が効き、値は束ねたトークンから");

            accent.set(hex(0xf59e0b));
            surface.frame(48, false);
            assertRgb(0xf59e0b, sample(surface, chip), "束ねたトークンの値を変えると追従する");
        }
    }

    @Test
    void sameNameWithDifferentRulesIsRejected() {
        try (View surface = BulixEngine.empty().size(100, 100).build()) {
            Element body = surface.window().getDocument().getBody();
            StyleClass a = StyleClass.of("dup", width(px(1)));
            StyleClass b = StyleClass.of("dup", width(px(2)));
            render(fragment(div(a), div(a)), body);
            assertThrows(IllegalStateException.class, () -> render(div(b), body));
        }
    }

    @Test
    void dynamicDeclarationsAreInlineOnly() {
        var w = signal(px(10));
        assertThrows(IllegalArgumentException.class, () -> StyleClass.of("bad", width(w)));
        assertThrows(IllegalArgumentException.class, () -> Theme.of("bad", width(px(1))));
    }

    /** 型付きの宣言は構築されたシート 1 枚の規則になり、文書の {@code adoptedStyleSheets} の末尾へ 1 度だけ載る（M6f-3A）。 */
    @Test
    void rulesAreAdoptedAsOneConstructedSheet() {
        StyleClass card = StyleClass.of("card", padding(px(9), px(16)), border(px(1), BorderStyle.SOLID, SURFACE),
                hover(opacity(0.9)));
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

    /**
     * 時間（{@link Time}）と生の値（{@link Raw}）の宣言が、同じ CSS を文字列で書いたときと同じ算出値と配置に届く（M6f-1 の台帳の
     * 利用例。M6f-6B で型の生成を作り直しても、型付き・文字列で同じ算出値を得ることを見る）。
     */
    @Test
    void timeAndRawValuesMatchTheSameCssWrittenAsText() {
        Time quick = ms(150);
        Raw tracks = raw("40px 60px");
        assertEquals("150ms", quick.css());
        assertEquals("40px 60px", tracks.css());
        try (View surface = BulixEngine.empty().size(240, 120).build()) {
            Element body = surface.window().getDocument().getBody();
            render(fragment(
                    div(id("typed"), inline(display(Display.GRID), gridTemplateColumns(tracks), transitionDuration(quick)), div(), div()),
                    div(id("text"), style("display:grid;grid-template-columns:40px 60px;transition-duration:150ms"), div(), div())), body);
            surface.frame(0, true);
            Element typed = surface.window().getDocument().getElementById("typed");
            Element text = surface.window().getDocument().getElementById("text");
            var typedStyle = surface.window().getComputedStyle(typed);
            var textStyle = surface.window().getComputedStyle(text);
            for (String p : List.of("transition-duration", "grid-template-columns")) {
                assertEquals(textStyle.getPropertyValue(p), typedStyle.getPropertyValue(p), p);
            }
            assertEquals(60, typed.getChildren().item(1).getBoundingClientRect().getWidth(), 0.5, "生の値のトラックが配置に届く");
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
