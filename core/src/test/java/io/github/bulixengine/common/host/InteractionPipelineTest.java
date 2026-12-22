package io.github.bulixengine.common.host;

import io.github.bulixengine.common.document.Document;
import io.github.bulixengine.common.document.DocumentLoader;
import io.github.bulixengine.common.view.FrameRender;
import io.github.bulixengine.common.view.ScrollState;
import io.github.bulixengine.common.input.SelectController;
import io.github.bulixengine.common.input.SelectPopup;
import io.github.bulixengine.common.view.TestItem;
import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.core.dom.InteractionState;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.EventDispatcher;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeBuild;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.paint.scene.DisplayScene;
import io.github.bulixengine.core.paint.scene.PropertyTrees;
import io.github.bulixengine.core.paint.scene.SceneHit;
import io.github.bulixengine.core.paint.scene.SceneHitTest;
import io.github.bulixengine.core.text.font.SystemFonts;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.core.text.model.TextSelection;
import io.github.bulixengine.web.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 入力・イベント・スクロール・テキスト選択・描画属性の純エンジン単体試験。
 * （M6f-7T で MOD テストから :core へ移設）
 */
public class InteractionPipelineTest {

    @Test
    @DisplayName("F5-1: 子要素クリック時に親コンテナの onclick がバブリングで発火する")
    void testContainerOnclickBubbling() {
        HtmlNode container = HtmlNode.create("div");
        NodeBuild.putAttribute(container, "id", "container");
        NodeBuild.putAttribute(container, "onclick", "parentAction");

        HtmlNode child = HtmlNode.create("span");
        NodeBuild.putAttribute(child, "id", "child");
        NodeBuild.appendChild(container, child);

        List<String> invokedActions = new ArrayList<>();
        MouseEvent clickEvent = CoreEvent.click(10, 10, 0);

        EventDispatcher.dispatchEvent(child, clickEvent, (node, action) -> {
            invokedActions.add(node.getId() + ":" + action);
        }, null);

        assertEquals(1, invokedActions.size());
        assertEquals("container:parentAction", invokedActions.getFirst());
    }

