package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.FocusInfo;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.TextInputHints;
import io.github.bulixengine.host.Tooltip;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.CSSStyleSheet;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLDialogElement;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLLinkElement;
import io.github.bulixengine.web.HTMLStyleElement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * グローバル属性の動作（計画書 §2.5 の BX-361D）: {@code dir=auto} の向き、後から足した {@code <style>}・{@code <link>} と
 * {@code document.styleSheets}、{@code <dialog>}、読み込みの {@code autofocus}、{@code title} のツールチップ、IME への助言、
 * {@code hidden=until-found} の {@code beforematch}。公開 API だけを使う（時刻は手で進める）。
 */
class GlobalAttributeBehaviorTest {

    private static View view(String html) {
        View v = BulixEngine.html(html).size(300, 200).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static String computed(View v, String id, String property) {
        return v.window().getComputedStyle(v.window().getDocument().getElementById(id)).getPropertyValue(property);
    }

    @Test
    void dirAutoTakesTheDirectionOfTheFirstStrongCharacter() {
        try (View v = view("<html><body><div id=a dir=auto>\u05e9\u05dc\u05d5\u05dd abc</div>"
                + "<div id=b dir=auto><span dir=rtl>\u05e9</span>abc</div><input id=i dir=auto value='\u05e9'>"
                + "<div id=c dir=auto>123</div><bdi id=d>\u05e9</bdi></body></html>")) {
            assertEquals("rtl", computed(v, "a", "direction"));
            assertEquals("ltr", computed(v, "b", "direction"), "dir を持つ子孫の中は読まない");
            assertEquals("rtl", computed(v, "i", "direction"), "文字の欄は値で決める");
            assertEquals("ltr", computed(v, "c", "direction"), "強い文字が無ければ ltr");
            assertEquals("rtl", computed(v, "d", "direction"), "dir の無い bdi も中身で決める");
            assertTrue(v.window().getDocument().getElementById("a").matches(":dir(rtl)"));
            Element c = v.window().getDocument().getElementById("c");
            c.setTextContent("\u05e9 changed");
            v.frame(16, true);
            assertEquals("rtl", computed(v, "c", "direction"), "中身を変えると向きを決め直す");
        }
    }

    @Test
    void stylesAddedRemovedAndChangedAfterLoadApply() {
        try (View v = view("<html><head><style id=s1>#t { color: rgb(1, 2, 3) }</style></head><body><div id=t>x</div></body></html>")) {
            Document d = v.window().getDocument();
            assertEquals("rgb(1, 2, 3)", computed(v, "t", "color"));
            HTMLStyleElement added = (HTMLStyleElement) d.createElement("style");
            added.setTextContent("#t { background-color: rgb(4, 5, 6) }");
            d.getHead().appendChild(added);
            assertEquals("rgb(4, 5, 6)", computed(v, "t", "background-color"), "足した <style> は次の問いで当たる");
            assertEquals(2, d.getStyleSheets().getLength());
            assertSame(d.getStyleSheets(), d.getStyleSheets(), "文書ごとに同じ一覧");
            added.setTextContent("#t { background-color: rgb(7, 8, 9) }");
            assertEquals("rgb(7, 8, 9)", computed(v, "t", "background-color"), "中身を変えると当て直す");
            added.setMedia("print");
            assertEquals("print", added.getMedia());
            assertEquals("rgba(0, 0, 0, 0)", computed(v, "t", "background-color"), "media が合わなければ当てない");
            added.setMedia("");
            d.getElementById("s1").remove();
            assertEquals("rgb(0, 0, 0)", computed(v, "t", "color"), "外した <style> は外れる");
            assertEquals(1, d.getStyleSheets().getLength());
            assertNull(d.getStyleSheets().item(1));
            CSSStyleSheet sheet = added.getSheet();
            assertNotNull(sheet);
            assertSame(sheet, d.getStyleSheets().item(0), "同じ中身の間は同じシート");
            sheet.insertRule("#t { color: rgb(10, 11, 12) }", 1);
            assertEquals("rgb(10, 11, 12)", computed(v, "t", "color"), "CSSOM で足した規則も当たる");
            added.setDisabled(true);
            assertTrue(added.isDisabled());
            assertEquals("rgb(0, 0, 0)", computed(v, "t", "color"), "無効にしたシートは当てない");
            HTMLStyleElement detached = (HTMLStyleElement) d.createElement("style");
            assertNull(detached.getSheet(), "接続していなければシートは無い");
        }
    }

    @Test
    void loadingReadsEachLinkedStylesheetOnce() {
        // 読み込みで持ち主のシートを集めるのは 1 回（シートを作る CSS と、後から変わったシートを差し替えるための控えは同じ値。BX-361D の後退）
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        try (View v = BulixEngine.html("<html><head><link rel=stylesheet href=a.css><style>#t { width: 10px }</style></head>"
                        + "<body><div id=t>x</div></body></html>")
                .resources(name -> {
                    if (name.equals("a.css")) { reads.incrementAndGet(); return "#t { color: rgb(1, 2, 3) }"; }
                    return null;
                }).size(300, 200).manualTime().build()) {
            v.frame(0, true);
            v.frame(16, true);
            assertEquals("rgb(1, 2, 3)", computed(v, "t", "color"));
            assertEquals(1, reads.get(), "読み込みと描画で <link> の中身を読んだ回数");
        }
    }

    @Test
    void linkStylesheetsFollowTheirAttributes() {
        try (View v = BulixEngine.html("<html><head><link id=l rel=stylesheet href=a.css></head><body><div id=t>x</div></body></html>")
                .resources(name -> switch (name) {
                    case "a.css" -> "#t { color: rgb(1, 2, 3) }";
                    case "b.css" -> "#t { color: rgb(4, 5, 6) }";
                    default -> null;
                }).size(300, 200).manualTime().build()) {
            v.frame(0, true);
            HTMLLinkElement l = (HTMLLinkElement) v.window().getDocument().getElementById("l");
            assertEquals("rgb(1, 2, 3)", computed(v, "t", "color"));
            assertEquals("stylesheet", l.getRel());
            assertEquals("a.css", l.getHref());
            assertNotNull(l.getSheet());
            l.setHref("b.css");
            assertEquals("rgb(4, 5, 6)", computed(v, "t", "color"), "href を変えると読み直す");
            l.setDisabled(true);
            assertTrue(l.isDisabled());
            assertNull(l.getSheet(), "無効な link はシートを持たない");
            assertEquals(0, v.window().getDocument().getStyleSheets().getLength(), "無効な link は一覧に入らない");
            assertEquals("rgb(0, 0, 0)", computed(v, "t", "color"));
            l.setDisabled(false);
            l.setMedia("print");
            assertEquals("print", l.getMedia());
            assertEquals("rgb(0, 0, 0)", computed(v, "t", "color"), "media が合わなければ当てない");
            l.setMedia("");
            l.setRel("icon");
            assertNull(l.getSheet(), "stylesheet でない link はシートを持たない");
            assertEquals("rgb(0, 0, 0)", computed(v, "t", "color"));
        }
    }

    @Test
    void styleMediaAttributeIsHonouredAtLoad() {
        try (View v = view("<html><head><style media='print'>#t { color: rgb(1, 2, 3) }</style>"
                + "<style media='screen'>#u { color: rgb(4, 5, 6) }</style></head><body><div id=t>x</div><div id=u>y</div></body></html>")) {
            assertEquals("rgb(0, 0, 0)", computed(v, "t", "color"), "読み込みのときも media を見る");
            assertEquals("rgb(4, 5, 6)", computed(v, "u", "color"));
        }
    }

    @Test
    void dialogOpensClosesAndKeepsTheReturnValue() {
        try (View v = view("<html><body><dialog id=dl><p>hi</p></dialog></body></html>")) {
            HTMLDialogElement dl = (HTMLDialogElement) v.window().getDocument().getElementById("dl");
            List<String> events = new ArrayList<>();
            dl.addEventListener("close", e -> events.add("close:" + dl.getReturnValue()));
            assertFalse(dl.isOpen());
            dl.showModal();
            assertTrue(dl.isOpen());
            assertTrue(dl.matches(":modal"));
            dl.close("ok");
            assertFalse(dl.isOpen());
            assertEquals(List.of("close:ok"), events);
            dl.show();
            assertTrue(dl.isOpen());
            assertFalse(dl.matches(":modal"));
            dl.setReturnValue("x");
            dl.close();
            assertEquals("x", dl.getReturnValue());
            dl.setOpen(true);
            assertTrue(dl.hasAttribute("open"), "open は属性を映す");
        }
    }

    @Test
    void autofocusFocusesTheFirstUsableElementAfterLoad() {
        try (View v = view("<html><body><input id=a autofocus disabled><input id=b autofocus><input id=c autofocus></body></html>")) {
            assertSame(v.window().getDocument().getElementById("b"), v.window().getDocument().getActiveElement());
        }
    }

    @Test
    void titleShowsATooltipAfterTheDelayAndHidesOnPress() {
        try (View v = view("<html><body style='margin:0'><div id=t title='line1\nline2' style='width:100px;height:50px'>"
                + "<span id=inner style='display:block;height:20px'>x</span></div>"
                + "<div title='' style='width:100px;height:50px'><span>blocked</span></div></body></html>")) {
            v.input().dispatch(HostInput.pointerMove(10, 10));
            v.frame(16, true);
            assertTrue(v.input().tooltip().isEmpty(), "遅延の前は出ない");
            v.frame(600, true);
            Tooltip tip = v.input().tooltip().orElseThrow();
            assertEquals("line1\nline2", tip.text(), "子の上でも祖先の title");
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.frame(700, true);
            assertTrue(v.input().tooltip().isEmpty(), "押すと消える");
            v.frame(1500, true);
            assertTrue(v.input().tooltip().isEmpty(), "同じ要素の上では出し直さない");
            v.input().dispatch(HostInput.pointerMove(10, 70));
            v.frame(2500, true);
            assertTrue(v.input().tooltip().isEmpty(), "空の title は祖先を出さない");
        }
    }

    @Test
    void focusCarriesTheTextInputHints() {
        try (View v = view("<html><body><form autocapitalize=words><input id=i inputmode=numeric enterkeyhint=send spellcheck=false autocorrect=off>"
                + "</form><button id=b>b</button></body></html>")) {
            ((HTMLElement) v.window().getDocument().getElementById("i")).focus();
            v.frame(16, true);
            FocusInfo f = v.input().focus().orElseThrow();
            assertEquals(new TextInputHints("numeric", "send", "words", false, false), f.hints());
            ((HTMLElement) v.window().getDocument().getElementById("b")).focus();
            v.frame(32, true);
            assertEquals(TextInputHints.DEFAULT, v.input().focus().orElseThrow().hints());
        }
    }

    @Test
    void fragmentNavigationRevealsHiddenUntilFound() {
        try (View v = view("<html><body><a id=link href='#target'>go</a><div id=outer hidden=until-found>"
                + "<p id=target>found</p></div></body></html>")) {
            Element outer = v.window().getDocument().getElementById("outer");
            List<String> seen = new ArrayList<>();
            outer.addEventListener("beforematch", e -> seen.add(e.getType() + ":" + e.isBubbles() + ":" + outer.hasAttribute("hidden")));
            ((HTMLElement) v.window().getDocument().getElementById("link")).click();
            v.frame(16, true);
            assertEquals(List.of("beforematch:true:true"), seen, "見せる前に送る");
            assertFalse(outer.hasAttribute("hidden"));
        }
    }
}
