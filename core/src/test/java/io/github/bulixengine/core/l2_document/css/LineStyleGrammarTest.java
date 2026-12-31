package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 線の種類の文法（CSS Backgrounds 3 §3.2 の {@code <line-style>} と CSS UI 4 §4.2 の {@code outline-style}）。{@code auto} は outline だけが受け、
 * {@code hidden} は border と column-rule だけが受ける。以前は border の辺の style に文法が無く、エンジンの列挙（outline と共有）のまま
 * {@code border-top-style: auto} を受けていた（BX-364B で型付き CSS の列挙をプロパティの文法で絞る試験が見つけた）。
 */
class LineStyleGrammarTest {

    @Test
    void autoIsOnlyAnOutlineStyleAndHiddenIsNot() {
        String html = "<div id=a style='border-top-style: dotted; border-top-style: auto'></div>"
                + "<div id=b style='border-inline-start-style: dotted; border-inline-start-style: auto'></div>"
                + "<div id=c style='column-rule-style: dotted; column-rule-style: auto'></div>"
                + "<div id=d style='outline-style: dotted; outline-style: auto'></div>"
                + "<div id=e style='outline-style: dotted; outline-style: hidden'></div>"
                + "<div id=f style='border-style: auto'></div>";
        try (View view = BulixEngine.html(html).size(200, 200).build()) {
            var w = view.window();
            var doc = w.getDocument();
            view.frame(0, true);
            assertEquals("dotted", w.getComputedStyle(doc.getElementById("a")).getPropertyValue("border-top-style"), "border は auto を受けない");
            assertEquals("dotted", w.getComputedStyle(doc.getElementById("b")).getPropertyValue("border-left-style"), "論理の辺も同じ");
            assertEquals("dotted", w.getComputedStyle(doc.getElementById("c")).getPropertyValue("column-rule-style"));
            assertEquals("auto", w.getComputedStyle(doc.getElementById("d")).getPropertyValue("outline-style"), "outline は auto を受ける");
            assertEquals("dotted", w.getComputedStyle(doc.getElementById("e")).getPropertyValue("outline-style"), "outline は hidden を受けない");
            assertEquals("none", w.getComputedStyle(doc.getElementById("f")).getPropertyValue("border-top-style"), "ショートハンドも");
        }
    }
}
