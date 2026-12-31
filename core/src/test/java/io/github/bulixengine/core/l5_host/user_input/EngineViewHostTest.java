package io.github.bulixengine.core.l5_host.user_input;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.InvalidationLevel;
import io.github.bulixengine.core.l5_host.live_view.ViewHost;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-247A: ホストはビュー（{@link EngineView}）を継がずに持ち、事情を {@link ViewHost} で渡す。ビューから分けた役割の部品（フレームの予約
 * {@code FrameRequests}・DOM を書く口 {@code DomEdits}・3D のワールド {@code Scene3DWorlds}・スクロールの入力 {@link ScrollInput}）が、ビューを
 * 通して以前と同じに動くことを確かめる。
 */
class EngineViewHostTest {
    private static final String HTML = "<html><body style='margin:0'>"
            + "<div id='a' style='width:100px;height:40px'>a</div>"
            + "<button id='b' style='width:80px;height:24px'>b</button>"
            + "<div id='box' style='width:120px;height:60px;overflow:auto'><div style='height:400px'>tall</div></div>"
            + "<viewport-3d id='s3' style='width:64px;height:64px'></viewport-3d>"
            + "</body></html>";

    /** 呼ばれたフックを順に記録するホスト。 */
    private static final class RecordingHost implements ViewHost {
        final List<String> calls = new ArrayList<>();
        EngineView view;
        int fontLookups;
        long now = -1;
        boolean sceneWhenAttached = true;

        @Override public void invalidated() { calls.add("invalidated"); }

        @Override
        public void documentAttached(Document document) {
            calls.add("attached");
            assertSame(document, view.document(), "文書を結んでから知らせる");
            sceneWhenAttached = view.scene() != null;
        }

        @Override
        public FontResolver fontResolver() {
            fontLookups++;
            return FontResolver.FALLBACK;
        }

        @Override
        public double nowMs(Clock clock) {
            return now >= 0 ? now : clock.millis();
        }

        @Override public void closed() { calls.add("closed"); }

        List<String> withoutInvalidated() {
            return calls.stream().filter(c -> !c.equals("invalidated")).toList();
        }
    }

    private static EngineView view(RecordingHost host) {
        EngineView v = new EngineView("host-test", host);
        host.view = v;
        v.loadLocalHtml(HTML, 320, 240);
        return v;
    }

    @Test
    void installingADocumentDropsTheOldStateAttachesThenBuildsTheFirstFrame() {
        RecordingHost host = new RecordingHost();
        try (EngineView v = view(host)) {
            assertEquals(List.of("closed", "attached"), host.withoutInvalidated(),
                    "前の文書を捨て、結んで知らせてから組む（宣言の束縛とテンプレート変数は BX-365D で MOD へ移した）");
            assertFalse(host.sceneWhenAttached, "知らせは最初のフレームを組む前");
            assertNotNull(v.scene(), "最初のフレームを組んだ");
            assertTrue(host.fontLookups > 0, "文字の測定はホストのフォントで");

            host.calls.clear();
            v.renderFrame(null, null, 0L);
            v.committedFrame();
            assertEquals(List.of(), host.calls, "フレームの値を読むだけではホストの論理を走らせない（BX-248A。準備はホストが先に済ませる）");
        }
        assertTrue(host.calls.contains("closed"), "閉じたらホストへ知らせる");
    }

    @Test
    void requestsReachTheHostAndResizeIsCoalescedIntoOneFrame() {
        RecordingHost host = new RecordingHost();
        try (EngineView v = view(host)) {
            v.clock(new Clock.Manual()); // 直前のレイアウトの記録を捨て、間引かない
            v.flushInvalidation();
            host.calls.clear();
            v.requestResize(320, 240);
            assertTrue(host.calls.isEmpty(), "今と同じ大きさで予約も無ければ何もしない");

            v.requestResize(400, 240);
            v.requestResize(500, 300);
            assertEquals(List.of("invalidated", "invalidated"), host.calls);
            assertEquals(320, v.rootW(), "予約だけでは組み直さない");
            v.flushInvalidation();
            assertEquals(500, v.rootW(), "最後の大きさを 1 回で反映する");
            assertEquals(300, v.rootH());
            long idle = v.idleFrames();
            v.flushInvalidation();
            assertEquals(idle + 1, v.idleFrames(), "反映した後は静止フレーム（予約が残らない）");

            v.recomputeLayout(200, 100);
            v.requestResize(200, 100);
            assertEquals(idle + 1, v.idleFrames());
            v.flushInvalidation();
            assertEquals(idle + 2, v.idleFrames(), "即座に反映した大きさと同じ予約は無いのと同じ");
        }
    }

