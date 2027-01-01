package io.github.bulixengine.core.l4_paint.box_painting.border_and_background;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestBoxes;

import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 表示リスト作りは、スタイルだけで決まる解析結果（animation・background の層・角丸・on* ）を算出スタイルごとに覚える。
 * 覚えた結果を使っても、毎回解いたときと同じ表示リストになることを確かめる。
 */
class StyleMemoTest {
    private static final String HTML = "<html><head><style>"
            + "@keyframes pulse { 0% { opacity: .2; transform: scale(.5); } 100% { opacity: 1; transform: scale(1); } }"
            + ".a { width: 80px; height: 40px; animation: pulse 2s ease-in-out infinite; }"
            + ".b { width: 120px; height: 60px; border-radius: 10px 20px 30px 40px / 5px 6px 7px 8px;"
            + "     background: linear-gradient(red, blue), radial-gradient(circle, #fff, #000); background-size: 50% 50%, auto; }"
            + ".c { width: 50px; height: 50px; border-radius: 50%; background: #3b82f6; box-shadow: 0 4px 8px rgba(0,0,0,.4); }"
            + "</style></head><body>"
            + "<div class='a'>anim</div><div class='b'>layers</div><div class='c'></div>"
            + "<div class='a' style='animation-delay:-1s'>again</div></body></html>";

    @Test
    void repeatedBuildsOfTheSameLayoutAreIdentical() {
        var doc = DocumentLoader.parseDocument(HTML, "", 400, 300);
        var scroll = new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState();
        var root = TestBoxes.root(FrameRender.document(doc, 400, 300, java.util.Map.of(), scroll,
                io.github.bulixengine.core.l1_base.text.font.SystemFonts.system(), new io.github.bulixengine.core.l2_document.dom.InteractionState()).scene());
        List<TestItem> first = TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 400, 300, java.util.Map.of(), scroll, io.github.bulixengine.core.l1_base.text.font.SystemFonts.system(), new io.github.bulixengine.core.l2_document.dom.InteractionState()));
        List<TestItem> second = TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 400, 300, java.util.Map.of(), scroll, io.github.bulixengine.core.l1_base.text.font.SystemFonts.system(), new io.github.bulixengine.core.l2_document.dom.InteractionState())); // メモを使う
        assertFalse(first.isEmpty());
        assertEquals(first, second);
        assertTrue(first.stream().anyMatch(i -> !i.animDef().isEmpty()), "animation が項目に載る");
    }

    @Test
    void memoizedListEqualsAFreshParse() {
        List<TestItem> warm = TestItems.displayList(HTML, 400, 300);
        TestItems.displayList(HTML, 400, 300); // 別の文書（別のスタイル）でも結果は同じ
        List<TestItem> again = TestItems.displayList(HTML, 400, 300);
        assertEquals(warm, again);
    }

    @Test
    void returnedCollectionsCanBeMutatedWithoutPoisoningTheMemo() {
        var doc = DocumentLoader.parseDocument(HTML, "", 400, 300);
        var scroll = new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState();
        var root = TestBoxes.root(FrameRender.document(doc, 400, 300, java.util.Map.of(), scroll,
                io.github.bulixengine.core.l1_base.text.font.SystemFonts.system(), new io.github.bulixengine.core.l2_document.dom.InteractionState()).scene());
        var b = find(root, "b");
        var layers = BoxDecorations.layers(b.style());
        int size = layers.size();
        assertEquals(2, size);
        layers.clear();
        assertEquals(size, BoxDecorations.layers(b.style()).size(), "写しを返すので書き換えても覚えた値は変わらない");

        float[] radii = io.github.bulixengine.core.l2_document.css.style_derivation.CornerRadii.shared(b.style(), 120, 60);
        float first = radii[0];
        radii[0] = -99f;
        assertEquals(first, io.github.bulixengine.core.l2_document.css.style_derivation.CornerRadii.shared(b.style(), 120, 60)[0], 0f);
        // 大きさが変われば別の解（パーセント値）
        float[] other = io.github.bulixengine.core.l2_document.css.style_derivation.CornerRadii.shared(find(root, "c").style(), 50, 50);
        float[] bigger = io.github.bulixengine.core.l2_document.css.style_derivation.CornerRadii.shared(find(root, "c").style(), 100, 100);
        assertNotEquals(other[0], bigger[0], "50% は箱の大きさに追従する");
    }

    private static TestBoxes.Box find(TestBoxes.Box box, String cls) {
        if (box.node != null && cls.equals(box.node.getAttribute("class"))) return box;
        for (var child : io.github.bulixengine.test_support.page_samples.TestBoxes.elements(box)) {
            var hit = find(child, cls);
            if (hit != null) return hit;
        }
        return null;
    }
}
