package io.github.bulixengine.whole_page.text;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.web.HTMLElement;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code text-overflow}（CSS Overflow 4 §4。BX-345 ㉒）の、切る位置（{@code InlineChromeParityTest} の表が Chrome と比べる）以外: 書き換えた後の絵が
 * 最初から作った絵と同じこと・行の中身の位置が変わらないこと・1 行の欄と、編集している間は切らないこと。
 */
class TextOverflowTest {
    private static final FontResolver AHEM = new SystemFonts(List.of(new SystemFonts.Face(Path.of("core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf"), 0,
            Set.of("ahem"), "Ahem", 400, false, 5)), Locale.ROOT);
    private static final String CSS = "<!DOCTYPE html><style>body{margin:0;font:10px/10px Ahem}#d{width:100px;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}"
            + "i{display:inline-block;width:30px;height:10px;background:red}input,textarea{box-sizing:border-box;width:108px;height:20px;border:0;padding:5px 4px;margin:0;"
            + "border-radius:0;font:10px/10px Ahem;outline:0;text-overflow:'  X'}::placeholder{color:black}</style>";

    private static StandaloneHost open(String body) {
        StandaloneHost v = new StandaloneHost(CSS + body, 200, 100, AHEM);
        v.ui().flushInvalidation();
        return v;
    }

    private static HTMLElement get(StandaloneHost v, String id) {
        return (HTMLElement) v.document().getElementById(id);
    }

    private static List<String> texts(StandaloneHost v) {
        return TestItems.absolute(TestItems.of(v.ui())).stream().filter(i -> i.text() != null && !i.text().isBlank()).map(TestItem::text).toList();
    }

    @Test
    void theCutFollowsEveryChange() {
        try (StandaloneHost v = open("<div id=d>aaaa<b id=b>bbbb</b><i></i>cccc</div>")) {
            assertEquals(List.of("aaaa", "bbbb", "…"), texts(v));
            HTMLElement d = get(v, "d");
            String[][] steps = {{"width", "70px", "aaaa bb …"}, {"width", "200px", "aaaa bbbb cccc"}, {"width", "130px", "aaaa bbbb c …"}, {"text-overflow", "'XY'", "aaaa bbbb XY"},
                    {"text-overflow", "clip", "aaaa bbbb cccc"}, {"text-overflow", "ellipsis", "aaaa bbbb c …"}, {"overflow", "visible", "aaaa bbbb cccc"},
                    {"overflow", "clip", "aaaa bbbb c …"}, {"direction", "rtl", "aaaa bb … cccc"}};
            for (String[] s : steps) {
                d.getStyle().setProperty(s[0], s[1]);
                v.ui().flushInvalidation();
                if (!s[1].equals("rtl")) assertEquals(List.of(s[2].split(" ")), texts(v), s[0] + ": " + s[1]);
                sameAsFresh(v, s[0] + ": " + s[1]);
            }
            get(v, "b").setTextContent("b");
            sameAsFresh(v, "文字を短くする");
        }
    }

    /** 今の面が、今の中身から最初に作った面と同じ項目・同じ絵。 */
    private static void sameAsFresh(StandaloneHost v, String after) {
        try (StandaloneHost fresh = open(v.document().getBody().getInnerHTML())) {
            v.ui().flushInvalidation();
            assertEquals(texts(fresh), texts(v), after);
            assertEquals(row(fresh), row(v), after);
        }
    }

    /** 切るのは描く分だけ: 要素の箱・スクロールの範囲は切らない行と同じ。 */
    @Test
    void theContentsKeepTheirPlaces() {
        try (StandaloneHost v = open("<div id=d>aaaa<b id=b>bbbbbbbb</b><i id=i></i></div>")) {
            assertEquals(80, get(v, "b").getBoundingClientRect().getWidth(), 0.01);
            assertEquals(120, get(v, "i").getBoundingClientRect().getLeft(), 0.01);
            assertEquals(150, get(v, "d").getScrollWidth(), 0.01);
        }
    }

    /** 左から 5px おきに、字のある所を {@code #}、無い所を {@code .} にした 1 行（y = 10）。 */
    private static String row(StandaloneHost v) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(200, 100, 1f).fonts(AHEM).clearColor(0xFFFFFFFF)) {
            v.frame(1000, sw, true);
            StringBuilder out = new StringBuilder();
            for (int x = 6; x < 110; x += 5) out.append((sw.pixmap().get(x, 10) & 0xFF) < 200 ? '#' : '.'); // プレースホルダーは灰色
            return out.toString();
        }
    }

    @Test
    void aFieldShowsTheMarkUntilItIsEdited() {
        String cut = "##############....##", whole = "####################";
        for (String field : new String[]{"<input id=f value=XXXXXXXXXXXXXXXXXX>", "<textarea id=f wrap=off>XXXXXXXXXXXXXXXXXX</textarea>"}) {
            try (StandaloneHost v = open(field + "<input id=g>")) {
                assertEquals(cut, row(v).substring(0, 20), field);
                get(v, "f").focus();
                assertEquals(whole, row(v).substring(0, 20), field + " を編集している間");
                get(v, "g").focus();
                assertEquals(cut, row(v).substring(0, 20), field + " から離れた後");
            }
        }
    }

    @Test
    void aPlaceholderIsCutLikeAValue() {
        String field = "<input id=f placeholder=MMMMMMMMMMMMMMMMMMMMMMMMMMMMMM style=\"text-overflow:%s\">";
        try (StandaloneHost clip = open(field.formatted("clip")); StandaloneHost spaces = open(field.formatted("'                '"))) {
            assertTrue(row(clip).substring(12, 19).contains("#"), row(clip));
            assertEquals(".......", row(spaces).substring(12, 19), "代わりの空白の分だけ空く: " + row(spaces));
            assertEquals(row(clip).substring(0, 8), row(spaces).substring(0, 8));
        }
        try (StandaloneHost v = open("<input id=f value=XXXXX>")) {
            assertEquals("##########..........", row(v).substring(0, 20), "入る値はそのまま");
        }
    }
}
