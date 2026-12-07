package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.WebViewSurface;
import com.nishiyu.enderframelib.api.dom.CSSStyleDeclaration;
import com.nishiyu.enderframelib.api.dom.Element;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 値の置き換え（{@code var()}・{@code env()}）・{@code :root} の変数・単位の無い数・{@code element.style} を、文書を描いて
 * 外から見た値（{@code getComputedStyle}・CSSOM）で確かめる（M7-2a）。
 */
class CssValueStrictnessTest {

    private static String computed(WebViewSurface s, String id, String property) {
        return s.dom().getComputedStyle(s.dom().getElementById(id)).getPropertyValue(property);
    }

    @Test
    void substitutionFunctionsAreCaseInsensitiveAndEmptyCustomPropertiesHaveNoFallback() {
        String page = """
                <div id=a style="--w: 30px; width: VAR(--w)"></div>
                <div id=b style="--e:; width: calc(var(--e, 50px) 30px)"></div>
                <div id=c style="padding-left: ENV(safe-area-inset-left, 5px); padding-right: env(no-such-variable, 7px)"></div>
                """;
        try (WebViewSurface s = EnderEngine.html(page).size(300, 200).build()) {
            s.frame(0, true);
            assertEquals("30px", computed(s, "a", "width"), "VAR() は var() と同じ");
            assertEquals("30px", computed(s, "b", "width"), "空のカスタムプロパティは値で、フォールバックを使わない");
            assertEquals("0px", computed(s, "c", "padding-left"), "UA の安全域は 0");
            assertEquals("7px", computed(s, "c", "padding-right"), "知らない環境変数はフォールバック");
        }
    }

    @Test
    void rootVariablesFollowTheCascade() {
        // 以前は :root を含む規則のカスタムプロパティを、メディア条件と当たり外れを見ずにシート全体の表へ集めていた
        String page = """
                <style>
                  html.dark:root { --c: 10px }
                  @media (max-width: 1px) { :root { --d: 11px } }
                  :root { --e: 12px }
                </style>
                <div id=r style="width: var(--c, 40px); height: var(--d, 41px); padding-left: var(--e, 0px)"></div>
                """;
        try (WebViewSurface s = EnderEngine.html(page).size(300, 200).build()) {
            s.frame(0, true);
            assertEquals("40px", computed(s, "r", "width"), "当たらない :root 規則の変数は届かない");
            assertEquals("41px", computed(s, "r", "height"), "偽のメディア条件の中の変数は届かない");
            assertEquals("12px", computed(s, "r", "padding-left"));
        }
    }

    @Test
    void unitlessNonZeroNumbersAreNotLengths() {
        String page = "<div id=u style=\"margin-left: 10; height: 0; font-size: 12; padding-top: calc(4)\"></div>";
        try (WebViewSurface s = EnderEngine.html(page).size(300, 200).build()) {
            s.frame(0, true);
            assertEquals("0px", computed(s, "u", "margin-left"), "以前は 10px");
            assertEquals("0px", computed(s, "u", "height"), "0 は単位を省ける");
            assertEquals("16px", computed(s, "u", "font-size"), "以前は 12px");
            assertEquals("0px", computed(s, "u", "padding-top"), "calc(4) は数で長さでない");
        }
    }

    @Test
    void elementStyleParsesDeclarationsLikeCss() {
        try (WebViewSurface s = EnderEngine.empty().size(100, 100).build()) {
            Element el = s.dom().createElement("div");
            s.dom().getBody().appendChild(el);
            el.setAttribute("style", "background-image: url(\"a;b.png\"); --Foo: 1px; width: 10; color: red !important; color: blue");
            CSSStyleDeclaration st = el.getStyle();
            assertEquals("url(\"a;b.png\")", st.getPropertyValue("background-image"), "文字列の中の ; で切らない");
            assertEquals("1px", st.getPropertyValue("--Foo"), "カスタムプロパティは名前の大文字小文字を保つ");
            assertEquals("", st.getPropertyValue("--foo"));
            assertEquals("", st.getPropertyValue("width"), "文法に合わない宣言は持たない");
            assertEquals("red", st.getPropertyValue("COLOR"));
            assertEquals("important", st.getPropertyPriority("color"), "!important は後の通常の宣言に勝つ");
            assertEquals(3, st.getLength());

            st.setProperty("width", "10", null);
            assertEquals("", st.getPropertyValue("width"), "setProperty も文法に合わない値を受け取らない");
            st.setProperty("width", "10px", null);
            st.setProperty("width", "20px", "bogus");
            assertEquals("10px", st.getPropertyValue("width"), "important 以外の優先度は何もしない");
            st.setProperty("not-a-property", "1px", null);
            assertEquals("", st.getPropertyValue("not-a-property"));
            st.setProperty("--Bar", "x", null);
            assertEquals("x", st.getPropertyValue("--Bar"));
            assertTrue(st.getCssText().contains("--Bar: x;") && !st.getCssText().contains("width: 10;"), st.getCssText());
            s.frame(0, true);
            assertEquals("10px", s.dom().getComputedStyle(el).getPropertyValue("width"));
        }
    }
}
