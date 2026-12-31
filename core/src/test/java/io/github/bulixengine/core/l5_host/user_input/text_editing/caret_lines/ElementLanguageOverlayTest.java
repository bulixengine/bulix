package io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.TextEditing;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.font.OutlineFontFace;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-361H: テキスト欄の重ね描き（{@link TextFieldOverlay}）と {@code contenteditable}（{@link EditLines}）が
 * 要素の言語を書体解決の鍵に渡し、キャレット位置が言語別字形の送り幅と一致することを検証する。
 */
class ElementLanguageOverlayTest {

    private static final Path LOCL_TTF = Path.of("core/src/test/resources/fonts/shaping/lang-locl-test.ttf");

    private static SystemFonts loclCatalog() {
        return new SystemFonts(List.of(new SystemFonts.Face(
                LOCL_TTF.toAbsolutePath(), 0, Set.of("langlocl test"), "LangLocl Test", 400, false, 5)), Locale.ENGLISH);
    }

    @Test
    @DisplayName("TextFieldOverlay と EditLines が (family, language) で同じ書体を引き、キャレットが一致する")
    void overlayAndContentEditableCaretUseElementLanguage() {
        SystemFonts real = loclCatalog();
        List<String> keys = new CopyOnWriteArrayList<>();
        FontResolver spy = new FontResolver() {
            @Override public FontFace resolve(String fontFamily) {
                keys.add(fontFamily + "|<no-arg>");
                return real.resolve(fontFamily);
            }
            @Override public FontFace resolve(String fontFamily, String language) {
                keys.add(fontFamily + "|" + language);
                return real.resolve(fontFamily, language);
            }
        };

        String html = "<!doctype html><html><body style='margin:0'>"
                + "<input id='ja' lang='ja' value='漢' style=\"font-family:'LangLocl Test';font-size:100px;width:200px;height:120px;border:0;padding:0\">"
                + "<input id='sc' lang='zh-Hans' value='漢' style=\"font-family:'LangLocl Test';font-size:100px;width:200px;height:120px;border:0;padding:0\">"
                + "<div id='ce' contenteditable='true' lang='zh-Hans' style=\"font-family:'LangLocl Test';font-size:100px;line-height:110px\">漢</div>"
                + "</body></html>";

        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(400, 400, 1f).clearColor(0xFFFFFFFF).fonts(spy);
             StandaloneHost host = new StandaloneHost(html, 400, 400, spy)) {
            host.frame(0L, sw, true);

            SceneLocation jaLoc = host.ui().locate("ja");
            SceneLocation scLoc = host.ui().locate("sc");
            keys.clear();
            OutlineFontFace jaFace = TextFieldOverlay.face(spy, jaLoc);
            OutlineFontFace scFace = TextFieldOverlay.face(spy, scLoc);
            assertNotNull(jaFace);
            assertNotNull(scFace);
            assertTrue(keys.contains("'LangLocl Test'|ja"), keys.toString());
            assertTrue(keys.contains("'LangLocl Test'|zh-hans"), keys.toString());

            // キャレット位置（ja の「漢」は 70px、zh-Hans は 90px。IME 未確定文字「漢」も 70px）
            TextEditing.State stJa = new TextEditing.State(0);
            stJa.compositionText = "漢";
            stJa.compositionCursor = 1;
            OverlayOps outJa = new OverlayOps();
            TextFieldOverlay.build(outJa, "ja", jaLoc, jaFace, "漢", stJa);
            DrawOps opsJa = outJa.build();
            float[] caretJa = OverlayOps.boundsOf(opsJa, "ja_caret");
            assertNotNull(caretJa);
            assertEquals(jaLoc.x() + TextFieldOverlay.PAD + 70f, caretJa[0], 1f, "ja IME キャレットは 70px 進む");

            // IME 未確定文字が命令列に入る
            boolean imeHasJa = false;
            for (DrawOps.Cursor c = new DrawOps.Cursor().reset(opsJa); c.next(); ) {
                if ("漢".equals(c.text()) && Math.abs(c.w() - 70f) <= 1f) imeHasJa = true;
            }
            assertTrue(imeHasJa, "IME 未確定文字の幅も ja (70px)");

            OverlayOps outSc = new OverlayOps();
            TextFieldOverlay.build(outSc, "sc", scLoc, scFace, "漢", new TextEditing.State(1));
            float[] caretSc = OverlayOps.boundsOf(outSc.build(), "sc_caret");
            assertNotNull(caretSc);
            assertEquals(scLoc.x() + TextFieldOverlay.PAD + 90f, caretSc[0], 1f, "zh-Hans キャレットは 90px 進む");

            // contenteditable のキャレットも zh-Hans の送り幅（90px）
            HtmlNode ceNode = (HtmlNode) host.document().getElementById("ce");
            float[] ceCaret = new EditLines(host.ui(), EditText.of(host.ui().boxOf(ceNode), null)).caret(new EditLines.Spot(1));
            assertNotNull(ceCaret);
            assertEquals(90f, ceCaret[0], 1f, "contenteditable zh-Hans キャレットは 90px 進む");
        }
    }
}
