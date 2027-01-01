package io.github.bulixengine.core.l5_host.user_input.text_editing.form_field_editing;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.InvalidationLevel;
import io.github.bulixengine.test_support.page_samples.TestItems;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 利用者が欄に入れた値（{@link FieldInput#write}・{@link io.github.bulixengine.core.l5_host.live_view.node_geometry.DomEdits#value}）は DOM へだけ書き、描画はシーンから作り直す（BX-224 で表示項目の列への書き戻し〔出力のその場書き換え〕を削除した）。
 *
 * <ul>
 *   <li>値を書くと再描画を予約し、次のフレームの欄の文字・プレースホルダ・range の位置・select の表示が新しい値になる。値はシーンの写しにも入る。</li>
 *   <li>書くまで列は前のまま（書き換えない）。同じ値なら何も予約しない。</li>
 * </ul>
 */
class LocalInputValueTest {
    private static final String HTML = "<html><body style='margin:0'>"
            + "<input id='t' placeholder='name' style='width:120px'>"
            + "<input id='r' type='range' min='0' max='10' value='2' style='width:100px'>"
            + "<select id='s'><option value='a'>Alpha</option><option value='b'>Beta</option></select>"
            + "<textarea id='ta'>old</textarea>"
            + "</body></html>";

    private static EngineView view() {
        EngineView v = new EngineView("local-input");
        v.loadLocalHtml(HTML, 320, 200);
        return v;
    }

    private static List<String> texts(EngineView v) {
        return TestItems.of(v).stream().map(TestItem::text).filter(java.util.Objects::nonNull).toList();
    }

    private static TestItem item(EngineView v, String id) {
        for (TestItem it : TestItems.of(v)) if (id.equals(it.id())) return it;
        return null;
    }

    @Test
    void typedValuesGoThroughTheDomAndTheNextFrame() {
        try (EngineView v = view()) {
            assertEquals("", item(v, "t_input").text());
            assertEquals("name", item(v, "t_ph").text(), "値が空ならプレースホルダを描く");
            new FieldInput(v).write(v.findNode("t"), "hello");
            assertEquals("", item(v, "t_input").text(), "列は書き換えない（出力のその場書き換えをしない。次のフレームまで前のシーン）");
            assertNotEquals(InvalidationLevel.NONE, v.invalidationLevel(), "値の変化は再描画を予約する");
            v.flushInvalidation();
            assertEquals("hello", item(v, "t_input").text(), "次のフレームの欄の文字は DOM の値");
            assertEquals("", item(v, "t_ph").text(), "値があればプレースホルダは描かない");
            assertEquals("hello", v.locate("t").values().attr("value"), "シーンの写しにも値が入る");

            v.edits().value(v.findNode("t"), "hello");
            assertEquals(InvalidationLevel.NONE, v.invalidationLevel(), "同じ値なら何も予約しない");
        }
    }

    @Test
    void rangeSelectAndTextareaValuesAreRenderedFromTheDomValue() {
        try (EngineView v = view()) {
            var rangeBefore = item(v, "r_input").figure();
            v.edits().value(v.findNode("r"), "7");
            v.flushInvalidation();
            TestItem range = item(v, "r_input");
            var rangeAfter = range.figure();
            assertNotEquals(rangeBefore, rangeAfter, "つまみの位置が変わる");
            // range の描画の値は新しい値: つまみ（最後の図形）の中心は 8px + 0.7 × (幅 − 16px)
            float w = range.width(), h = range.height();
            int thumb = rangeAfter.size() - 1;
            assertEquals(8f + 0.7f * (w - 16f), (rangeAfter.len(thumb, 0, w, h) + rangeAfter.len(thumb, 2, w, h)) / 2f, 1e-3f);

            v.edits().value(v.findNode("s"), "b");
            v.flushInvalidation();
            assertTrue(item(v, "s_select").text().startsWith("Beta"), "select の表示は値の選択肢の文字: " + item(v, "s_select").text());

            assertTrue(texts(v).contains("old"), "" + texts(v));
            v.edits().value(v.findNode("ta"), "new\ntext");
            v.flushInvalidation();
            assertTrue(texts(v).containsAll(List.of("new", "text")) && !texts(v).contains("old"), "textarea は値が中身より先: " + texts(v));
        }
    }
}
