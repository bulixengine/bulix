package io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.TextEditing;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.TextFieldOverlay;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l1_base.text.font.OutlineFontFace;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * テキスト欄の編集の見た目（{@link TextFieldOverlay}）。スタンドアロンのビューと MOD の画面が共有する計算で、
 * キャレットは描画（欄の左上 + {@link TextFieldOverlay#PAD}）と同じ書体の字の境目に置かれ、点からの位置の逆算と一致する。
 */
class TextFieldOverlayTest {

    /** 欄の要素（id {@code fld}）のシーン上の位置（BX-209B から欄の位置はシーンから引く）。 */
    private static SceneLocation field(String html) {
        StandaloneHost v = new StandaloneHost(html, 300, 150, SystemFonts.system());
        SceneLocation loc = v.ui().locate(v.root().getNodeById("fld"));
        if (loc == null) throw new AssertionError("欄の要素が無い");
        return loc;
    }

    private static OutlineFontFace faceOrSkip(SceneLocation el) {
        OutlineFontFace face = TextFieldOverlay.face(SystemFonts.system(), el);
        Assumptions.assumeTrue(face != null, "no system fonts");
        return face;
    }

    private static TestItem part(DrawOps ops, String part) {
        return TestItems.of(ops).stream().filter(it -> it.id().endsWith(part)).findFirst().orElse(null);
    }

    private static DrawOps build(String key, SceneLocation el, OutlineFontFace face, String text, TextEditing.State st) {
        OverlayOps out = new OverlayOps();
        TextFieldOverlay.build(out, key, el, face, text, st);
        return out.build();
    }

    @Test
    void caretSitsOnTheGlyphBoundaryTheCoreDrawsAt() {
        SceneLocation el = field("<body style='margin:0'><input id=fld value='hello' style='width:200px;height:30px;font-size:16px'></body>");
        OutlineFontFace face = faceOrSkip(el);
        TextEditing.State st = new TextEditing.State(3);
        DrawOps out = build("f", el, face, "hello", st);
        TestItem caret = part(out, "_caret");
        assertNotNull(caret);
        float expected = (el.x() + el.bL()) + TextFieldOverlay.PAD + face.positions("hello", TextFieldOverlay.style(el))[3];
        assertEquals(Math.round(expected), caret.x(), "キャレットが 3 文字目の境目に無い");
        assertEquals("f_caret", caret.id(), "重ね描きは節を持たず、ID を綴った文字列の鍵だけを持つ（BX-209E）");
        org.junit.jupiter.api.Assertions.assertArrayEquals(new float[]{caret.x(), caret.y(), caret.width(), caret.height()},
                io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps.boundsOf(out, "f_caret"), 0.5f, "ホストは ID でキャレットを引く");
        // 点からの逆算はキャレットの位置へ戻る
        assertEquals(3, TextFieldOverlay.caretAt(el, face, "hello", expected));
        assertEquals(0, TextFieldOverlay.caretAt(el, face, "hello", (el.x() + el.bL()) - 50));
        assertEquals(5, TextFieldOverlay.caretAt(el, face, "hello", (el.x() + el.bL()) + 1000));
    }

    @Test
    void compositionDrawsThePreeditTextAndPutsTheCaretInsideIt() {
        SceneLocation el = field("<body style='margin:0'><input id=fld value='ab' style='width:200px;height:30px;font-size:16px'></body>");
        OutlineFontFace face = faceOrSkip(el);
        TextEditing.State st = new TextEditing.State(2);
        st.updateComposition("xyz", 1);
        DrawOps out = build("f", el, face, "ab", st);
        TestItem pre = part(out, "_ime_txt"), caret = part(out, "_caret");
        assertNotNull(pre);
        assertEquals("xyz", pre.text());
        assertTrue(caret.x() > pre.x() && caret.x() < pre.x() + pre.width(), "キャレットが未確定文字の中に無い");
    }
}
