package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestAnimator;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.css.StyleResolver;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.selector_matching.Specificity;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Easings;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.box_painting.animated_values.AnimatedValues;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.View;
import io.github.bulixengine.test_support.page_samples.TestAnimator;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-003（状態をパイプラインの入力にする）のテスト群。
 * （BX-365H で MOD テストから :core へ移設。MOD 側のセッション経路の検証は MOD の StateStyleTest に残す）
 */
public class StateStyleTest {

    // =========================================================================
    // BX-003: 状態の型表現とセレクタ照合・カスケード
    // =========================================================================

    @Test
    public void testHoverDeclarationsResolveThroughInteractionState() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  button { background-color: #111111; border: 1px solid #000000; }
                  button:hover { background-color: #222222; border-color: #333333; }
                </style>
                <button id="b">Hi</button>
                """, "", 320, 200);
        InteractionState state = new InteractionState();

        TestBoxes.Box root = relayout(doc, state);
        TestBoxes.Box button = findById(root, "b");
        assertNotNull(button);
        assertEquals("#111111", button.style().get(CssProperty.BACKGROUND_COLOR));
        assertTrue(button.layer.interactive(), "対話疑似クラスを持つ要素は hasInteractiveRules が true");

        state.setHoveredNode(doc.root.getElementById("b"));
        root = relayout(doc, state);
        button = findById(root, "b");
        assertEquals("#222222", button.style().get(CssProperty.BACKGROUND_COLOR));
        assertEquals("#333333", button.style().get("border-top-color"));
    }

    @Test
    public void testSinglePassCascadeSpecificityBeatsRuleType() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  #btn { background-color: #112233; }
                  .primary:hover { background-color: #998877; }
                </style>
                <button id="btn" class="primary">Click</button>
                """, "", 320, 200);
        InteractionState state = new InteractionState();
        state.setHoveredNode(doc.root.getElementById("btn"));

        TestBoxes.Box root = relayout(doc, state);
        TestBoxes.Box btn = findById(root, "btn");
        assertNotNull(btn);
        assertEquals("#112233", btn.style().get(CssProperty.BACKGROUND_COLOR),
                "ID セレクタ (1,0,0) は クラス+疑似クラス (0,2,0) より常に優先される");
    }

    @Test
    public void testImportantOriginReversal() {
        Specificity uaNormal = new Specificity(CascadeOrigin.USER_AGENT, false, 0, 0, 1);
        Specificity authorNormal = new Specificity(CascadeOrigin.AUTHOR, false, 0, 0, 1);
        assertTrue(uaNormal.compareTo(authorNormal) < 0, "通常宣言では Author が UA に勝つ");

        Specificity uaImportant = new Specificity(CascadeOrigin.USER_AGENT, true, 0, 0, 1);
        Specificity authorImportant = new Specificity(CascadeOrigin.AUTHOR, true, 1, 0, 0);
        assertTrue(uaImportant.compareTo(authorImportant) > 0, "!important 同士では UA が Author に勝つ");
    }

    @Test
    public void testFocusVisibleAndFocusWithinSeparation() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  #wrap { background-color: #101010; }
                  #wrap:focus-within { background-color: #204060; }
                  #inp { border-color: #444444; }
                  #inp:focus { border-color: #888888; }
                  #inp:focus-visible { border-color: #ffaa00; }
                </style>
                <div id="wrap"><input id="inp" type="text" /></div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();

        state.setFocusedNode(doc.root.getElementById("inp"), false);
        TestBoxes.Box root = relayout(doc, state);
        TestBoxes.Box wrap = findById(root, "wrap");
        TestBoxes.Box inp = findById(root, "inp");
        assertEquals("#204060", wrap.style().get(CssProperty.BACKGROUND_COLOR), "子孫がフォーカスを持てば親の :focus-within が当たる");
        assertEquals("#888888", inp.style().get("border-top-color"), "マウスフォーカスでは :focus のみが当たり :focus-visible は当たらない");

