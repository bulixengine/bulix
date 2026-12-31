package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 論理プロパティ（CSS Logical 1）の第一級化（BX-318A・計画書 §1.3 決定 CS）を、文書を描いて外から見た値（{@code getComputedStyle}・
 * {@code @supports}）で確かめる。論理の宣言は宣言の順のまま重ね、要素の確定した {@code writing-mode}・{@code direction} で物理へ写す。
 */
class LogicalPropertiesTest {

    private static String computed(View s, String id, String property) {
        return s.window().getComputedStyle(s.window().getDocument().getElementById(id)).getPropertyValue(property);
    }

    private static View open(String page) {
        View s = BulixEngine.html(page).size(400, 300).systemFonts(false).build();
        s.frame(0, true);
        return s;
    }

    /**
     * 再現: 以前はカスケードの途中で、その時点までの {@code writing-mode} で写した。同じ規則の後ろ・後の規則で書いた向きは効かず、横書きの
     * 辺（left）へ写っていた。
     */
    @Test
    void mapsWithTheFinalWritingModeNotTheOneSeenSoFar() {
        String page = """
                <style>
                  #a { margin-inline-start: 7px; writing-mode: vertical-rl }
                  #b { padding-block-start: 5px }
                  div#b { writing-mode: vertical-lr }
                </style>
                <div id=a></div><div id=b></div>
                """;
        try (View s = open(page)) {
            assertEquals("7px", computed(s, "a", "margin-top"), "縦書き（vertical-rl）のインラインの始めは上");
            assertEquals("0px", computed(s, "a", "margin-left"));
            assertEquals("5px", computed(s, "b", "padding-left"), "vertical-lr のブロックの始めは左");
            assertEquals("0px", computed(s, "b", "padding-top"));
        }
    }

    @Test
    void laterDeclarationWinsBetweenLogicalAndPhysical() {
        String page = """
                <style>
                  #a { margin-left: 1px; margin-inline-start: 2px }
                  #b { margin-inline-start: 2px; margin-left: 1px }
                  #c { margin-inline: 3px 4px } #c { margin-right: 9px }
                  #d { margin: 6px } #d { margin-block: 8px }
                </style>
                <div id=a></div><div id=b></div><div id=c></div><div id=d></div>
                """;
        try (View s = open(page)) {
            assertEquals("2px", computed(s, "a", "margin-left"), "後の論理が勝つ");
            assertEquals("1px", computed(s, "b", "margin-left"), "後の物理が勝つ");
            assertEquals("3px", computed(s, "c", "margin-left"));
            assertEquals("9px", computed(s, "c", "margin-right"), "後の規則の物理が勝つ");
            assertEquals("8px", computed(s, "d", "margin-top"));
            assertEquals("8px", computed(s, "d", "margin-bottom"));
            assertEquals("6px", computed(s, "d", "margin-left"), "インラインの軸は margin のまま");
        }
    }

    @Test
    void directionAndWritingModeComeFromTheParentWhenNotDeclared() {
        String page = """
                <div dir=rtl><div id=a style="padding-inline-start: 4px; inset-inline-end: 3px; position: relative"></div></div>
                <div style="writing-mode: vertical-rl; direction: rtl">
                  <div id=b style="border-start-end-radius: 6px; max-inline-size: 20px; min-block-size: 11px"></div>
                </div>
                <div style="writing-mode: sideways-lr"><div id=c style="position: relative; inset-inline-start: 5px"></div></div>
                """;
        try (View s = open(page)) {
            assertEquals("4px", computed(s, "a", "padding-right"), "rtl のインラインの始めは右");
            assertEquals("3px", computed(s, "a", "left"), "rtl のインラインの終わりは左");
            // vertical-rl・rtl: ブロックの始め = 右、インラインの終わり = 上
            assertEquals("6px", computed(s, "b", "border-top-right-radius"));
            assertEquals("20px", computed(s, "b", "max-height"), "縦書きのインラインの寸法は高さ");
            assertEquals("11px", computed(s, "b", "min-width"));
            assertEquals("5px", computed(s, "c", "bottom"), "sideways-lr は文字が下から上へ進む");
        }
    }

    @Test
    void computedStyleReadsLogicalNamesAndShorthands() {
        String page = """
                <div id=a style="writing-mode: vertical-lr; margin: 1px 2px 3px 4px; border-block-start: 3px solid rgb(1, 2, 3);
                     border-inline-style: dotted dashed; inset-block: 5px auto"></div>
                """;
        try (View s = open(page)) {
            assertEquals("1px", computed(s, "a", "margin-inline-start"), "vertical-lr のインラインの始めは上");
            assertEquals("4px 2px", computed(s, "a", "margin-block"), "ブロックの軸は左右（始め 左・終わり 右）");
            assertEquals("1px 3px", computed(s, "a", "margin-inline"));
            assertEquals("1px 2px 3px 4px", computed(s, "a", "margin"));
            assertEquals("3px solid rgb(1, 2, 3)", computed(s, "a", "border-block-start"));
            assertEquals("3px solid rgb(1, 2, 3)", computed(s, "a", "border-left"));
            assertEquals("dotted dashed", computed(s, "a", "border-inline-style"));
            assertEquals("5px auto", computed(s, "a", "inset-block"));
            assertEquals("", computed(s, "a", "border-block"), "両端が違えば空");
        }
    }

