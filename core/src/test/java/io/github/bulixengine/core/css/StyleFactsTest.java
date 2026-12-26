package io.github.bulixengine.core.css;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.css.model.CssKeywords;
import io.github.bulixengine.core.css.model.CssKeywords.Alignment;
import io.github.bulixengine.core.css.model.Overflow;
import io.github.bulixengine.core.text.model.FontStyle;
import io.github.bulixengine.core.text.model.WhiteSpace;
import io.github.bulixengine.core.text.model.WordBreak;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 算出スタイルから導く事実（{@link StyleFacts}）を、仕様の規則から書いた期待値の表で見る。宣言は算出済みの値として渡す
 * （構文の検査は字句解析とカスケードの側。ここへは読めない値も来うるので、その扱いも表に入れる）。
 */
class StyleFactsTest {

    private static ComputedStyle style(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return ComputedStyle.of(m, 16f, 16f);
    }

    private static StyleFacts facts(String... kv) {
        return style(kv).facts();
    }

    @Test
    void overflowAxesFollowTheVisibleClipPairingRule() {
        // CSS Overflow 3 §3.1: 片方だけが visible・clip なら visible は auto・clip は hidden。paint containment は visible を clip にする
        String[][] cases = {
                // overflow-x, overflow-y, 期待 x, 期待 y
                {null, null, "VISIBLE", "VISIBLE"},
                {"hidden", null, "HIDDEN", "AUTO"},
                {null, "scroll", "AUTO", "SCROLL"},
                {"clip", null, "CLIP", "VISIBLE"},
                {"visible", "clip", "VISIBLE", "CLIP"},
                {"clip", "auto", "HIDDEN", "AUTO"},
                {"auto", "hidden", "AUTO", "HIDDEN"},
                {"bogus", null, "VISIBLE", "VISIBLE"}, // 読めない値は初期値
        };
        for (String[] c : cases) {
            Map<String, String> m = new LinkedHashMap<>();
            if (c[0] != null) m.put(CssProperty.OVERFLOW_X, c[0]);
            if (c[1] != null) m.put(CssProperty.OVERFLOW_Y, c[1]);
            StyleFacts f = ComputedStyle.of(m, 16f, 16f).facts();
            String at = c[0] + " / " + c[1];
            assertEquals(Overflow.valueOf(c[2]), f.overflowX, at);
            assertEquals(Overflow.valueOf(c[3]), f.overflowY, at);
            assertEquals(f.overflowX.scrolls() || f.overflowY.scrolls(), f.scrollContainer, at);
        }
        StyleFacts painted = facts(CssProperty.CONTAIN, "paint");
        assertEquals(Overflow.CLIP, painted.overflowX);
        assertEquals(Overflow.CLIP, painted.overflowY);
        assertFalse(painted.scrollContainer);
        assertTrue(facts(CssProperty.OVERFLOW_X, "hidden").scrollContainer);
    }

