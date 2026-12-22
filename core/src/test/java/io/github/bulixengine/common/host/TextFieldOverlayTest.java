package io.github.bulixengine.common.host;

import io.github.bulixengine.common.input.TextEditing;
import io.github.bulixengine.common.input.TextFieldOverlay;
import io.github.bulixengine.common.view.TestItem;
import io.github.bulixengine.core.text.font.OutlineFontFace;
import io.github.bulixengine.core.text.font.SystemFonts;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.scene.DrawOps;
import io.github.bulixengine.core.paint.scene.SceneLocation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * テキスト欄の編集の見た目（{@link TextFieldOverlay}）。スタンドアロンのビューと MOD の画面が共有する計算で、
 * キャレットは描画（欄の左上 + {@link TextFieldOverlay#PAD}）と同じ書体の字の境目に置かれ、点からの位置の逆算と一致する。
 */
class TextFieldOverlayTest {

    /** 欄の要素（id {@code fld}）のシーン上の位置（M3b-4.30b から欄の位置はシーンから引く）。 */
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

    private static DrawOps build(String key, SceneLocation el, OutlineFontFace face, String text, boolean multiline, TextEditing.State st) {
        OverlayOps out = new OverlayOps();
        TextFieldOverlay.build(out, key, el, face, text, multiline, st);
        return out.build();
    }

    @Test
    void caretSitsOnTheGlyphBoundaryTheCoreDrawsAt() {
        SceneLocation el = field("<body style='margin:0'><input id=fld value='hello' style='width:200px;height:30px;font-size:16px'></body>");
        OutlineFontFace face = faceOrSkip(el);
        TextEditing.State st = new TextEditing.State(3);
        DrawOps out = build("f", el, face, "hello", false, st);
        TestItem caret = part(out, "_caret");
        assertNotNull(caret);
        float expected = (el.x() + el.bL()) + TextFieldOverlay.PAD + face.positions("hello", TextFieldOverlay.style(el))[3];
        assertEquals(Math.round(expected), caret.x(), "キャレットが 3 文字目の境目に無い");
        assertEquals("f_caret", caret.id(), "重ね描きは節を持たず、ID を綴った文字列の鍵だけを持つ（M3b-4.30e）");
        org.junit.jupiter.api.Assertions.assertArrayEquals(new float[]{caret.x(), caret.y(), caret.width(), caret.height()},
                io.github.bulixengine.core.paint.OverlayOps.boundsOf(out, "f_caret"), 0.5f, "ホストは ID でキャレットを引く");
        // 点からの逆算はキャレットの位置へ戻る
        assertEquals(3, TextFieldOverlay.caretAt(el, face, "hello", false, expected, (el.y() + el.bT()) + 5));
        assertEquals(0, TextFieldOverlay.caretAt(el, face, "hello", false, (el.x() + el.bL()) - 50, (el.y() + el.bT()) + 5));
        assertEquals(5, TextFieldOverlay.caretAt(el, face, "hello", false, (el.x() + el.bL()) + 1000, (el.y() + el.bT()) + 5));
    }

    @Test
    void selectionSpansRowsOfATextareaAndTheCaretFollowsTheRow() {
        SceneLocation el = field("<body style='margin:0'><textarea id=fld style='width:200px;height:80px;font-size:16px'>ab\ncd</textarea></body>");
        OutlineFontFace face = faceOrSkip(el);
        String text = "ab\ncd";
        TextEditing.State st = new TextEditing.State(4); // 2 行目の "c" の後
        st.select(1, st.caret());                                   // 1 行目の "a" の後から選択
        DrawOps out = build("t", el, face, text, true, st);
        TestItem sel0 = part(out, "_sel0"), sel1 = part(out, "_sel1"), caret = part(out, "_caret");
        assertNotNull(sel0, "1 行目の選択が無い");
        assertNotNull(sel1, "2 行目の選択が無い");
        assertNotNull(caret);
        assertTrue(sel1.y() > sel0.y(), "2 行目の選択が 1 行目より下に無い");
        assertEquals(sel1.y(), caret.y(), "キャレットが 2 行目に無い");
        // 2 行目の中の点は 2 行目の添字（3 以上）になる
        int at = TextFieldOverlay.caretAt(el, face, text, true, (el.x() + el.bL()) + 1000, sel1.y() + 2);
        assertEquals(text.length(), at);
    }

    @Test
    void compositionDrawsThePreeditTextAndPutsTheCaretInsideIt() {
        SceneLocation el = field("<body style='margin:0'><input id=fld value='ab' style='width:200px;height:30px;font-size:16px'></body>");
        OutlineFontFace face = faceOrSkip(el);
        TextEditing.State st = new TextEditing.State(2);
        st.startComposition();
        st.updateComposition("xyz", 1);
        DrawOps out = build("f", el, face, "ab", false, st);
        TestItem pre = part(out, "_ime_txt"), caret = part(out, "_caret");
        assertNotNull(pre);
        assertEquals("xyz", pre.text());
        assertTrue(caret.x() > pre.x() && caret.x() < pre.x() + pre.width(), "キャレットが未確定文字の中に無い");
    }
}
