package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLInputElement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * グローバル属性と {@link HTMLElement} のプロパティ（計画書 §2.5 の BX-361D）: 反映の規則（HTML §2.6.1。属性との往復・既定値・
 * 不正な値・継承）、{@code click()}、{@code innerText}/{@code outerText}、{@code accesskey}。公開 API だけを使う。
 */
class GlobalAttributesContractTest {

    private static View view(String body) {
        View v = BulixEngine.html("<html><body style='margin:0'>" + body + "</body></html>").size(300, 200).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static HTMLElement el(View v, String id) {
        return (HTMLElement) v.window().getDocument().getElementById(id);
    }

    @Test
    void stringAttributesRoundTripAndDefaultToEmpty() {
        try (View v = view("<div id=d title='tip' lang=ja></div><div id=e></div>")) {
            HTMLElement d = el(v, "d"), e = el(v, "e");
            assertEquals("tip", d.getTitle());
            assertEquals("ja", d.getLang());
            assertEquals("", e.getTitle(), "無ければ空");
            e.setTitle("hello");
            assertEquals("hello", e.getAttribute("title"));
            e.setAccessKey("s");
            assertEquals("s", e.getAttribute("accesskey"));
            e.setNonce("n1");
            assertEquals("n1", e.getNonce());
        }
    }

    @Test
    void settersWriteTheReflectedAttribute() {
        try (View v = view("<div id=e></div>")) {
            HTMLElement e = el(v, "e");
            e.setLang("fr");
            assertEquals("fr", e.getAttribute("lang"));
            e.setAccessKey("k");
            assertEquals("k", e.getAccessKey());
            e.setInputMode("email");
            assertEquals("email", e.getAttribute("inputmode"));
            e.setEnterKeyHint("search");
            assertEquals("search", e.getAttribute("enterkeyhint"));
            e.setAutocapitalize("words");
            assertEquals("words", e.getAttribute("autocapitalize"));
            e.setAutofocus(true);
            assertEquals("", e.getAttribute("autofocus"));
            e.setAutofocus(false);
            assertFalse(e.hasAttribute("autofocus"));
        }
    }

    @Test
    void enumeratedAttributesAreLimitedToKnownValues() {
        try (View v = view("<div id=d dir=RTL inputmode=Numeric enterkeyhint=send></div><div id=e dir=sideways inputmode=bogus></div>")) {
            HTMLElement d = el(v, "d"), e = el(v, "e");
            assertEquals("rtl", d.getDir(), "大小を無視して既知の値の小文字");
            assertEquals("numeric", d.getInputMode());
            assertEquals("send", d.getEnterKeyHint());
            assertEquals("", e.getDir(), "不正な値は空");
            assertEquals("", e.getInputMode());
            assertEquals("", e.getEnterKeyHint(), "無ければ空");
            e.setDir("auto");
            assertEquals("auto", e.getAttribute("dir"));
        }
    }

    @Test
    void hiddenHasThreeStates() {
        try (View v = view("<div id=a hidden></div><div id=b hidden=UNTIL-FOUND></div><div id=c></div>")) {
            assertEquals(Boolean.TRUE, el(v, "a").getHidden());
            assertEquals("until-found", el(v, "b").getHidden());
            assertEquals(Boolean.FALSE, el(v, "c").getHidden());
            HTMLElement c = el(v, "c");
            c.setHidden("until-found");
            assertEquals("until-found", c.getAttribute("hidden"));
            c.setHidden("yes");
            assertEquals("", c.getAttribute("hidden"), "ほかの文字列は隠す");
            c.setHidden("");
            assertFalse(c.hasAttribute("hidden"), "空は外す");
            c.setHidden(true);
            assertEquals(Boolean.TRUE, c.getHidden());
            c.setHidden(false);
            assertFalse(c.hasAttribute("hidden"));
        }
    }

    @Test
    void inheritedBooleansWalkTheAncestors() {
        try (View v = view("<div translate=no spellcheck=false><p><span id=s></span></p></div>"
                + "<div translate=yes><span id=t spellcheck></span></div><span id=u></span>")) {
            assertFalse(el(v, "s").isTranslate(), "祖先の no を継ぐ");
            assertFalse(el(v, "s").isSpellcheck());
            assertTrue(el(v, "t").isTranslate());
            assertTrue(el(v, "t").isSpellcheck(), "空は真");
            assertTrue(el(v, "u").isTranslate(), "既定は真");
            assertTrue(el(v, "u").isSpellcheck(), "既定は真");
            el(v, "u").setTranslate(false);
            assertEquals("no", el(v, "u").getAttribute("translate"));
            el(v, "u").setSpellcheck(false);
            assertEquals("false", el(v, "u").getAttribute("spellcheck"));
        }
    }

    @Test
    void autocapitalizeAndAutocorrectFallBackToTheForm() {
        try (View v = view("<form autocapitalize=words autocorrect=off><input id=i><div id=d></div></form>"
                + "<div id=x autocapitalize=on></div><div id=y autocapitalize=weird></div><div id=z></div>")) {
            assertEquals("words", el(v, "i").getAutocapitalize(), "部品は form の値を継ぐ");
            assertFalse(el(v, "i").isAutocorrect());
            assertEquals("", el(v, "d").getAutocapitalize(), "部品でない要素は継がない");
            assertTrue(el(v, "d").isAutocorrect());
            assertEquals("sentences", el(v, "x").getAutocapitalize(), "on は sentences");
            assertEquals("sentences", el(v, "y").getAutocapitalize(), "不正な値は sentences");
            assertEquals("", el(v, "z").getAutocapitalize());
            el(v, "z").setAutocorrect(false);
            assertEquals("off", el(v, "z").getAttribute("autocorrect"));
        }
    }

    @Test
    void tabIndexDefaultsByFocusabilityAndParsesLikeHtml() {
        try (View v = view("<button id=b></button><a id=a href='#'></a><a id=n></a><div id=d></div>"
                + "<div id=t tabindex=' 3px'></div><div id=bad tabindex=x></div><div id=ce contenteditable></div>")) {
            assertEquals(0, el(v, "b").getTabIndex());
            assertEquals(0, el(v, "a").getTabIndex(), "href のあるリンク");
            assertEquals(-1, el(v, "n").getTabIndex(), "href の無いリンク");
            assertEquals(-1, el(v, "d").getTabIndex());
            assertEquals(3, el(v, "t").getTabIndex(), "先頭の空白を飛ばし、続く文字は無視");
            assertEquals(-1, el(v, "bad").getTabIndex(), "不正な値は既定");
            assertEquals(0, el(v, "ce").getTabIndex(), "編集の根");
            el(v, "d").setTabIndex(5);
            assertEquals("5", el(v, "d").getAttribute("tabindex"));
        }
    }

    @Test
    void inertAutofocusAndPopoverReflect() {
        try (View v = view("<div id=d inert></div><input id=i autofocus><div id=p popover></div><div id=m popover=MANUAL></div>"
                + "<div id=w popover=xyz></div><div id=n></div>")) {
            assertTrue(el(v, "d").isInert());
            assertFalse(el(v, "n").isInert());
            el(v, "n").setInert(true);
            assertTrue(el(v, "n").hasAttribute("inert"));
            assertTrue(el(v, "i").isAutofocus());
            assertEquals("auto", el(v, "p").getPopover(), "空は auto");
            assertEquals("manual", el(v, "m").getPopover());
            assertEquals("manual", el(v, "w").getPopover(), "不正な値は manual");
            assertNull(el(v, "n").getPopover(), "無ければ null");
            HTMLElement p = el(v, "p");
            p.showPopover();
            assertTrue(p.matches(":popover-open"));
            assertFalse(p.togglePopover(false));
            assertTrue(p.togglePopover(true));
            assertTrue(p.togglePopover(true), "既に開いていれば開いたまま");
            p.hidePopover();
            assertFalse(p.matches(":popover-open"));
            el(v, "n").setPopover("manual");
            assertEquals("manual", el(v, "n").getAttribute("popover"));
            el(v, "n").setPopover(null);
            assertFalse(el(v, "n").hasAttribute("popover"));
        }
    }

    @Test
    void clickSendsAnUntrustedClickAndRunsTheActivationBehavior() {
        try (View v = view("<input id=c type=checkbox><button id=b disabled></button><div id=d></div>")) {
            HTMLInputElement c = (HTMLInputElement) el(v, "c");
            List<String> seen = new ArrayList<>();
            c.addEventListener("click", e -> seen.add(e.getType() + ":" + e.isTrusted() + ":" + e.isBubbles() + ":" + e.isCancelable()));
            c.click();
            assertEquals(List.of("click:false:true:true"), seen);
            assertTrue(c.isChecked(), "押す動作でチェックが入る");
            List<String> disabled = new ArrayList<>();
            el(v, "b").addEventListener("click", e -> disabled.add("click"));
            el(v, "b").click();
            assertEquals(List.of(), disabled, "無効な部品は何もしない");
            HTMLElement d = el(v, "d");
            List<String> nested = new ArrayList<>();
            d.addEventListener("click", e -> {
                nested.add("click");
                d.click(); // 途中の自分への click() は何もしない
            });
            d.click();
            assertEquals(List.of("click"), nested);
        }
    }

    @Test
    void innerTextFollowsTheRendering() {
        try (View v = view("<div id=r>a  b<br>c<p>para</p><span style='display:none'>gone</span>"
                + "<span style='text-transform:uppercase'>up</span><div>blk</div>"
                + "<span style='visibility:hidden'>hid</span><pre>x  y</pre>"
                + "<table><tr><td>1</td><td>2</td></tr><tr><td>3</td></tr></table></div>"
                + "<div id=none style='display:none'>raw  text</div>")) {
            assertEquals("a b\nc\n\npara\n\nUP\nblk\nx  y\n1\t2\n3", el(v, "r").getInnerText());
            assertEquals("raw  text", el(v, "none").getInnerText(), "描かれていなければ textContent");
            assertEquals(el(v, "r").getInnerText(), el(v, "r").getOuterText());
        }
    }

    @Test
    void writingInnerAndOuterTextTurnsNewlinesIntoBreaks() {
        try (View v = view("<div id=d><b>old</b></div><div id=p><span id=o>x</span></div>")) {
            HTMLElement d = el(v, "d");
            d.setInnerText("one\ntwo\r\nthree");
            assertEquals("one<br>two<br>three", d.getInnerHTML());
            el(v, "o").setOuterText("a\nb");
            assertEquals("a<br>b", el(v, "p").getInnerHTML());
            HTMLElement detached = (HTMLElement) v.window().getDocument().createElement("span");
            DOMException ex = assertThrows(DOMException.class, () -> detached.setOuterText("z"));
            assertEquals("NoModificationAllowedError", ex.getName());
        }
    }

    @Test
    void accessKeyFocusesAndActivatesTheFirstAssignedElement() {
        try (View v = view("<button id=b accesskey='s S'>save</button><button id=b2 accesskey=s>second</button>"
                + "<input id=i accesskey=n><button id=h hidden accesskey=h></button>")) {
            HTMLElement b = el(v, "b");
            assertEquals("Alt+S", b.getAccessKeyLabel());
            assertEquals("Alt+H", el(v, "h").getAccessKeyLabel(), "割り当ては隠しても読める");
            List<String> clicks = new ArrayList<>();
            b.addEventListener("click", e -> clicks.add("b"));
            el(v, "b2").addEventListener("click", e -> clicks.add("b2"));
            v.input().dispatch(HostInput.keyDown("s", "KeyS", KeyMods.ALT));
            v.input().dispatch(HostInput.keyUp("s", "KeyS", KeyMods.ALT));
            assertEquals(List.of("b"), clicks, "木の順で最初の要素だけ");
            assertSame(b, v.window().getDocument().getActiveElement());
            v.input().dispatch(HostInput.keyDown("n", "KeyN", KeyMods.ALT));
            assertSame(el(v, "i"), v.window().getDocument().getActiveElement(), "押す動作の無い要素はフォーカスだけ");
            List<String> plain = new ArrayList<>();
            b.addEventListener("click", e -> plain.add("b"));
            v.input().dispatch(HostInput.keyDown("s", "KeyS", 0));
            assertEquals(List.of(), plain, "修飾キーが無ければ効かない");
            v.input().dispatch(HostInput.keyDown("s", "KeyS", KeyMods.ALT | KeyMods.CONTROL));
            assertEquals(List.of(), plain, "Ctrl を足すと効かない");
        }
    }
}