    @Test
    void containmentBitsAndContainerQueries() {
        int size = ComputedStyle.CONTAIN_SIZE, inline = ComputedStyle.CONTAIN_INLINE_SIZE, layout = ComputedStyle.CONTAIN_LAYOUT,
                paint = ComputedStyle.CONTAIN_PAINT, styleBit = ComputedStyle.CONTAIN_STYLE;
        Object[][] cases = {
                {new String[]{}, 0},
                {new String[]{CssProperty.CONTAIN, "strict"}, size | layout | paint | styleBit},
                {new String[]{CssProperty.CONTAIN, "content"}, layout | paint | styleBit},
                {new String[]{CssProperty.CONTAIN, "layout paint"}, layout | paint},
                {new String[]{CssProperty.CONTAIN, "inline-size"}, inline},
                {new String[]{"content-visibility", "hidden"}, size | layout | paint | styleBit},
                {new String[]{"content-visibility", "auto"}, layout | paint | styleBit},
                // CSS Contain 2 §3: 原子でないインラインの箱・表の内部の箱（セルを除く）には style だけが効く
                {new String[]{CssProperty.DISPLAY, "inline", CssProperty.CONTAIN, "strict"}, styleBit},
                {new String[]{CssProperty.DISPLAY, "table-row", CssProperty.CONTAIN, "paint"}, 0},
                {new String[]{CssProperty.DISPLAY, "table-cell", CssProperty.CONTAIN, "paint"}, paint},
                // float はブロック化するので効く（CSS Display 3 §2.7）
                {new String[]{CssProperty.DISPLAY, "inline", CssProperty.FLOAT, "left", CssProperty.CONTAIN, "size"}, size},
        };
        for (Object[] c : cases) {
            ComputedStyle s = style((String[]) c[0]);
            assertEquals((int) c[1], s.containment(), String.join(" ", (String[]) c[0]));
        }
        assertTrue(facts("content-visibility", "auto").contentVisibilityAuto);
        assertTrue(facts("content-visibility", "hidden").contentVisibilityHidden);

        // サイズの包含（contain の size・inline-size と container-type）
        Object[][] sizes = {
                {new String[]{}, false, false},
                {new String[]{CssProperty.CONTAIN, "size"}, true, true},
                {new String[]{CssProperty.CONTAIN, "inline-size"}, true, false},
                {new String[]{CssProperty.CONTAIN, "layout"}, false, false},
                {new String[]{CssProperty.CONTAINER_TYPE, "inline-size"}, true, false},
                {new String[]{CssProperty.CONTAINER_TYPE, "size"}, true, true},
                {new String[]{CssProperty.CONTAINER_TYPE, "normal"}, false, false},
                {new String[]{CssProperty.DISPLAY, "inline", CssProperty.CONTAINER_TYPE, "size"}, false, false},
        };
        for (Object[] c : sizes) {
            StyleFacts f = facts((String[]) c[0]);
            String at = String.join(" ", (String[]) c[0]);
            assertEquals(c[1], f.containsInlineSize, at);
            assertEquals(c[2], f.containsBlockSize, at);
        }
    }

    @Test
    void sizeFlagsForWidthAndHeight() {
        // 値, auto, %, 確定（auto・% を含む・内容で決まる語でない長さ）
        Object[][] cases = {
                {null, true, false, false}, {"auto", true, false, false}, {"100px", false, false, true}, {" 30px ", false, false, true},
                {"0", false, false, true}, {"10em", false, false, true}, {"10vw", false, false, true}, {"50%", false, true, false},
                {"calc(10px + 5%)", false, true, false}, {"calc(50px + 1em)", false, false, true}, {"min-content", false, false, false},
                {"max-content", false, false, false}, {"fit-content", false, false, false}, {"fit-content(50%)", false, true, false},
                {"fit-content(120px)", false, false, false},
        };
        for (Object[] c : cases) {
            String v = (String) c[0];
            StyleFacts w = v == null ? facts() : facts(CssProperty.WIDTH, v);
            StyleFacts h = v == null ? facts() : facts(CssProperty.HEIGHT, v);
            assertEquals(c[1], w.widthAuto, "width " + v);
            assertEquals(c[1], h.heightAuto, "height " + v);
            assertEquals(c[2], w.widthPercent, "width " + v);
            assertEquals(c[2], h.heightPercent, "height " + v);
            assertEquals(c[3], w.definiteWidth, "width " + v);
            assertEquals(c[3], h.definiteHeight, "height " + v);
        }
    }

    @Test
    void autoMarginsAreCaseAndSpaceInsensitive() {
        String[][] sides = {{CssProperty.MARGIN_TOP, "T"}, {CssProperty.MARGIN_RIGHT, "R"}, {CssProperty.MARGIN_BOTTOM, "B"},
                {CssProperty.MARGIN_LEFT, "L"}};
        Object[][] values = {{"auto", true}, {" auto ", true}, {"AUTO", true}, {"0", false}, {"10px", false}, {"5%", false},
                {"auto auto", false}};
        for (String[] side : sides) {
            for (Object[] v : values) {
                StyleFacts f = facts(side[0], (String) v[0]);
                boolean want = (boolean) v[1];
                String at = side[0] + ": " + v[0];
                assertEquals(side[1].equals("T") && want, f.autoMarginT, at);
                assertEquals(side[1].equals("R") && want, f.autoMarginR, at);
                assertEquals(side[1].equals("B") && want, f.autoMarginB, at);
                assertEquals(side[1].equals("L") && want, f.autoMarginL, at);
                assertEquals(side[1].equals("R") && want, f.marginRightAuto, at);
                assertEquals(side[1].equals("L") && want, f.marginLeftAuto, at);
            }
        }
    }

