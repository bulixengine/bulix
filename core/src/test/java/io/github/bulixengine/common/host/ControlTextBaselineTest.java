package io.github.bulixengine.common.host;

import io.github.bulixengine.common.view.TestItem;
import io.github.bulixengine.common.input.TextEditing;
import io.github.bulixengine.common.input.TextFieldOverlay;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.paint.model.TextProps;
import io.github.bulixengine.core.paint.model.TextBlock;
import io.github.bulixengine.core.paint.scene.DrawOps;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.text.font.OutlineFontFace;
import io.github.bulixengine.core.text.font.SystemFonts;
import io.github.bulixengine.core.text.model.FontFace;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.core.text.model.FontStyle;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * フォームの部品の文字のベースラインはレイアウトが断片に記録した 1 つの値で、行に揃える位置・描く文字の位置・編集の重ね描き（キャレット）が
 * 同じ値を読む（M8-8 ⑤・§1.5 ⑩）。以前は描画（{@code TextRaster}・MOD の描き手）と重ね描きが書体の ascent・descent から箱の中央を
 * 求め直し、レイアウトは部品のベースラインを持たず（下の余白の端で揃えた）、行の文字と部品の文字の高さがずれた。
 */
class ControlTextBaselineTest {

    private static final String HTML = "<html><body style='margin:0;font:16px sans-serif'>"
            + "<div>ab <input id=fld value='xy' style='font:16px sans-serif'> <select id=sel><option>pick</option></select> cd</div>"
            + "<textarea id=ta style='font:14px monospace;line-height:20px'>one\ntwo</textarea>"
            + "</body></html>";

    private static StandaloneHost host() {
        Assumptions.assumeTrue(SystemFonts.system().resolve(null) instanceof OutlineFontFace, "no system fonts");
        return new StandaloneHost(HTML, 500, 300, SystemFonts.system());
    }

    /** 部品の欄の項目（描画 ID {@code id}）。欄の文字は矩形の項目で、並べ方 {@code block} を持つ（M9-3C ②）。 */
    private static TestItem item(List<TestItem> items, String id, TextBlock block) {
        TestItem it = items.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow(() -> new AssertionError(id + " の項目が無い"));
        assertEquals(ElementType.RECT, it.type(), id);
        assertEquals(block, TextProps.blockOf(it.textProps()), id + " の文字の並べ方");
        return it;
    }

    @Test
    void controlTextSitsOnTheLineBaselineAndIsDrawnAtTheRecordedPosition() {
        try (StandaloneHost v = host()) {
            List<TestItem> items = TestItems.of(v);
            TestItem ab = items.stream().filter(i -> i.type() == ElementType.TEXT && i.text() != null && i.text().contains("ab"))
                    .findFirst().orElseThrow();
            float lineBaseline = ab.y() + ab.baseline();
            for (String id : new String[]{"fld", "sel"}) {
                SceneLocation loc = v.ui().locate(v.root().getNodeById(id));
                float tb = loc.textBaseline();
                assertFalse(Float.isNaN(tb), id + " の断片に文字のベースラインが無い");
                // 行に揃える位置: 部品の文字のベースラインが行のベースラインに乗る（以前は部品の下の余白の端）
                assertEquals(lineBaseline, loc.y() + tb, 0.51f, id + " の文字のベースラインが行と揃わない");
                // 描く位置: 部品の項目（層の border-box の座標）は記録した値を自分の上端からのベースラインとして持つ
                TestItem it = item(items, id.equals("fld") ? "fld_input" : "sel_select", TextBlock.FIELD);
                assertEquals(tb, it.y() + it.baseline(), 0.01f, id + " の項目のベースラインが記録と違う");
            }
        }
    }

    /**
     * 行の並びの select（{@code multiple}・{@code size} が 2 以上）はスクロールコンテナで文字のベースラインを持たず、行では下の余白の端で揃う
     * （Chrome と同じ。WPT css-flexbox/select-element-multiple・css-overflow/select-size-overflow-001 の参照）。
     */
    @Test
    void listboxSelectsHaveNoTextBaseline() {
        Assumptions.assumeTrue(SystemFonts.system().resolve(null) instanceof OutlineFontFace, "no system fonts");
        String html = "<html><body style='margin:0'><div><select id=m multiple><option>a</option></select>"
                + "<select id=s size=3><option>a</option></select><select id=d size=1><option>a</option></select></div></body></html>";
        try (StandaloneHost v = new StandaloneHost(html, 500, 300, SystemFonts.system())) {
            assertTrue(Float.isNaN(v.ui().locate(v.root().getNodeById("m")).textBaseline()), "multiple の select");
            assertTrue(Float.isNaN(v.ui().locate(v.root().getNodeById("s")).textBaseline()), "size=3 の select");
            assertFalse(Float.isNaN(v.ui().locate(v.root().getNodeById("d")).textBaseline()), "size=1 の select はドロップダウン");
        }
    }

    @Test
    void textareaFirstLineIsRecordedAndItsLinesStepByTheLineHeight() {
        try (StandaloneHost v = host()) {
            SceneLocation loc = v.ui().locate(v.root().getNodeById("ta"));
            float tb = loc.textBaseline();
            assertFalse(Float.isNaN(tb), "textarea の断片に最初の行のベースラインが無い");
            // 内容ボックスの上端（枠線 1 + パディング 2）から、20px の行の並びのベースライン
            float contentTop = loc.bT() + loc.pT();
            assertTrue(tb > contentTop && tb < contentTop + 20f, "最初の行のベースライン " + tb + " が最初の行の中に無い");
            TestItem ta = item(TestItems.of(v), "ta_textarea", TextBlock.LINES);
            assertEquals(tb, ta.y() + ta.baseline(), 0.01f, "textarea の項目（層の border-box の座標）のベースラインが記録と違う");
        }
    }

    @Test
    void caretOfTheEditingOverlayStandsOnTheRecordedBaseline() {
        try (StandaloneHost v = host()) {
            SceneLocation loc = v.ui().locate(v.root().getNodeById("fld"));
            OutlineFontFace face = TextFieldOverlay.face(SystemFonts.system(), loc);
            OverlayOps out = new OverlayOps();
            TextFieldOverlay.build(out, "f", loc, face, "xy", false, new TextEditing.State(1));
            DrawOps ops = out.build();
            TestItem caret = TestItems.of(ops).stream().filter(i -> i.id().endsWith("_caret")).findFirst().orElseThrow();
            float glyphTop = loc.y() + loc.textBaseline() - face.ascent(TextFieldOverlay.style(loc));
            assertEquals(Math.round(glyphTop), caret.y(), "キャレットの上端が描いた字の上端と違う");
        }
    }

    @Test
    void fontsWithoutVerticalMetricsCenterTheGlyphBoxInTheVerticalAdvance() {
        FontFace face = FontResolver.FALLBACK.resolve(null);
        FontStyle fs = new FontStyle(16f, false, false, 0f, 400, true);
        float origin = face.verticalOrigin("あ", fs);
        assertFalse(Float.isNaN(origin), "縦の原点は書体が決める（描画は求め直さない）");
        assertEquals((face.verticalAdvance("あ", fs) + face.ascent(fs) - face.descent(fs)) / 2f, origin, 1e-4f);
    }
}
