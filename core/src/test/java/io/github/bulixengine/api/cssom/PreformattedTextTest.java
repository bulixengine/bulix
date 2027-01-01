package io.github.bulixengine.api.cssom;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import org.junit.jupiter.api.Test;

/**
 * HTML を読むとき、改行と空白の文字は、どの要素の中でも原文のまま文書に入る（WHATWG HTML §13.2.6.4.7。BX-367）。数えないのは、{@code pre}・{@code listing}・
 * {@code textarea} の開始タグのすぐ後の改行 1 つだけ。
 */
class PreformattedTextTest {
    private static View open(String body) {
        return BulixEngine.html("<!DOCTYPE html><body style='margin:0;font:16px/20px sans-serif'><div id=host>" + body + "</div>").size(300, 200).manualTime().build();
    }

    private static Element host(View v) {
        return v.window().getDocument().getElementById("host");
    }

    /** 左の HTML の中の文字（右）は、文書を読むときも {@code innerHTML} に書くときも同じ。 */
    @Test
    void onlyTheNewlineAfterTheStartTagIsDropped() {
        String[][] cases = {
                {"<pre><span>a</span>\n<span>b</span></pre>", "a\nb"},
                {"<pre>a<b>b</b>\nc</pre>", "ab\nc"},
                {"<pre>\nab\n</pre>", "ab\n"},
                {"<pre>\n\nab\n\n</pre>", "\nab\n\n"},
                {"<pre>\r\nab\r\ncd\ref</pre>", "ab\ncd\nef"},
                {"<pre><b>\nab</b></pre>", "\nab"},
                {"<pre><!--c-->\nab</pre>", "\nab"},
                {"<code>\nab\n</code>", "\nab\n"},
                {"<textarea>\nab\n</textarea>", "ab\n"},
                {"<style>\nb { color: red }\n</style>", "\nb { color: red }\n"},
                {"<script type=\"text/plain\">\nab\n</script>", "\nab\n"},
                {"<p>\n  ab\n  <b>cd</b>\n</p>", "\n  ab\n  cd\n"},
        };
        for (String[] c : cases) {
            try (View v = open(c[0])) {
                assertEquals(c[1], host(v).getTextContent(), c[0]);
                host(v).setInnerHTML(c[0]);
                assertEquals(c[1], host(v).getTextContent(), c[0] + "（innerHTML）");
            }
        }
    }

    /** 行ごとに要素で囲んだコード（色分けした {@code pre}）は、その数だけの行になる。 */
    @Test
    void linesOfHighlightedCodeStayApart() {
        try (View v = open("<pre style='margin:0;font:16px/20px monospace'><code><span>int a;</span>\n<span>int b;</span>\n\n<span>int c;</span></code></pre>")) {
            v.frame(0, true);
            assertEquals(80, host(v).getBoundingClientRect().getHeight());
        }
    }
}
