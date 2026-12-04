package com.nishiyu.enderframelib.core.kernel.compiler;

import com.nishiyu.enderframelib.core.css.StyleStateAutomaton;
import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.core.css.CssParser;
import com.nishiyu.enderframelib.core.css.StyleResolver;
import com.nishiyu.enderframelib.core.css.StyleSheet;
import com.nishiyu.enderframelib.core.css.model.ElementState;
import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.parser.HtmlParser;
import org.junit.jupiter.api.Test;

class StyleStateAutomatonTest {

    private static HtmlDocument doc() {
        return (HtmlDocument) HtmlParser.parseDocument("""
                <div class="menu"><div class="item" id="in"></div></div>
                <div class="item" id="out"></div>
                <div class="parent" id="p"><div class="child" id="c"></div></div>
                <button id="b" class="btn">x</button>
                """);
    }

    private static HtmlNode byId(HtmlDocument d, String id) {
        return d.getElementById(id);
    }

    @Test
    void interactiveMaskCollectsOnlyMatchingStates() {
        HtmlDocument d = doc();
        StyleSheet sheet = CssParser.parse("""
                .menu .item:hover { color: #ff0000; }
                .parent:hover .child { color: #00ff00; }
                .btn:hover { color: #111111; }
                .btn:active { color: #222222; }
                .btn:focus { color: #333333; }
                .btn.never:hover { color: #444444; }
                """, 320);
        assertEquals(ElementState.HOVER, StyleStateAutomaton.interactiveMask(byId(d, "in"), sheet));
        assertEquals(0, StyleStateAutomaton.interactiveMask(byId(d, "out"), sheet));
        assertEquals(ElementState.HOVER, StyleStateAutomaton.interactiveMask(byId(d, "p"), sheet));
        assertEquals(0, StyleStateAutomaton.interactiveMask(byId(d, "c"), sheet));
        assertEquals(ElementState.HOVER | ElementState.ACTIVE | ElementState.FOCUS,
                StyleStateAutomaton.interactiveMask(byId(d, "b"), sheet));
        assertEquals(0, StyleStateAutomaton.interactiveMask(null, sheet));
        assertEquals(0, StyleStateAutomaton.interactiveMask(byId(d, "b"), null));
    }

    @Test
    void hasInteractiveRulesAgreesWithMask() {
        HtmlDocument d = doc();
        StyleSheet sheet = CssParser.parse(".btn:hover { color: red; } .item { color: blue; }", 320);
        for (String id : new String[]{"in", "out", "p", "c", "b"}) {
            HtmlNode n = byId(d, id);
            assertEquals(StyleStateAutomaton.interactiveMask(n, sheet) != 0, StyleResolver.hasInteractiveRules(n, sheet), id);
        }
    }

    @Test
    void interactiveRuleSubsetTracksSheetEdits() {
        StyleSheet sheet = CssParser.parse(".a { color: red; } .b:hover { color: blue; }", 320);
        assertEquals(1, sheet.interactiveRules().length);
        var before = sheet.rules();
        sheet.merge(CssParser.parse(".c:active { color: red; } .d:focus { color: red; }", 320));
        assertNotSame(before, sheet.rules(), "規則が増えたら集合ごと替わる（M3f-2）");
        assertEquals(3, sheet.interactiveRules().length, "規則が増えたら数え直す");
        assertSame(sheet.interactiveRules(), sheet.interactiveRules(), "変わらなければ使い回す");
    }
}
