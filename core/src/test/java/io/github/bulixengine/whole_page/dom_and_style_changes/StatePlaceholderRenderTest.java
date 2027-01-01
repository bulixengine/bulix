package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.UiStateStore;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状態の値で解いた {@code {{key}}} は描いた文字まで届く（DOM だけでなく）。以前は解いた文字を節の欄へ直に書き、
 * 変更の台帳に載らなかったので、描いた後に値が入った・変わった文字は組み直されず、字句 {@code {{key}}} のまま描かれ続けた（BX-368 の実機の操作の  E-3:
 * 文書を読み込んで描いた後に状態が届くテンプレートの画面。{@code data-bind} は台帳に載る口で書くので写っていた）。
 */
class StatePlaceholderRenderTest {
    private static final String HTML = "<style>html,body{margin:0;font:20px/30px monospace}</style>"
            + "<p>clicks: <span id=c>{{clicks}}</span></p><p id=s data-bind=status>-</p>";

    private static List<String> texts(StandaloneHost v) {
        return TestItems.of(v.ui()).stream().map(TestItem::text).filter(t -> t != null && !t.isBlank()).toList();
    }

    @Test
    void aValueThatArrivesAfterTheFirstFrameIsDrawn() {
        try (StandaloneHost v = new StandaloneHost(HTML, 400, 200, FontResolver.FALLBACK)) {
            v.ui().flushInvalidation();
            assertTrue(texts(v).contains("{{clicks}}"), "値が無い間は字句のまま: " + texts(v));
            UiStateStore store = new UiStateStore("t", v::ui);
            store.set("clicks", 7).set("status", "idle");
            store.syncToDom();
            v.ui().flushInvalidation();
            assertTrue(texts(v).contains("7"), "届いた値を描く: " + texts(v));
            assertTrue(texts(v).contains("idle"), "data-bind も描く: " + texts(v));
            assertNull(FrameOracle.firstDifference(v));

            store.set("clicks", 12345);
            store.syncToDom();
            v.ui().flushInvalidation();
            assertTrue(texts(v).contains("12345"), "変わった値を描く: " + texts(v));
            assertNull(FrameOracle.firstDifference(v));
        }
    }
}
