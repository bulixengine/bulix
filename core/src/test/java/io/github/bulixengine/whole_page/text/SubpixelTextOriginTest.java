package io.github.bulixengine.whole_page.text;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.wpt.WptReftestRatchetTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 文字の片の原点（BX-308 ③）: 描く項目の矩形は画素に丸めるが、字は丸める前の測った位置から横に置く。片に分けた文字の並び（インライン要素の
 * 境目・双方向の向きの変わり目）と 1 つの並びが同じ字の位置になる（以前は片ごとに原点を丸め、片の後ろの字が 1/4 画素ずれた。右から左の
 * 片は WPT の {@code css-writing-modes/bidi-*} が、要素の境目は {@code text-transform-bicameral-*} が段の一覧で見張る）。
 */
class SubpixelTextOriginTest {

    /** 送り幅が 650 / 600（1/1000 em）の字 A〜E だけの書体（17px で 11.05 / 10.2 px の小数の送り）。 */
    private static final SystemFonts FONT = new SystemFonts(List.of(new SystemFonts.Face(
            Path.of("core/src/test/resources/fonts/woff2/test.ttf").toAbsolutePath(), 0, Set.of("t"), "Test", 400, false, 5)),
            Locale.ENGLISH);

    private static final String STYLE = "<style>body{margin:0} div{font:17px t;margin-left:0.3px;color:black}</style>";

    @Test
    @DisplayName("インライン要素で分けた文字の並びは、1 つの並びと同じ画素に描く")
    void splitRunDrawsLikeOneRun() {
        Pixmap one = WptReftestRatchetTest.render(STYLE + "<div>ABCDE</div>", FONT, null);
        Pixmap split = WptReftestRatchetTest.render(STYLE + "<div>AB<span>CD</span>E</div>", FONT, null);
        assertEquals(0, differing(one, split), "片の原点を画素に丸めると、片の後ろの字が 1/4 画素ずれる");
    }

    private static int differing(Pixmap a, Pixmap b) {
        int n = 0;
        for (int y = 0; y < Math.min(a.height(), b.height()); y++) {
            for (int x = 0; x < Math.min(a.width(), b.width()); x++) if (a.get(x, y) != b.get(x, y)) n++;
        }
        return n;
    }
}