    @Test
    void animationTimeComesFromTheHost() {
        RecordingHost host = new RecordingHost();
        host.now = 12_345L;
        try (EngineView v = view(host)) {
            assertEquals(12_345L, v.nowMs(), "時間をホストが握るときはその時刻");
            host.now = -1;
            Clock.Manual clock = new Clock.Manual();
            clock.advanceMillis(77);
            v.clock(clock);
            assertEquals(77L, v.nowMs(), "握っていなければビューの時計");
        }
    }

    @Test
    void domEditsWriteInteractionStateByIdAndRequestRestyle() {
        try (EngineView v = view(new RecordingHost())) {
            v.flushInvalidation();
            v.edits().hover(v.findNode("a"));
            assertEquals("a", v.interactionState().hoveredNode().getId());
            assertEquals(InvalidationLevel.RESTYLE, v.invalidationLevel());
            v.edits().press(v.findNode("b"));
            assertEquals("b", v.activePressedId());
            v.edits().focus(v.findNode("b"), true);
            assertEquals("b", v.focusedId());
            v.edits().hover(null);
            assertNull(v.interactionState().hoveredNode(), "空の ID で外す");

            NodeBuild.putAttribute(v.findNode("a"), "inert", "");
            v.interactionState().invalidateAll();
            v.flushInvalidation();
            v.edits().hover(v.findNode("a"));
            assertNull(v.interactionState().hoveredNode(), "inert の要素はホバーにならない");

            v.findNode("a").setStyleProperty("width", "150px");
            v.flushInvalidation();
            assertEquals(150f, v.locate("a").w(), 0.5f, "インライン style の書き込みは次のフレームに出る");
        }
    }

    @Test
    void scrollInputMovesTheContainerUnderThePointer() {
        try (EngineView v = view(new RecordingHost())) {
            HtmlNode box = v.findNode("box");
            var loc = v.locate(box);
            ScrollInput scrolling = new UiInput(v).scrolling();
            assertTrue(scrolling.wheel(loc.x() + 10, loc.y() + 10, 0, -1));
            assertTrue(v.scrollState().getScrollY(box) > 0f);
            assertEquals(InvalidationLevel.REPOSITION, v.invalidationLevel());
            assertFalse(scrolling.wheel(300, 230, 0, -1), "スクロールする箱の外");
            v.flushInvalidation();
            assertTrue(scrolling.drag(box, ScrollInput.SB_V_THUMB, loc.x() + 110, loc.y() + loc.h()));
            assertEquals(400f - loc.h(), v.scrollState().getScrollY(box), 2f, "つまみを溝の下端へ引くと末尾まで");
        }
    }

    @Test
    void scene3dWorldsBelongToTheViewAndAreDroppedWithTheDocument() {
        try (EngineView v = view(new RecordingHost())) {
            var window = v.scene3d().viewport(v.findNode("s3"));
            assertSame(window, v.scene3d().viewport(v.findNode("s3")), "同じ要素はいつも同じ窓");
            assertNull(window.state().world(), "窓は世界を作らない");
            assertNull(v.scene3d().viewport(v.findNode("missing")));
            assertNull(v.scene3d().viewport(v.findNode("box")), "窓の要素でない");
            var world = v.scene3d().createWorld();
            v.scene3d().show(window, world);
            assertSame(world, window.state().world());
            v.close();
            assertNull(window.state().world(), "文書を捨てると世界も捨てる");
            assertTrue(world.isClosed());
        }
    }
}