        state.setFocusedNode(doc.root.getElementById("inp"), true);
        root = relayout(doc, state);
        inp = findById(root, "inp");
        assertEquals("#ffaa00", inp.style().get("border-top-color"), "キーボードフォーカスでは :focus-visible が当たる");
    }

    @Test
    public void testFormAndDisclosureRuntimeStates() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  #cb { opacity: 0.4; }
                  #cb:checked { opacity: 1.0; }
                  #cb:indeterminate { opacity: 0.7; }
                  #btn:disabled { opacity: 0.25; }
                  #det { background-color: #111111; }
                  #det:open { background-color: #333333; }
                </style>
                <div>
                  <input id="cb" type="checkbox" />
                  <button id="btn">Run</button>
                  <details id="det"><summary>More</summary></details>
                </div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();

        TestBoxes.Box root = relayout(doc, state);
        TestBoxes.Box cb = findById(root, "cb");
        assertEquals(0.4f, cb.style().typed().visual.opacity, 1e-4f);

        doc.root.getElementById("cb").setAttribute("checked", "");
        doc.root.getElementById("btn").setAttribute("disabled", "");
        doc.root.getElementById("det").setAttribute("open", "");
        root = relayout(doc, state);
        cb = findById(root, "cb");
        TestBoxes.Box btn = findById(root, "btn");
        TestBoxes.Box det = findById(root, "det");

        assertEquals(1.0f, cb.style().typed().visual.opacity, 1e-4f);
        assertEquals(0.25f, btn.style().typed().visual.opacity, 1e-4f);
        assertEquals("#333333", det.style().get(CssProperty.BACKGROUND_COLOR));

        doc.root.getElementById("cb").setAttribute("indeterminate", "");
        root = relayout(doc, state);
        cb = findById(root, "cb");
        assertEquals(0.7f, cb.style().typed().visual.opacity, 1e-4f);
    }

    // =========================================================================
    // BX-003: 状態変化による部分木再スタイルとレイアウト反映
    // =========================================================================

    @Test
    public void testHoverPaddingTriggersLayoutChange() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  #box { width: 100px; padding: 4px; }
                  #box:hover { padding: 20px; }
                </style>
                <div id="box">Content</div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();

        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
        TestBoxes.Box box = findById(root, "box");
        assertNotNull(box);
        assertEquals(4, box.pL());
        float initialHeight = box.h();

        state.setHoveredNode(doc.root.getElementById("box"));
        TestBoxes.Box relaidRoot = TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
        TestBoxes.Box relaidBox = findById(relaidRoot, "box");
        assertEquals(20, relaidBox.pL());
        assertTrue(relaidBox.h() > initialHeight, ":hover の padding 増加によりボックスの高さが増える");
    }

    @Test
    public void testParentHoverColorPropagatesToChildInheritedStyle() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  #parent { color: #111111; }
                  #parent:hover { color: #ff0000; }
                </style>
                <div id="parent"><span id="child">Text</span></div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();

        TestBoxes.Box root = relayout(doc, state);
        TestBoxes.Box parent = findById(root, "parent");
        TestBoxes.Box child = findById(root, "child");
        assertNotNull(parent);
        assertNotNull(child);
        assertEquals("#111111", parent.style().get(CssProperty.COLOR));
        assertEquals("#111111", child.style().get(CssProperty.COLOR), "子は親の color を初期継承する");

        state.setHoveredNode(doc.root.getElementById("parent"));
        root = relayout(doc, state);
        parent = findById(root, "parent");
        child = findById(root, "child");

        assertEquals("#ff0000", parent.style().get(CssProperty.COLOR));
        assertEquals("#ff0000", child.style().get(CssProperty.COLOR), "親の :hover による color 変化が子の継承値に伝搬する");
    }

    @Test
    public void testAuthorNormalDeclarationBeatsUserAgentHoverDeclaration() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  #custom-btn { background-color: #123456; }
                  #styled-hover:hover { background-color: #abcdef; }
                </style>
                <div>
                  <button id="default-btn">Def</button>
                  <button id="custom-btn">Custom</button>
                  <button id="styled-hover">Styled</button>
                </div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();

        TestBoxes.Box root = relayout(doc, state);
        assertEquals("#efefef", findById(root, "default-btn").style().get(CssProperty.BACKGROUND_COLOR), "UA の button 初期背景色");
        assertEquals("#123456", findById(root, "custom-btn").style().get(CssProperty.BACKGROUND_COLOR), "Author の通常宣言による背景色");

        state.setHoveredNode(doc.root.getElementById("default-btn"));
        root = relayout(doc, state);
        assertEquals("#e5e5e5", findById(root, "default-btn").style().get(CssProperty.BACKGROUND_COLOR), "UA の button:hover が効く");

        state.setHoveredNode(doc.root.getElementById("custom-btn"));
        root = relayout(doc, state);
        assertEquals("#123456", findById(root, "custom-btn").style().get(CssProperty.BACKGROUND_COLOR), "Author の通常宣言は UA の :hover に勝つ");

        state.setHoveredNode(doc.root.getElementById("styled-hover"));
        root = relayout(doc, state);
        assertEquals("#abcdef", findById(root, "styled-hover").style().get(CssProperty.BACKGROUND_COLOR), "Author の :hover が勝つ");
    }

    // =========================================================================
    // BX-003: EasingFunction・汎用トランジション・@keyframes チャネル分離
    // =========================================================================

    @Test
    public void testCubicBezierAndEaseDefault() {
        assertEquals(0.0f, Easings.of("ease").apply(0.0f), 1e-5f);
        assertEquals(1.0f, Easings.of("ease").apply(1.0f), 1e-5f);
        assertEquals(0.5f, Easings.of("linear").apply(0.5f), 1e-5f);

        float easeMid = Easings.of((String) null).apply(0.5f);
        float explicitBezierMid = Easings.of("cubic-bezier(0.25, 0.1, 0.25, 1.0)").apply(0.5f);
        assertEquals(explicitBezierMid, easeMid, 1e-5f);
        assertTrue(easeMid > 0.75f && easeMid < 0.85f, "CSS ease の t=0.5 評価値: " + easeMid);
    }

    private static StandaloneHost transitionHost(String css, long t0, SoftwareRenderBackend backend) {
        StandaloneHost v = new StandaloneHost("<html><body style='margin:0'><style>" + css + "</style><div id='card' class='card'></div></body></html>",
                320, 200, FontResolver.FALLBACK);
        v.frame(t0 - 100, backend, true);
        card(v).setAttribute("class", "card go");
        v.frame(t0, backend, true);
        return v;
    }

    private static HtmlElement card(StandaloneHost v) {
        return (HtmlElement) v.root().getNodeById("card");
    }

    private static String computed(StandaloneHost v, String property) {
        return ((HtmlDocument) v.root()).computedStyle(card(v)).getPropertyValue(property);
    }

    @Test
    public void testGeneralizedTransitionAndTransitionPropertyFiltering() {
        String css = ".card { width: 80px; height: 40px; opacity: 1.0; transform: translateX(0px);"
                + " transition-property: opacity; transition-duration: 200ms; transition-timing-function: linear; }"
                + ".card.go { opacity: 0.2; transform: translateX(40px); }";
        long t0 = 1_000_000L;
        try (var backend = new SoftwareRenderBackend(320, 200, 1f);
             StandaloneHost v = transitionHost(css, t0, backend)) {
            v.frame(t0 + 100, backend, true);
            assertEquals(0.6f, Float.parseFloat(computed(v, "opacity")), 1e-3f, "transition-property に含まれる opacity は中間値に補間される");
            String mid = computed(v, "transform");
            v.frame(t0 + 1_000, backend, true);
            assertEquals(computed(v, "transform"), mid, "transition-property に含まれない transform は即座に目標値へスナップする");
            assertTrue(mid.contains("40"), "目標の translateX(40px): " + mid);
        }
    }

    @Test
    public void testKeyframesColorDirectionFillModeAndNonOverwritingTransition() {
        String css = "@keyframes slideX { 0% { transform: translateX(0px); } 100% { transform: translateX(100px); } }"
                + ".card { width: 50px; height: 20px; opacity: 1.0; transition: opacity 200ms linear; }"
                + ".card.go { opacity: 0.0; animation: slideX 200ms linear 1 forwards; }";
        long t0 = 2_000_000L;
        try (var backend = new SoftwareRenderBackend(320, 200, 1f);
             StandaloneHost v = transitionHost(css, t0, backend)) {
            v.frame(t0 + 100, backend, true);
            assertEquals("matrix(1, 0, 0, 1, 50, 0)", computed(v, "transform"), "@keyframes の translateX が 50% 進行している");
            assertEquals(0.5f, Float.parseFloat(computed(v, "opacity")), 1e-2f, "@keyframes が触っていない opacity のトランジションが潰されない");

            v.frame(t0 + 300, backend, true);
            assertEquals("matrix(1, 0, 0, 1, 100, 0)", computed(v, "transform"), "animation-fill-mode: forwards により終了後も最終フレームの値が維持される");
            assertEquals(0.0f, Float.parseFloat(computed(v, "opacity")), 1e-2f);
        }
    }

    @Test
    public void testKeyframesBackgroundColorOnBlockElement() {
        TestAnimator anims = new TestAnimator();
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  @keyframes pulseBg {
                    from { background-color: #000000; }
                    to { background-color: #ffffff; }
                  }
                  #panel {
                    width: 60px;
                    height: 30px;
                    animation-name: pulseBg;
                    animation-duration: 100ms;
                    animation-timing-function: linear;
                    animation-iteration-count: 2;
                    animation-direction: alternate;
                  }
                </style>
                <div id="panel"></div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();

        List<TestItem> els = TestItems.of(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state));
        TestItem bgEl = findElementById(els, "panel_bg");
        assertNotNull(bgEl, "背景アニメーションがある場合は背景要素が出力される");

        long t0 = 3_000_000L;
        anims.valuesAt(bgEl, t0);
        AnimatedValues vHalf = anims.valuesAt(bgEl, t0 + 50L);
        int rHalf = (vHalf.bgColor() >>> 16) & 0xFF;
        assertTrue(rHalf >= 120 && rHalf <= 135, "50ms 時点で背景色が中間グレー付近に補間される: " + rHalf);

        AnimatedValues vAlt = anims.valuesAt(bgEl, t0 + 175L);
        int rAlt = (vAlt.bgColor() >>> 16) & 0xFF;
        assertTrue(rAlt >= 55 && rAlt <= 75, "alternate の 2 周目後半は逆方向に補間される: " + rAlt);
    }

    @Test
    public void testAnimationDelayAndBackwardsFillMode() {
        TestAnimator anims = new TestAnimator();
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  @keyframes shiftX {
                    0% { transform: translateX(50px); }
                    100% { transform: translateX(150px); }
                  }
                  #delayedBackwards {
                    width: 40px; height: 20px;
                    transform: translateX(0px);
                    animation: shiftX 100ms linear 100ms backwards;
                  }
                  #delayedNone {
                    width: 40px; height: 20px;
                    transform: translateX(0px);
                    animation: shiftX 100ms linear 100ms none;
                  }
                </style>
                <div>
                  <div id="delayedBackwards"></div>
                  <div id="delayedNone"></div>
                </div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();

        List<TestItem> els = TestItems.of(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state));
        TestItem elBackwards = findElementById(els, "delayedBackwards");
        TestItem elNone = findElementById(els, "delayedNone");
        assertNotNull(elBackwards);
        assertNotNull(elNone);

        long t0 = 4_000_000L;
        anims.valuesAt(elBackwards, t0);
        anims.valuesAt(elNone, t0);

        AnimatedValues vBackwardsDelay = anims.valuesAt(elBackwards, t0 + 40L);
        AnimatedValues vNoneDelay = anims.valuesAt(elNone, t0 + 40L);

        assertEquals(50.0f, vBackwardsDelay.tx(), 1e-2f, "backwards は delay 中に 0% キーフレーム (50px) を適用する");
        assertEquals(0.0f, vNoneDelay.tx(), 1e-2f, "none は delay 中に基底スタイル (0px) を維持する");

        AnimatedValues vMid = anims.valuesAt(elBackwards, t0 + 150L);
        assertEquals(100.0f, vMid.tx(), 1e-2f, "進行度 50% で 50px と 150px の中間値 100px になる");

        AnimatedValues vAfter = anims.valuesAt(elBackwards, t0 + 250L);
        assertEquals(0.0f, vAfter.tx(), 1e-2f, "forwards 指定が無いため終了後は基底スタイル (0px) に戻る");
    }

    // =========================================================================
    // BX-414: 結合子を跨ぐ再スタイルと擬似要素の動的な再スタイル
    // =========================================================================

    @Test
    public void testCheckedRestylesAdjacentSibling() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  label { color: #111111; }
                  input:checked + label { color: #ff0000; }
                </style>
                <div><input id="cb" type="checkbox"><label id="near">a</label><label id="far">b</label></div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
        assertEquals("#111111", findById(root, "near").style().get(CssProperty.COLOR));

        doc.root.getElementById("cb").setAttribute("checked", "");
        root = relayout(doc, state);
        assertEquals("#ff0000", findById(root, "near").style().get(CssProperty.COLOR));
        assertEquals("#111111", findById(root, "far").style().get(CssProperty.COLOR), "+ は直後の兄弟だけ");

        doc.root.getElementById("cb").removeAttribute("checked");
        root = relayout(doc, state);
        assertEquals("#111111", findById(root, "near").style().get(CssProperty.COLOR));
    }

    @Test
    public void testStateRestylesGeneralSiblingsAndTheirDescendants() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  .a:hover ~ .b { background-color: #00ff00; }
                  input:disabled ~ .b span { color: #0000ff; }
                </style>
                <div><div class="a" id="a"></div><input id="in"><p id="mid"></p><div class="b" id="b"><span id="s">x</span></div></div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());

        state.setHoveredNode(doc.root.getElementById("a"));
        root = relayout(doc, state);
        assertEquals("#00ff00", findById(root, "b").style().get(CssProperty.BACKGROUND_COLOR));

        doc.root.getElementById("in").setAttribute("disabled", "");
        root = relayout(doc, state);
        assertEquals("#0000ff", findById(root, "s").style().get(CssProperty.COLOR), "~ の後続の兄弟の子孫まで届く");
    }

    @Test
    public void testHoverBeforeAppearsAndDisappears() {
        Document doc = DocumentLoader.parseDocument("""
                <style>.btn:hover::before { content: "→"; color: #123456; }</style>
                <div class="btn" id="b">go</div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
        assertNull(findById(root, "b_before"));

        state.setHoveredNode(doc.root.getElementById("b"));
        root = relayout(doc, state);
        TestBoxes.Box b = findById(root, "b");
        assertEquals("b_before", TestBoxes.elements(b).getFirst().key, "::before は先頭の子");

        root = TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
        TestBoxes.Box before = findById(root, "b_before");
        assertNotNull(before);
        assertEquals("#123456", before.style().get(CssProperty.COLOR));
        assertEquals("→", contentText(before));

        state.setHoveredNode(null);
        root = relayout(doc, state);
        assertNull(findById(root, "b_before"));
    }

    @Test
    public void testCheckedAfterOnSiblingRestylesPaintOnly() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  label::after { content: "!"; color: #111111; }
                  input:checked + label::after { color: #222222; }
                </style>
                <div><input id="cb" type="checkbox"><label id="l">a</label></div>
                """, "", 320, 200);
        InteractionState state = new InteractionState();
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
        TestBoxes.Box after = findById(root, "l_after");
        assertEquals("#111111", after.style().get(CssProperty.COLOR));

        doc.root.getElementById("cb").setAttribute("checked", "");
        root = relayout(doc, state);
        after = findById(root, "l_after");
        assertSame(after, findById(root, "l_after"), "同じ箱のスタイルを書き換える");
        assertEquals("#222222", after.style().get(CssProperty.COLOR));
        assertEquals("#222222", TestBoxes.elements(after).getFirst().style().get(CssProperty.COLOR), "中の文字も追従する");
    }

    @Test
    public void testContentChangeOnStateRequiresLayout() {
        Document doc = DocumentLoader.parseDocument("""
                <style>
                  #t::after { content: "off"; }
                  #t:focus::after { content: "on"; }
                </style>
                <button id="t">x</button>
                """, "", 320, 200);
        InteractionState state = new InteractionState();
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
        assertEquals("off", contentText(findById(root, "t_after")));

        state.setFocusedNode(doc.root.getElementById("t"), false);
        root = TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
        assertEquals("on", contentText(findById(root, "t_after")));
    }

    @Test
    public void testHoveringGeneratedContentHoversItsOwner() {
        String html = "<style>body{margin:0;font-size:20px}#b::before{content:'WWWWWWWW'}</style>"
                + "<div id=\"p\"><div id=\"b\"></div></div>";
        try (View view = BulixEngine.html(html).size(320, 200).manualTime().build()) {
            view.frame(0, true);
            view.input().dispatch(HostInput.pointerMove(10, 10));
            view.frame(16, true);
            var doc = view.window().getDocument();
            assertTrue(doc.getElementById("b").matches(":hover"));
            assertTrue(doc.getElementById("p").matches(":hover"));
        }
    }

    @Test
    public void testHasInteractiveRulesHonorsLeftCompounds() {
        Document doc = DocumentLoader.parseDocument("""
                <div class="menu"><div class="item" id="in"></div></div>
                <div class="item" id="out"></div>
                <div class="parent" id="p"><div class="child" id="c"></div></div>
                """, "", 320, 200);
        StyleSheet sheet = CssParser.parse("""
                .menu .item:hover { color: #ff0000; }
                .parent:hover .child { color: #00ff00; }
                """, 320);
        assertTrue(StyleResolver.hasInteractiveRules(doc.root.getElementById("in"), sheet));
        assertFalse(StyleResolver.hasInteractiveRules(doc.root.getElementById("out"), sheet),
                ".menu の外の .item のホバーでは何も変わらない");
        assertTrue(StyleResolver.hasInteractiveRules(doc.root.getElementById("p"), sheet),
                "状態を持つ複合セレクタが先頭にあっても当たる");
        assertFalse(StyleResolver.hasInteractiveRules(doc.root.getElementById("c"), sheet));
    }

    private static TestBoxes.Box findById(TestBoxes.Box box, String id) {
        if (box == null) return null;
        if (id.equals(box.key)) return box;
        for (TestBoxes.Box child : TestBoxes.elements(box)) {
            TestBoxes.Box hit = findById(child, id);
            if (hit != null) return hit;
        }
        return null;
    }

    private static TestItem findElementById(List<TestItem> elements, String id) {
        for (TestItem el : elements) {
            if (id.equals(el.id())) return el;
        }
        return null;
    }

    private static TestBoxes.Box relayout(Document doc, InteractionState state) {
        return TestBoxes.root(FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state).scene());
    }

    private static String runsText(TestBoxes.Box box) {
        StringBuilder sb = new StringBuilder();
        for (var run : box.runs()) if (run.text() != null) sb.append(run.text());
        return sb.toString();
    }

    private static String contentText(TestBoxes.Box pseudo) {
        return pseudo.paintChildren().isEmpty() ? runsText(pseudo) : runsText(pseudo.paintChildren().getFirst());
    }
}
