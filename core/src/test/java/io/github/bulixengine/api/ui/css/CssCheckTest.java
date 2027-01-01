package io.github.bulixengine.api.ui.css;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.ui.css.CssCheck.Finding;
import io.github.bulixengine.api.ui.css.CssCheck.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.bulixengine.api.ui.UI.*;
import static io.github.bulixengine.api.ui.css.Css.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 開発時の診断（{@link CssCheck}。計画書 §2.5 の BX-364B）: 同名の別定義・同じ詳細度の競合・未定義と未使用のカスタムプロパティ・
 * {@code !important}・生の値・パーサーが捨てた宣言を知らせ、作者の CSS の有効な宣言は棄却しない。
 */
class CssCheckTest {

    static final CustomProperty<Color> SURFACE = CustomProperty.of("surface");
    static final CustomProperty<Color> MISSING = CustomProperty.of("missing");
    static final CustomProperty<Color> UNUSED = CustomProperty.of("unused");

    @Test
    void findsEachKindAndKeepsTheAuthorsValidDeclarations() {
        CssClass theme = CssClass.of("theme", SURFACE.is(hex(0x102030)), UNUSED.is(hex(0x405060)));
        CssClass card = CssClass.of("card", padding(px(4)), background(SURFACE), color(MISSING));
        CssClass badge = CssClass.of("badge", padding(px(8)));
        CssClass rawy = CssClass.of("rawy", display(Keyword.Display.GRID), gridTemplateColumns(raw("1fr 2fr")),
                "colr: red; width: 10zz; height: 5px");
        String html = "<style>.card { outline-style: solid } .warn { color: red !important }</style><div id=host></div>";
        try (View view = BulixEngine.html(html).size(200, 200).build()) {
            Document doc = view.window().getDocument();
            render(div(theme, div(id("card"), card, badge, className("warn")), div(rawy)), doc.getElementById("host"));
            view.frame(0, true);

            List<Finding> found = CssCheck.run(doc, theme, card, badge, rawy);
            assertEquals(List.of(".card"), subjects(found, Kind.SAME_NAME), found.toString());
            assertEquals(List.of(".card / .badge"), subjects(found, Kind.SAME_SPECIFICITY), found.toString());
            assertTrue(message(found, Kind.SAME_SPECIFICITY).contains("padding"), found.toString());
            assertEquals(List.of("--missing"), subjects(found, Kind.UNDEFINED_CUSTOM_PROPERTY), found.toString());
            assertEquals(List.of("--unused"), subjects(found, Kind.UNUSED_CUSTOM_PROPERTY), found.toString());
            assertEquals(List.of(".warn color"), subjects(found, Kind.IMPORTANT), found.toString());
            assertEquals(List.of(".rawy grid-template-columns"), subjects(found, Kind.RAW_VALUE), found.toString());
            assertEquals(List.of(".rawy colr", ".rawy width"), subjects(found, Kind.DROPPED), found.toString());

            var computed = view.window().getComputedStyle(doc.getElementById("card"));
            assertEquals("solid", computed.getPropertyValue("outline-style"), "作者の CSS の有効な宣言は棄却しない");
            assertEquals("rgb(255, 0, 0)", computed.getPropertyValue("color"), "!important も知らせるだけ");
        }
    }

    /** 土台と派生（採用の順が決まっている）・代わりの値つきの {@code var()}・宣言して読むカスタムプロパティは知らせない。 */
    @Test
    void aConsistentSetHasNoFindings() {
        CustomProperty<Color> accent = CustomProperty.of("accent");
        CssClass theme = CssClass.of("theme", SURFACE.is(hex(0x102030)));
        CssClass btn = CssClass.of("btn", padding(px(4)), background(SURFACE));
        CssClass primary = CssClass.of("btn-primary", btn, background(accent), nested("&.active", "opacity: 0.5"));
        CssClass other = CssClass.of("other", padding(px(9)));
        try (View view = BulixEngine.empty().size(200, 200).build()) {
            Document doc = view.window().getDocument();
            render(div(theme, inline(accent.is(hex(0xff0000))), div(primary, className("active")), div(other),
                    div(style("color: var(--nowhere, red)"))), doc.getBody());
            view.frame(0, true);
            assertEquals(List.of(), CssCheck.run(doc, theme, primary, other));
        }
    }

    @Test
    void specificityOfSimpleSelectors() {
        assertArrayEquals(new int[] {0, 1, 0}, CssCheck.specificity(".a"));
        assertArrayEquals(new int[] {0, 2, 0}, CssCheck.specificity(".a.active"));
        assertArrayEquals(new int[] {0, 2, 0}, CssCheck.specificity(".a:hover"));
        assertArrayEquals(new int[] {0, 2, 0}, CssCheck.specificity(".a[aria-pressed=\"true\"]"));
        assertArrayEquals(new int[] {1, 1, 1}, CssCheck.specificity("#x .a > li"));
        assertArrayEquals(new int[] {0, 1, 1}, CssCheck.specificity(".a::before"));
        assertNull(CssCheck.specificity(".a:not(.b)"), "括弧のあるものは数えない");
    }

    private static List<String> subjects(List<Finding> found, Kind kind) {
        return found.stream().filter(f -> f.kind() == kind).map(Finding::subject).toList();
    }

    private static String message(List<Finding> found, Kind kind) {
        return found.stream().filter(f -> f.kind() == kind).map(Finding::message).findFirst().orElse("");
    }
}