    @Test
    void logicalPropertiesAreRegisteredForSupportsAndParsing() {
        String page = """
                <style>
                  @supports (inline-size: 10px) and (border-block: 1px solid) { #a { width: 33px } }
                  @supports (inline-size: red) { #a { height: 44px } }
                  #b { margin-block-start: 5px; margin-block-start: red; margin-inline: 1px 2px 3px }
                </style>
                <div id=a></div><div id=b></div>
                """;
        try (View s = open(page)) {
            assertEquals("33px", computed(s, "a", "width"));
            assertFalse(computed(s, "a", "height").equals("44px"), "文法に合わない値の @supports は偽");
            assertEquals("5px", computed(s, "b", "margin-top"), "不正な値の宣言は捨てる（前の宣言が残る）");
            assertEquals("0px", computed(s, "b", "margin-left"), "3 値の margin-inline は不正");
        }
        assertTrue(PropertyRegistry.acceptsDeclaration("border-inline-start", "thin dotted red"));
        assertFalse(PropertyRegistry.acceptsDeclaration("margin-inline-end", "10px, auto"));
    }

    @Test
    void substitutionKeepsTheDeclarationOrder() {
        String page = """
                <style>
                  :root { --x: 7px; --m: 2px }
                  #a { margin-left: var(--x); margin-inline-start: 5px }
                  #b { margin-inline-start: var(--x); margin-left: 1px }
                  #c { margin: var(--m); margin-inline-start: 9px }
                  #d { margin-inline-start: 9px; margin: var(--m) }
                  #e { padding-inline: var(--x) 1px }
                </style>
                <div id=a></div><div id=b></div><div id=c></div><div id=d></div><div id=e></div>
                """;
        try (View s = open(page)) {
            assertEquals("5px", computed(s, "a", "margin-left"), "置き換えた物理の宣言は書いた順のまま（後の論理が勝つ）");
            assertEquals("1px", computed(s, "b", "margin-left"));
            assertEquals("9px", computed(s, "c", "margin-left"), "保留したショートハンドの展開も書いた順のまま");
            assertEquals("2px", computed(s, "c", "margin-right"));
            assertEquals("2px", computed(s, "d", "margin-left"));
            assertEquals("7px", computed(s, "e", "padding-left"));
            assertEquals("1px", computed(s, "e", "padding-right"));
        }
    }

    @Test
    void allResetsLogicalDeclarationsAndContainIntrinsicFollowsTheAxis() {
        String page = """
                <style>
                  #a { margin-inline-start: 5px; all: initial }
                  #b { writing-mode: vertical-rl; contain-intrinsic-inline-size: 30px }
                </style>
                <div id=a></div><div id=b></div>
                """;
        try (View s = open(page)) {
            assertEquals("0px", computed(s, "a", "margin-left"), "all は先の論理の宣言も書き換える");
            assertEquals("30px", computed(s, "b", "contain-intrinsic-height"), "縦書きのインラインの軸は高さ");
            assertEquals("none", computed(s, "b", "contain-intrinsic-width"));
        }
    }

    @Test
    void positionTryKeepsLogicalNamesUntilApplied() {
        // @position-try の論理の inset・margin・寸法は当てる要素の向きで写す（以前は横書きの ltr と決め打ちしていた）
        String css = "@position-try --t { inset-inline-start: 4px; margin-block: 2px; inline-size: 9px; padding-inline: 1px }";
        var sheet = CssParser.parse(css, 800);
        var decls = sheet.positionTryRules.get("--t").declarations();
        assertEquals("4px", decls.get("inset-inline-start"));
        assertEquals("2px", decls.get("margin-block-end"));
        assertEquals("9px", decls.get("inline-size"));
        assertFalse(decls.containsKey("padding-inline-start"), "@position-try が受けない論理プロパティは捨てる");
        Style vertical = Style.ofMap(java.util.Map.of("writing-mode", "vertical-rl", "direction", "rtl"));
        assertEquals("bottom", LogicalProperties.physicalName("inset-inline-start", vertical));
        assertEquals("height", LogicalProperties.physicalName("inline-size", vertical));
        assertEquals("margin-left", LogicalProperties.physicalName("margin-block-end", vertical));
    }
}