    @Test
    void autoStillResolvesToZeroPixels() {
        ComputedStyle s = style(CssProperty.MARGIN_LEFT, "auto", CssProperty.WIDTH, "auto");
        assertEquals(0f, s.typed().boxPx(s.typed().box.marginLeft, 500, 800, 600));
        assertEquals(0f, s.typed().boxPx(s.typed().box.width, 500, 800, 600));
    }

    @Test
    void percentDetectionReachesEveryDimensionAndEdge() {
        String[] props = {
                CssProperty.WIDTH, CssProperty.HEIGHT, CssProperty.MIN_WIDTH, CssProperty.MAX_WIDTH, CssProperty.MIN_HEIGHT,
                CssProperty.MAX_HEIGHT, CssProperty.LEFT, CssProperty.RIGHT, CssProperty.TOP, CssProperty.BOTTOM,
                CssProperty.FLEX_BASIS, CssProperty.MARGIN_TOP, CssProperty.MARGIN_RIGHT, CssProperty.MARGIN_BOTTOM,
                CssProperty.MARGIN_LEFT, CssProperty.PADDING_TOP, CssProperty.PADDING_RIGHT, CssProperty.PADDING_BOTTOM,
                CssProperty.PADDING_LEFT, CssProperty.ROW_GAP, CssProperty.COLUMN_GAP};
        Object[][] values = {{"12px", false}, {"2em", false}, {"10vw", false}, {"auto", false}, {"calc(2em + 1rem)", false},
                {"50%", true}, {"-10%", true}, {"calc(50% - 16px)", true}, {"min(10px, 3%)", true}, {"clamp(5px, 10%, 40px)", true},
                {"calc(100vw - min(40px, 10%))", true}};
        for (int i = 0; i < props.length; i++) {
            for (Object[] v : values) {
                Style st = style(props[i], (String) v[0]).typed();
                long[] lens = {
                        st.box.width, st.box.height, st.box.minWidth, st.box.maxWidth, st.box.minHeight, st.box.maxHeight,
                        st.box.left, st.box.right, st.box.top, st.box.bottom, st.flexGrid.flexBasis,
                        st.box.marginTop, st.box.marginRight, st.box.marginBottom, st.box.marginLeft,
                        st.box.paddingTop, st.box.paddingRight, st.box.paddingBottom, st.box.paddingLeft,
                        st.flexGrid.rowGap, st.flexGrid.columnGap};
                CssExprs ex = (i == 10 || i >= 19) ? st.flexGrid.exprs : st.box.exprs;
                assertEquals(v[1], CssLength.hasPercent(lens[i], ex), props[i] + ": " + v[0]);
            }
        }
    }

    @Test
    void horizontalFixedFollowsPercentInAnyInsetOrSpacing() {
        for (String p : new String[]{CssProperty.MIN_WIDTH, CssProperty.MAX_WIDTH, CssProperty.LEFT, CssProperty.RIGHT,
                CssProperty.TOP, CssProperty.BOTTOM, CssProperty.MARGIN_TOP, CssProperty.PADDING_LEFT}) {
            assertTrue(facts(CssProperty.WIDTH, "100px", p, "4px").horizontalFixed, p + " px");
            assertFalse(facts(CssProperty.WIDTH, "100px", p, "calc(50% - 2px)").horizontalFixed, p + " calc%");
        }
        assertFalse(facts(CssProperty.WIDTH, "100px", "writing-mode", "vertical-rl").horizontalFixed, "縦書きは横の大きさが固定でない");
    }

    @Test
    void edgesResolveAgainstTheirBases() {
        // 基準 200（%）・font-size 16・rem 16・ビューポート 800×600
        Object[][] cases = {{"0", 0f}, {"4px", 4f}, {"-5px", -5f}, {"10%", 20f}, {"2em", 32f}, {"1rem", 16f}, {"3vw", 24f},
                {"calc(2px + 3px)", 5f}, {"auto", 0f}};
        for (Object[] c : cases) {
            Style st = style(CssProperty.MARGIN_LEFT, (String) c[0], CssProperty.PADDING_TOP, (String) c[0],
                    CssProperty.BORDER_RIGHT_WIDTH, (String) c[0], CssProperty.COLUMN_GAP, (String) c[0]).typed();
            String at = (String) c[0];
            assertEquals((float) c[1], st.boxPx(st.box.marginLeft, 200f, 800f, 600f), 1e-4f, "margin " + at);
            if (!"auto".equals(at)) {
                assertEquals((float) c[1], st.boxPx(st.box.paddingTop, 200f, 800f, 600f), 1e-4f, "padding " + at);
                assertEquals((float) c[1], st.gridPx(st.flexGrid.columnGap, 200f, 800f, 600f), 1e-4f, "gap " + at);
            }
        }
    }

