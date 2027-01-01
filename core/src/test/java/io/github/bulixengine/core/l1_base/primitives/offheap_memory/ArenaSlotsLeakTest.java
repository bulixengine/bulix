package io.github.bulixengine.core.l1_base.primitives.offheap_memory;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestBoxes;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.util.Map;

/**
 * 文書に対して作り捨てた {@link InteractionState} が、文書の寿命のあいだ残らないこと。
 * 状態の値は節が持ち、持ち主（{@code NodeSlot}）は弱く指す。以前は番号の空間の持ち主表が持ち主を強参照しており、文書に対して再スタイルのたびに
 * {@code new InteractionState()} を渡すと、全節ぶんの状態（算出スタイル）が積み上がってヒープが尽き、再スタイルも遅くなっていた。
 */
class ArenaSlotsLeakTest {

    private static WeakReference<InteractionState> restyleWithThrowawayState(Document doc,
                                                                            TestBoxes.Box root) {
        InteractionState state = new InteractionState();
        FrameRender.document(doc, 800, 600, Map.of(), new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState(),
                io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK, state).scene();
        return new WeakReference<>(state);
    }

    @Test
    void throwawayInteractionStatesAreCollectedWhileTheDocumentLives() throws InterruptedException {
        String html = "<html><head><style>.a{color:#123} .a:hover{color:#456}</style></head><body>"
                + "<div class=a>x</div><div class=a>y</div></body></html>";
        Document doc = DocumentLoader.parseDocument(html, "", 800, 600);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 800, 600, Map.of(), new ScrollState(), FontResolver.FALLBACK,
                new InteractionState()).scene());

        WeakReference<InteractionState> first = restyleWithThrowawayState(doc, root);
        // 以降の状態が最初の状態を押し出さないよう、別の状態を何度か通す
        for (int i = 0; i < 5; i++) restyleWithThrowawayState(doc, root);

        for (int i = 0; i < 50 && first.get() != null; i++) {
            System.gc();
            Thread.sleep(20);
        }
        assertNull(first.get(), "文書が生きていても、手放した InteractionState は回収される");
        assertNotNull(root, "文書側は生きたまま");
    }
}
