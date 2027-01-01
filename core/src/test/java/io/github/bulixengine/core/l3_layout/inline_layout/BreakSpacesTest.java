package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * {@code white-space: break-spaces} で割れるのは保った空白の後ろだけ（空白の間を含む。CSS Text 3 §3）。最初の空白の手前では割らず、
 * 行末の空白はぶら下がらずにはみ出す（BX-345）。以前は語を最初の空白の手前で切り、空白だけを次の行へ送った（WPT css-text/white-space の
 * break-spaces-002・-003・-before-first-char-001 ほか）。
 */
class BreakSpacesTest {

    private static float adv(String s) {
        return FontFace.FALLBACK.advance(s, FontStyle.DEFAULT.withSize(16));
    }

    /** 行ごとの文字（片をつないだもの。空白も残す）。 */
    private static List<String> lines(float width, String text) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0;font-size:16px}</style></head><body><div id=t style=\"width:" + width
                + "px;white-space:break-spaces\">" + text + "</div></body></html>", 800, 600);
        LayoutFragment f = InlineTextTest.frag(v.frame(), "t");
        assertNotNull(f);
        List<String> out = new ArrayList<>();
        for (LineFragment l : f.lines) {
            StringBuilder sb = new StringBuilder();
            for (LinePiece p : l.pieces()) sb.append(p.string());
            out.add(sb.toString());
        }
        return out;
    }

    @Test
    void aSingleSpaceAfterAWordStaysOnTheLineAndOverflows() {
        assertEquals(List.of("XX ", "XX"), lines(adv("XX") + 0.5f, "XX XX"));
    }

    @Test
    void breaksComeOnlyAfterSpaces() {
        // X の後ろで割れる所は空白の後ろだけ: 「X 」の次の「XX 」は入らず次の行へ、続く「X」はその行に入る
        assertEquals(List.of("X ", "XX X"), lines(adv("XXXX") + 0.5f, "X XX X"));
    }

    @Test
    void spacesMayBreakBetweenEachOther() {
        assertEquals(List.of("XX ", "  ", "XX"), lines(adv("XX") + 0.5f, "XX   XX"));
    }
}