    @Test
    void lineHeightKindsAndValues() {
        // 値は種類ごとの単位で持つ（px は px、% は割合、em と数は font-size 倍）
        Object[][] cases = {
                {"normal", ComputedStyle.LH_NORMAL, 0f}, {"NORMAL", ComputedStyle.LH_NORMAL, 0f},
                {"20px", ComputedStyle.LH_PX, 20f}, {" 18px ", ComputedStyle.LH_PX, 18f}, {"12.5px", ComputedStyle.LH_PX, 12.5f},
                {"150%", ComputedStyle.LH_PERCENT, 1.5f}, {"1.5em", ComputedStyle.LH_EM, 1.5f},
                {"1.4", ComputedStyle.LH_NUMBER, 1.4f}, {"0", ComputedStyle.LH_NUMBER, 0f},
                {"px", ComputedStyle.LH_NORMAL, 0f}, {"abc", ComputedStyle.LH_NORMAL, 0f}, // 読めない値は normal
        };
        for (Object[] c : cases) {
            StyleFacts f = facts(CssProperty.LINE_HEIGHT, (String) c[0]);
            assertEquals((byte) c[1], f.lineHeightKind, (String) c[0]);
            if ((byte) c[1] != ComputedStyle.LH_NORMAL) assertEquals((float) c[2], f.lineHeightValue, 1e-6f, (String) c[0]);
        }
    }

    @Test
    void fontWeightAndFontStyle() {
        Object[][] weights = {{null, 400}, {"normal", 400}, {"bold", 700}, {"bolder", 700}, {"lighter", 100}, {"100", 100},
                {"700", 700}, {"400 ", 400}, {"x", 400}};
        for (Object[] c : weights) {
            StyleFacts f = c[0] == null ? facts() : facts(CssProperty.FONT_WEIGHT, (String) c[0]);
            assertEquals((int) c[1], f.fontWeight, String.valueOf(c[0]));
        }
        // 太字は 600 以上。letter-spacing の em・% は自分の font-size が基準。font-kerning: none は成形の鍵の kern=0
        assertEquals(new FontStyle(20f, true, true, 2f, 600, true, FontStyle.NORMAL_STRETCH, null),
                facts(CssProperty.FONT_SIZE, "20px", CssProperty.FONT_WEIGHT, "600", CssProperty.FONT_STYLE, "italic",
                        CssProperty.LETTER_SPACING, "0.1em").fontStyle);
        assertEquals(new FontStyle(16f, false, true, 4f, 500, true, FontStyle.NORMAL_STRETCH, "kern=0"),
                facts(CssProperty.FONT_WEIGHT, "500", CssProperty.FONT_STYLE, "oblique", CssProperty.LETTER_SPACING, "4px",
                        CssProperty.FONT_KERNING, " NONE ").fontStyle);
        assertFalse(facts(CssProperty.FONT_KERNING, "none").fontStyle.kerning());
        assertTrue(facts(CssProperty.FONT_KERNING, "normal").fontStyle.kerning());
        assertTrue(facts(CssProperty.FONT_KERNING, "auto").fontStyle.kerning());
    }