    @Test
    @DisplayName("F5-2: 不透明な前面要素がヒットテストで背後要素を遮蔽し貫通しない")
    void testOpaqueElementOccludesUnderlyingButton() {
        Document doc = DocumentLoader.parseDocument(
                "<html><body style=\"margin:0\">"
                        + "<button id=\"btn\" onclick=\"btnAction\" style=\"position:absolute;left:10px;top:10px;width:100px;height:50px\"></button>"
                        + "<div id=\"modal\" style=\"position:absolute;left:0;top:0;width:200px;height:100px;background:#ffffff\"></div>"
                        + "</body></html>", "", 200, 100);
        DisplayScene scene = FrameRender.document(doc, 200, 100, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene();
        SceneHit hit = SceneHitTest.hitTest(scene, SceneHitTest.Context.of(PropertyTrees.of(null, 200, 100)), 50, 25);
        assertNotNull(hit, "ヒット結果が存在すること");
        assertEquals("modal", hit.baseId(), "前面の不透明要素が背後ボタンを遮蔽すること");
        assertNotEquals("btn", hit.baseId(), "背後のボタンには貫通しないこと");
    }

    @Test
    @DisplayName("F5-2: pointer-events: none が指定された前面要素はヒットテストを透過して背後要素に届く")
    void testPointerEventsNoneAllowsPassThrough() {
        Document doc = DocumentLoader.parseDocument(
                "<html><body style=\"margin:0\">"
                        + "<button id=\"btn\" onclick=\"btnAction\" style=\"position:absolute;left:10px;top:10px;width:100px;height:50px\"></button>"
                        + "<div id=\"overlay\" style=\"position:absolute;left:0;top:0;width:200px;height:100px;background:#ffffff;pointer-events:none\"></div>"
                        + "</body></html>", "", 200, 100);
        DisplayScene scene = FrameRender.document(doc, 200, 100, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene();
        SceneHit hit = SceneHitTest.hitTest(scene, SceneHitTest.Context.of(PropertyTrees.of(null, 200, 100)), 50, 25);
        assertNotNull(hit, "ヒット結果が存在すること");
        assertEquals("btn", hit.baseId(), "pointer-events: none により前面を透過してボタンにヒットすること");
    }

    @Test
    @DisplayName("F5-3: スクロール状態（ScrollState）の更新とクランプの検証")
    void testScrollStateUpdate() {
        ScrollState state = new ScrollState();
        HtmlNode container = HtmlElement.create("div");
        assertEquals(0f, state.getScrollX(container));
        assertEquals(0f, state.getScrollY(container));

        state.setScroll(container, 0, 150);
        assertEquals(150f, state.getScrollY(container));
        assertEquals(0f, state.getScrollX(container));

        state.setScroll(container, 80, 150);
        assertEquals(80f, state.getScrollX(container));
        assertEquals(150f, state.getScrollY(container));

        state.clear();
        assertEquals(0f, state.getScrollX(container));
        assertEquals(0f, state.getScrollY(container));
    }

    @Test
    @DisplayName("F5-4: テキスト選択モデル（TextSelection）のドラッグ選択・全選択・クリア検証")
    void testTextSelectionModel() {
        TextSelection sel = new TextSelection();
        assertTrue(sel.isEmpty(), "初期状態は空であること");

        String sampleText = "BulixEngine 2.0 Refactored";

        sel.startSelection("txt1", 0);
        assertEquals("txt1", sel.anchorNodeId());
        assertEquals(0, sel.anchorOffset());

        sel.updateWithinNode("txt1", 11, sampleText);
        assertFalse(sel.isEmpty());
        assertEquals("BulixEngine", sel.selectedText());
        assertEquals(0, sel.startOffset());
        assertEquals(11, sel.endOffset());

        sel.startSelection("txt1", 15);
        sel.updateWithinNode("txt1", 12, sampleText);
        assertEquals("2.0", sel.selectedText());
        assertEquals(12, sel.startOffset());
        assertEquals(15, sel.endOffset());

        sel.selectAll("txt1", sampleText);
        assertEquals(sampleText, sel.selectedText());

        sel.clear();
        assertTrue(sel.isEmpty());
        assertEquals("", sel.selectedText());
    }

    @Test
    @DisplayName("placeholder 要素はクリックを透過するため pointer-events: none であること（LinuxDesktopHtmlTest から移設）")
    void testPlaceholderHasPointerEventsNone() {
        String html = "<input id=\"test-input\" placeholder=\"hello\">";
        Document doc = DocumentLoader.parseDocument(html, "", 854, 480);
        List<TestItem> items = TestItems.of(FrameRender.document(
                doc, 854, 480, Map.of(), new ScrollState(),
                SystemFonts.system().withLocale(Locale.getDefault()), new InteractionState()));
        TestItem phItem = items.stream()
                .filter(i -> i.id().equals("test-input_ph"))
                .findFirst()
                .orElse(null);
        assertNotNull(phItem, "test-input の placeholder 要素が存在すること");
        assertTrue(phItem.pointerEventsNone(), "placeholder はクリックを透過するため pointer-events: none であること");
    }

    @Test
    @DisplayName("子孫が自分で color を指定していれば、祖先の color アニメーションは届かない（AnimationTestSiteParityTest から移設）")
    void testExplicitColorBlocksInheritedAnimation() {
        String src = "<style>@keyframes kf{0%{color:#ff0000}100%{color:#0000ff}}"
                + ".a{animation:kf 1s linear infinite}.b{color:#00ff00}</style>"
                + "<div class='a'>inherit<span class='b'>fixed</span></div>";
        List<TestItem> items;
        try (StandaloneHost v = new StandaloneHost(src, 400, 200, SystemFonts.system().withLocale(Locale.getDefault()))) {
            items = TestItems.absolute(TestItems.of(v.ui()));
        }
        TestItem inherit = items.stream().filter(i -> i.type() == ElementType.TEXT && "inherit".equals(i.text().strip())).findFirst().orElseThrow();
        TestItem fixed = items.stream().filter(i -> i.type() == ElementType.TEXT && "fixed".equals(i.text().strip())).findFirst().orElseThrow();
        assertTrue((inherit.animDef().animatedChannels() & AnimationSpec.CH_COLOR) != 0, "継承する文字には届くこと");
        assertEquals(0, fixed.animDef().animatedChannels() & AnimationSpec.CH_COLOR, "color を指定した子孫には届かないこと");
    }

    @Test
    @DisplayName("ランナーのグラデーション層は角丸の形を自身で持ち、祖先のクリップとは別に切る（AnimationTestSiteParityTest から移設）")
    void testRunnerGradientClipFollowsRunner() {
        String src = """
                <style>
                  @keyframes kfSlide { 0% { transform: translateX(0px); } 100% { transform: translateX(120px); } }
                  .track-lane { position: relative; width: 200px; height: 24px; overflow: hidden; background: #111; }
                  .runner { position: absolute; left: 0; top: 0; width: 20px; height: 20px; border-radius: 10px;
                    background: linear-gradient(90deg, #38bdf8, #a855f7); animation: kfSlide 2s linear alternate infinite; }
                </style>
                <div class="track-lane"><div id="r" class="runner"></div></div>
                """;
        List<TestItem> items;
        try (StandaloneHost v = new StandaloneHost(src, 400, 100, FontResolver.FALLBACK)) {
            items = TestItems.absolute(TestItems.of(v.ui()));
        }
        TestItem runnerItem = items.stream()
                .filter(i -> "r".equals(i.id()) && i.animDef() != null && i.animDef().durationMs() == 2000)
                .findFirst().orElseThrow();
        List<TestItem> layers = items.stream()
                .filter(i -> runnerItem.id().equals(i.parentId()))
                .filter(i -> i.shaderGradient() != null)
                .toList();
        assertFalse(layers.isEmpty(), "グラデーション層が存在すること");
        for (TestItem layer : layers) {
            assertNotNull(layer.borderRadii(), layer.id() + " は角丸の形を持つこと");
            assertTrue(layer.borderRadii().hasRadius(), layer.id() + " の角は丸いこと");
            if (layer.clipRect() != null) {
                assertNull(layer.clipRect().ownerId(), layer.id() + " の祖先のクリップは変形に付いていかないこと");
            }
        }
    }

    @Test
    @DisplayName("SelectPopup は無効な選択肢を飛ばし、ポップアップの矩形で当たりを返す（CoreDelegationTest・WebControlInteractionTest から移設）")
    void selectPopupSkipsDisabledOptionsAndTracksBounds() {
        String src = "<div style=\"width:300px;height:200px\">"
                + "<select id=\"s\" style=\"width:120px;height:25px\">"
                + "<option value=\"a\">A</option>"
                + "<option value=\"b\" disabled>B</option>"
                + "<optgroup label=\"g\"><option value=\"c\">C</option></optgroup>"
                + "</select></div>";
        try (StandaloneHost host = new StandaloneHost(src, 300, 200, FontResolver.FALLBACK)) {
            HtmlNode select = host.root().getElementById("s");
            SelectController controller = host.input().select();
            assertFalse(controller.isOpen());
            assertTrue(controller.open(select));
            SelectPopup popup = controller.popup();
            assertTrue(popup.isOpen());
            assertEquals("s", controller.openSelectId());
            assertEquals(0, popup.highlightedIndex());
            popup.moveHighlight(1);
            assertEquals(2, popup.highlightedIndex(), "無効な B は飛ばして optgroup の C へ");
            popup.setHighlightedIndex(1);
            assertEquals(2, popup.highlightedIndex(), "無効な項目は直接指定もできない");
            assertTrue(controller.contains(popup.x() + 10, popup.y() + 10));
            assertFalse(controller.contains(popup.x() - 20, popup.y() - 20));
            controller.close();
            assertFalse(controller.isOpen());
        }
    }
}
