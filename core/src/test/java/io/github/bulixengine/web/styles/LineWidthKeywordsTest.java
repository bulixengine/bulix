package io.github.bulixengine.web.styles;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.CSSStyleDeclaration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 線の幅の語（{@code thin} 1px・{@code medium} 3px・{@code thick} 5px）は、どの線でも・宣言でも {@code @keyframes} でも同じ px になる。換算の表は
 * {@code LineWidth} の 1 つ。以前は 4 か所にあり、{@code @keyframes} の補間は {@code border-*-width} だけが読んだ（ほかの線は途中の値を作らず、
 * 語のまま残った {@code thick} が {@code border} と {@code outline} で 0 になった）。
 */
class LineWidthKeywordsTest {
    private static final List<String> LINES = List.of("border-top-width", "outline-width", "column-rule-width");
    private static final String STYLES = "border-top-style:solid;outline-style:solid;column-rule-style:solid;column-count:2;";

    private static void check(String expected, String keyframes, String style) {
        List<Executable> all = new ArrayList<>();
        try (View v = BulixEngine.html("<style>@keyframes k{" + keyframes + "}#p{" + STYLES + style + "}</style><p id='p'>x</p>").size(200, 100).build()) {
            v.frame(0, true);
            v.frame(500, true);
            v.post(w -> {
                CSSStyleDeclaration cs = w.getComputedStyle(w.getDocument().getElementById("p"));
                for (String line : LINES) {
                    String got = cs.getPropertyValue(line);
                    all.add(() -> assertEquals(expected, got, line + " / " + keyframes + " / " + style));
                }
            }).join();
        }
        assertAll(all);
    }

    private static String all(String value) {
        StringBuilder out = new StringBuilder();
        for (String line : LINES) out.append(line).append(':').append(value).append(';');
        return out.toString();
    }

    @Test
    void declaredKeywords() {
        check("1px", "", all("thin"));
        check("3px", "", all("medium"));
        check("5px", "", all("THICK"));
        check("3px", "", "");
    }

    @Test
    void keyframeKeywords() {
        String half = "animation:k 1s linear both;animation-play-state:running";
        check("3px", "from{" + all("thin") + "}to{" + all("thick") + "}", half);
        check("5px", "from{" + all("thick") + "}to{" + all("thick") + "}", half);
        check("5px", "from{" + all("thin") + "}to{" + all("thick") + "}", "animation:k 100ms linear both");
        check("4px", "to{" + all("thick") + "}", all("medium") + half);
        check("5px", "from{" + all("thick") + "}to{" + all("thin") + "}", "animation:k 1s steps(1) both");
    }
}