    @Test
    void textKeywords() {
        Object[][] spaces = {{null, WhiteSpace.NORMAL}, {"normal", WhiteSpace.NORMAL}, {"nowrap", WhiteSpace.NOWRAP}, {"NoWrap", WhiteSpace.NOWRAP},
                {"pre", WhiteSpace.PRE}, {"\tpre\n", WhiteSpace.PRE}, {"pre-wrap", WhiteSpace.PRE_WRAP}, {"pre-line", WhiteSpace.PRE_LINE},
                {"break-spaces", WhiteSpace.BREAK_SPACES}, {"prex", WhiteSpace.NORMAL}, {"x", WhiteSpace.NORMAL}};
        for (Object[] c : spaces) {
            assertEquals(c[1], WhiteSpace.of((String) c[0]), String.valueOf(c[0]));
        }
        Object[][] pairs = {{"collapse", "wrap", WhiteSpace.NORMAL}, {"collapse", "NoWrap", WhiteSpace.NOWRAP}, {"preserve", "nowrap", WhiteSpace.PRE},
                {"\tpreserve\n", "wrap", WhiteSpace.PRE_WRAP}, {"preserve-breaks", "wrap", WhiteSpace.PRE_LINE},
                {"preserve-breaks", "nowrap", WhiteSpace.PRESERVE_BREAKS_NOWRAP}, {"break-spaces", "wrap", WhiteSpace.BREAK_SPACES},
                {"break-spaces", "nowrap", WhiteSpace.PRE}, {"x", "x", WhiteSpace.NORMAL}};
        assertEquals(WhiteSpace.NORMAL, facts().whiteSpace);
        for (Object[] c : pairs) {
            assertEquals(c[2], facts(CssProperty.WHITE_SPACE_COLLAPSE, (String) c[0], CssProperty.TEXT_WRAP_MODE, (String) c[1]).whiteSpace, c[0] + " " + c[1]);
        }
        Object[][] breaks = {{null, WordBreak.NORMAL}, {"normal", WordBreak.NORMAL}, {"break-all", WordBreak.BREAK_ALL},
                {"KEEP-ALL", WordBreak.KEEP_ALL}, {"break-word", WordBreak.NORMAL}, {"x", WordBreak.NORMAL}};
        for (Object[] c : breaks) {
            assertEquals(c[1], WordBreak.of((String) c[0]), String.valueOf(c[0]));
            assertEquals(c[1], (c[0] == null ? facts() : facts(CssProperty.WORD_BREAK, (String) c[0])).wordBreak, String.valueOf(c[0]));
        }
        // overflow-wrap と、それと同じ意味の word-break: break-word（CSS Text 3 §5.2）
        Object[][] wraps = {
                {new String[]{}, false, false},
                {new String[]{CssProperty.OVERFLOW_WRAP, "normal"}, false, false},
                {new String[]{CssProperty.OVERFLOW_WRAP, "break-word"}, true, false},
                {new String[]{CssProperty.OVERFLOW_WRAP, "anywhere"}, true, true},
                {new String[]{CssProperty.WORD_BREAK, "break-word"}, true, true},
        };
        for (Object[] c : wraps) {
            StyleFacts f = facts((String[]) c[0]);
            assertEquals(c[1], f.overflowWrapBreaks, String.join(" ", (String[]) c[0]));
            assertEquals(c[2], f.overflowWrapAnywhere, String.join(" ", (String[]) c[0]));
        }
        assertEquals("…", facts(CssProperty.TEXT_OVERFLOW, "ellipsis", CssProperty.OVERFLOW_X, "hidden").overflowMark);
        assertNull(facts(CssProperty.TEXT_OVERFLOW, "ellipsis").overflowMark, "overflow: visible の箱は切らない");
        assertNull(facts(CssProperty.TEXT_OVERFLOW, "clip", CssProperty.OVERFLOW_X, "hidden").overflowMark);
        assertEquals("a  b c", facts(CssProperty.TEXT_OVERFLOW, "\"a  b\\a\\c c\"", CssProperty.OVERFLOW_X, "hidden").overflowMark, "空白はそのまま、改行の並びは空白 1 つ");
        for (String rtl : new String[]{"rtl", "RTL", " Rtl "}) assertTrue(facts(CssProperty.DIRECTION, rtl).rtl, rtl);
        for (String ltr : new String[]{"ltr", "bogus", ""}) assertFalse(facts(CssProperty.DIRECTION, ltr).rtl, ltr);
        assertFalse(facts().rtl);
    }

    @Test
    void boxFacts() {
        assertTrue(facts(CssProperty.DISPLAY, "none").displayNone);
        assertFalse(facts(CssProperty.DISPLAY, "flex").displayNone);
        assertFalse(facts().displayNone);
        for (String side : new String[]{"left", "right", "inline-start"}) assertTrue(facts(CssProperty.FLOAT, side).floating, side);
        assertFalse(facts(CssProperty.FLOAT, "none").floating);
        assertTrue(facts(CssProperty.BOX_SIZING, "border-box").borderBox);
        assertFalse(facts(CssProperty.BOX_SIZING, "content-box").borderBox);
        assertFalse(facts(CssProperty.BOX_SIZING, "x").borderBox);
        // スタイルだけで新しいブロック整形文脈を作るもの: float・layout / paint containment・スクロールする overflow（clip は作らない）
        assertFalse(facts().bfcByStyle);
        assertTrue(facts(CssProperty.FLOAT, "left").bfcByStyle);
        assertTrue(facts(CssProperty.CONTAIN, "layout").bfcByStyle);
        assertTrue(facts(CssProperty.CONTAIN, "paint").bfcByStyle);
        assertTrue(facts(CssProperty.OVERFLOW_X, "hidden").bfcByStyle);
        assertFalse(facts(CssProperty.OVERFLOW_X, "clip", CssProperty.OVERFLOW_Y, "clip").bfcByStyle);
    }

