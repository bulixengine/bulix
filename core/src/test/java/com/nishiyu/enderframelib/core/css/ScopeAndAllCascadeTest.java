package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.WebViewSurface;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * カスケードの修正（M7-3b ①）を外から見た値（{@code getComputedStyle}）で確かめる: {@code @scope} の {@code :scope} の詳細度と根からの近さ
 * （CSS Cascade 6 §2.5・§6.6。WPT {@code scope-specificity}・{@code scope-proximity} の形）、{@code all} が {@code direction}・
 * {@code unicode-bidi} を書き換えないこと（CSS Cascade 5 §3.2。WPT {@code all-prop-001}）。
 */
class ScopeAndAllCascadeTest {

    private static String computed(WebViewSurface s, String id, String property) {
        return s.dom().getComputedStyle(s.dom().getElementById(id)).getPropertyValue(property);
    }

    private static WebViewSurface open(String page) {
        WebViewSurface s = EnderEngine.html(page).size(400, 300).systemFonts(false).build();
        s.frame(0, true);
        return s;
    }

    /** 再現: 以前は {@code :scope} を詳細度 0 の根に置き換え、後の {@code div.b}（0,1,1）が {@code :scope .b}（本来 0,2,0）に勝っていた。 */
    @Test
    void scopePseudoClassCountsAsAClassButTheNestingSelectorDoesNot() {
        String page = """
                <style>
                  @scope (#main) {
                    :scope .b { color: rgb(0, 128, 0) }
                    div.b { color: rgb(255, 0, 0) }
                    div.c { color: rgb(0, 128, 0) }
                    & .c { color: rgb(255, 0, 0) }
                    :where(:scope) .d { color: rgb(255, 0, 0) }
                    div.d { color: rgb(0, 128, 0) }
                  }
                </style>
                <div id=main><div id=b class=b></div><div id=c class=c></div><div id=d class=d></div></div>
                """;
        try (WebViewSurface s = open(page)) {
            assertEquals("rgb(0, 128, 0)", computed(s, "b", "color"), ":scope は擬似クラス 1 つ（0,1,0）");
            assertEquals("rgb(0, 128, 0)", computed(s, "c", "color"), "& は :where(:scope)（詳細度 0）");
            assertEquals("rgb(0, 128, 0)", computed(s, "d", "color"), ":where() の中の :scope は 0");
        }
    }

    /** 再現: 以前は近さを比べず、後に書いた（遠い根の）規則が勝っていた。 */
    @Test
    void theNearerScopingRootWinsOverOrderOfAppearance() {
        String page = """
                <style>
                  @scope (.light) { [id] { border-color: rgb(100, 100, 100) } }
                  @scope (.dark) { [id] { border-color: rgb(200, 200, 200) } }
                  @scope (.b) { span[id] { outline-color: rgb(0, 128, 0) } }
                  @scope (.a) { span[id] { outline-color: rgb(255, 0, 0) } }
                </style>
                <div class=light><div id=i1><div class=dark><div id=i2><div class=light><div id=i3>
                  <div class=dark><div id=i4></div></div>
                </div></div></div></div></div></div>
                <div class=a><div class=b><span id=s></span></div></div>
                """;
        try (WebViewSurface s = open(page)) {
            assertEquals("rgb(100, 100, 100)", computed(s, "i1", "border-top-color"));
            assertEquals("rgb(200, 200, 200)", computed(s, "i2", "border-top-color"));
            assertEquals("rgb(100, 100, 100)", computed(s, "i3", "border-top-color"), "近い .light が後の .dark に勝つ");
            assertEquals("rgb(200, 200, 200)", computed(s, "i4", "border-top-color"));
            assertEquals("rgb(0, 128, 0)", computed(s, "s", "outline-color"), "近さは出現順に勝つ");
        }
    }

    @Test
    void specificityWinsOverProximityAndScopedWinsOverUnscopedAtEqualSpecificity() {
        String page = """
                <style>
                  @scope (.a) { span[id] { color: rgb(0, 128, 0) } }
                  @scope (.b) { [id] { color: rgb(255, 0, 0) } }
                  @scope (.x) { [id] { background-color: rgb(0, 128, 0) } }
                  [id] { background-color: rgb(255, 0, 0) }
                </style>
                <div class=a><div class=b><span id=s></span></div></div>
                <div class=x><span id=t></span></div>
                """;
        try (WebViewSurface s = open(page)) {
            assertEquals("rgb(0, 128, 0)", computed(s, "s", "color"), "詳細度は近さより先に比べる");
            assertEquals("rgb(0, 128, 0)", computed(s, "t", "background-color"), "スコープの外の宣言は近さが無限");
        }
    }

    /** 再現: 以前は {@code unicode-bidi} を登録しておらず（宣言を捨て、算出値も空）、{@code all} の除外は {@code direction} だけだった。 */
    @Test
    void allLeavesDirectionAndUnicodeBidiAlone() {
        String page = """
                <style>
                  #a { direction: rtl; unicode-bidi: bidi-override; color: rgb(255, 0, 0); margin-left: 7px }
                  #a { all: initial }
                  #r { unicode-bidi: plaintext } #r { all: revert }
                  #x { unicode-bidi: isolate; unicode-bidi: sideways }
                </style>
                <div id=a></div><div id=r></div><div id=x></div>
                <bdo id=bdo dir=rtl>abc</bdo><bdi id=bdi>abc</bdi><span id=span>abc</span>
                """;
        try (WebViewSurface s = open(page)) {
            assertEquals("bidi-override", computed(s, "a", "unicode-bidi"), "all は unicode-bidi を書き換えない");
            assertEquals("rtl", computed(s, "a", "direction"), "all は direction を書き換えない");
            assertEquals("0px", computed(s, "a", "margin-left"), "他のプロパティは初期値");
            assertEquals("plaintext", computed(s, "r", "unicode-bidi"), "all: revert でも残る");
            assertEquals("isolate", computed(s, "x", "unicode-bidi"), "文法に合わない値は捨てる");
            assertEquals("isolate-override", computed(s, "bdo", "unicode-bidi"), "UA: bdo");
            assertEquals("isolate", computed(s, "bdi", "unicode-bidi"), "UA: bdi");
            assertEquals("normal", computed(s, "span", "unicode-bidi"));
        }
        assertTrue(PropertyRegistry.acceptsDeclaration("unicode-bidi", "isolate-override"));
        assertFalse(PropertyRegistry.acceptsDeclaration("unicode-bidi", "isolate bidi-override"));
        assertFalse(PropertyRegistry.allLonghands().contains("unicode-bidi"));
        assertFalse(PropertyRegistry.allLonghands().contains("direction"));
    }
}