    @Test
    void flexAlignmentFoldsNormalAutoAndBaselineVariants() {
        // CSS Box Alignment 3: flex の項目では normal（と align-self: auto・legacy）は stretch、first / last baseline は baseline
        Object[][] items = {{null, "stretch"}, {"normal", "stretch"}, {"stretch", "stretch"}, {"start", "start"}, {"center", "center"},
                {"flex-end", "flex-end"}, {"baseline", "baseline"}, {"first baseline", "baseline"}, {"last baseline", "baseline"},
                {"self-end", "self-end"}, {"x", "stretch"}};
        for (Object[] c : items) {
            StyleFacts f = c[0] == null ? facts() : facts(CssProperty.ALIGN_ITEMS, (String) c[0]);
            assertEquals(c[1], f.alignItems.cssName(), "align-items " + c[0]);
        }
        StyleFacts auto = facts(CssProperty.ALIGN_SELF, "auto");
        assertTrue(auto.alignSelfAuto);
        assertEquals("stretch", auto.alignSelf.cssName());
        StyleFacts end = facts(CssProperty.ALIGN_SELF, "end");
        assertFalse(end.alignSelfAuto);
        assertEquals("end", end.alignSelf.cssName());
        assertEquals("left", StyleFacts.flexAlignment(Alignment.LEGACY__LEFT).cssName()); // legacy の付いた位置は位置そのもの（M8-4 ②）
        for (Alignment a : Alignment.values()) {
            Alignment folded = StyleFacts.flexAlignment(a);
            assertEquals(folded, StyleFacts.flexAlignment(folded), a.name() + " は二度畳んでも変わらない");
        }
    }

    @Test
    void cssNameIsTheLowercasedHyphenatedConstantName() {
        for (CssKeywords.FlexDirection d : CssKeywords.FlexDirection.values()) {
            assertEquals(d.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'), d.cssName());
        }
        for (Alignment a : Alignment.values()) {
            String hyphenated = a.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
            // first baseline・last baseline（CSS Box Alignment 3 §9.3。M7-2a）と legacy left など（§6.3。M8-4 ②）は 2 語の値
            assertEquals(a == Alignment.FIRST_BASELINE || a == Alignment.LAST_BASELINE || a.name().startsWith("LEGACY__")
                    ? hyphenated.replace("--", " ").replace('-', ' ') : hyphenated, a.cssName());
            assertEquals(a, CssKeywords.parse(Alignment.class, a.cssName()), "書き方から読み戻せる");
        }
    }

    @Test
    void intrinsicWidthKeywordsAndFitContentArgument() {
        Object[][] cases = {
                {"min-content", StyleFacts.IW_MIN_CONTENT, null},
                {"MAX-Content", StyleFacts.IW_MAX_CONTENT, null},
                {"fit-content", StyleFacts.IW_FIT_CONTENT, null},
                {"fit-content( 120PX )", StyleFacts.IW_FIT_CONTENT_FN, "120px"},
                {"fit-content(50%)", StyleFacts.IW_FIT_CONTENT_FN, "50%"},
                {"fit-content(10px", StyleFacts.IW_FIT_CONTENT_FN, null},
                {"auto", StyleFacts.IW_NONE, null},
                {"100px", StyleFacts.IW_NONE, null},
                {"50%", StyleFacts.IW_NONE, null},
        };
        for (Object[] c : cases) {
            StyleFacts f = facts(CssProperty.WIDTH, (String) c[0]);
            assertEquals((byte) c[1], f.intrinsicWidthKind, (String) c[0]);
            assertEquals(c[2], f.fitContentArg, (String) c[0]);
        }
    }

    @Test
    void styleFactsKeepsNoStringPercentScan() throws Exception {
        String src = java.nio.file.Files.readString(java.nio.file.Path.of(
                "core/src/main/java/io/github/bulixengine/core/css/StyleFacts.java"));
        assertFalse(src.contains("noPercent"), "StyleFacts が % の文字列検索を復活させている");
    }
}
