package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.whole_page.motion.MotionTestPage;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StackingMotion;
import io.github.bulixengine.core.l2_document.css.animation.MotionCurve;
import io.github.bulixengine.core.l2_document.css.animation.MotionTable;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.whole_page.motion.MotionTestPage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 補間の所有者の統合（BX-329 ⑦）: 描画の側のチャネルの曲線（不透明度・変形・文字色・背景色）と、再スタイルで動かすプロパティの補間は、同じ書き手
 * {@code StyleAnimator} が同じ始動の時点に作り、ビューの 1 つの不変の表 {@link MotionTable} に載る。描画・重ねの文脈は公開した表を時刻で引く。
 *
 * <p>直す前: チャネルの曲線は描画の側の {@code StyleMotion} がスタイルの変化の記録（{@code StyleMotionLog}）を次のフレームの初めに引き取って作る
 * 2 本目の持ち手で、論理の側の表と始めた時刻が別に決まった（文書を読み込んだ組み立てが始めたキーフレームは、チャネルは最初のフレームの時刻、
 * 再スタイルで動かすプロパティは組み立てのときの時計の時刻に始まり、同じ {@code animation} の不透明度と幅がずれた）。</p>
 */
class MotionOwnerTest {
    private static final long T0 = 7_000L;

    private static MotionTable table(MotionTestPage page) {
        return page.view.ui().interactionState().motionTable();
    }

    private static int key(HtmlElement el) {
        return MotionTable.keyOf(el.paintHandle(), MotionTable.ELEMENT);
    }

    /** チャネルの曲線と再スタイルで動かすプロパティの遷移が、同じ表に同じ開始時刻で載る。 */
    @Test
    void channelCurvesAndRestyledTransitionsShareOneTableAndOneStartTime() {
        String css = "#b{width:10px;height:20px;background:rgb(0,0,255);opacity:1;transition:width 1s linear,opacity 1s linear}"
                + "#b.go{width:110px;opacity:0}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='b'></div>", T0 - 100)) {
            HtmlElement b = page.el("b");
            b.setAttribute("class", "go");
            page.frame(T0);
            MotionTable t = table(page);
            MotionTable.Transition width = t.get(b, MotionTable.ELEMENT).transition("width");
            MotionTable.Channel opacity = t.channel(key(b));
            assertNotNull(width, "再スタイルで動かす幅の遷移");
            assertNotNull(opacity, "描画の側のチャネルの曲線も同じ表に載る");
            assertSame(b, opacity.node());
            assertEquals(T0, width.startMs());
            assertEquals(width.startMs() + width.delayMs() + width.durationMs(), opacity.curve().until(), "同じ始動の時点に始め、同じ時刻に着く");
            assertEquals(1, t.channelCount());
            assertTrue(t.channelsActiveAt(T0 + 500));
            assertFalse(t.channelsActiveAt(T0 + 1_000));
        }
    }

    /**
     * 文書を読み込んだ組み立て（フレームの外）が始めたキーフレームは、チャネル（不透明度）も再スタイルで動かすプロパティ（左の余白）も最初の
     * フレームの時刻に始まる（保留の開始。Web Animations 1 §4.4）。直す前は余白だけが組み立てのときの時計の時刻に始まり、半分の時刻で両者が
     * ずれた。
     */
    @Test
    void keyframesStartedByTheLoadStartTogetherAtTheFirstFrame() {
        String css = "@keyframes k{from{opacity:1;margin-left:0px}to{opacity:0;margin-left:100px}}"
                + "#b{width:20px;height:20px;background:rgb(0,0,255);animation:k 1s linear}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='b'></div>", T0)) {
            HtmlElement b = page.el("b");
            MotionTable t = table(page);
            assertEquals(T0, t.get(b, MotionTable.ELEMENT).animation().startMs(), "余白のキーフレームは最初のフレームの時刻に始まる");
            assertEquals(T0, t.channel(key(b)).curve().animStartTime(), "不透明度のキーフレームも同じ時刻に始まる");
            page.frame(T0 + 500);
            assertEquals(50f, page.px("b", "margin-left"), 0.5f, "半分の時刻の余白");
            int c = page.rgb(50 + 10, 10); // 余白 50px の後ろの箱の中
            assertEquals(0.5f, 1f - ((c >>> 16) & 0xFF) / 255f, 0.03f, "半分の時刻の不透明度（同じ時刻の値）");
        }
    }

    /**
     * 保留の開始が替えるのは、フレームの外の組み立てが新しく始めた補間だけ。前のフレームが同じ時刻に始めて走っている遷移（再スタイルで動かす
     * 幅とチャネルの不透明度）は、フレームの外の組み直しがその要素を解き直しても（大きさの {@code @media} で高さと背景色が変わる）始め直さない。
     */
    @Test
    void anOutOfFrameRebuildDoesNotRestartRunningTransitions() {
        String css = "#b{width:10px;height:20px;background:rgb(0,0,255);transition:width 1s linear,opacity 1s linear}"
                + "#b.go{width:110px;opacity:0}@media (min-width:250px){#b{height:30px;background:rgb(255,0,0)}}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='b'></div>", T0 - 100)) {
            HtmlElement b = page.el("b");
            b.setAttribute("class", "go");
            page.frame(T0);
            page.view.ui().recomputeLayout(MotionTestPage.W + 100, MotionTestPage.H); // フレームの外で組み直す（#b の高さと背景色が変わる）
            assertEquals(30f, page.px("b", "height"), 0.5f, "前提: 組み直しが #b を解き直した");
            page.frame(T0 + 500);
            MotionTable t = table(page);
            assertEquals(T0, t.get(b, MotionTable.ELEMENT).transition("width").startMs(), "走っている幅の遷移は始め直さない");
            assertEquals(T0 + 1_000, t.channel(key(b)).curve().until(), "走っている不透明度の遷移も始め直さない");
            assertEquals(60f, page.px("b", "width"), 0.5f, "半分の時刻の幅");
        }
    }

    /** ビューの記憶（{@link ViewMotion}）は、どのフレームでも公開した表を記憶なしで引いた答えと同じ。 */
    @Test
    void viewMotionAnswersLikeAFreshReadOnEveryFrame() {
        String css = "#a,#b{width:20px;height:20px;background:rgb(0,0,255)}"
                + "#a{transition:opacity 300ms linear,transform 600ms linear}#a.go{opacity:.2;transform:translateX(30px)}"
                + "@keyframes k{from{opacity:1}to{opacity:0}}#b.go{animation:k 400ms linear 100ms}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='a'></div><div id='b'></div>", T0 - 100)) {
            ViewMotion carried = new ViewMotion();
            Object root = new Object();
            long[] times = {T0, T0 + 50, T0 + 150, T0 + 299, T0 + 300, T0 + 450, T0 + 500, T0 + 599, T0 + 600, T0 + 900};
            page.el("a").setAttribute("class", "go");
            page.el("b").setAttribute("class", "go");
            boolean moved = false;
            for (long now : times) {
                page.frame(now);
                MotionTable t = table(page);
                MotionFrame fresh = ViewMotion.frameAt(t, now), kept = carried.frame(t, root, now);
                assertEquals(fresh.size(), kept.size(), "動いている節の数 @" + now);
                for (int i = 0; i < fresh.size(); i++) {
                    assertEquals(fresh.keyAt(i), kept.keyAt(i), "鍵 @" + now);
                    assertSame(fresh.curveAt(i), kept.curveAt(i), "曲線 @" + now);
                }
                StackingMotion freshStacking = ViewMotion.stackingAt(t, now), keptStacking = carried.stacking(t, now);
                assertEquals(freshStacking.size(), keptStacking.size(), "重ねの文脈の節の数 @" + now);
                for (String id : new String[]{"a", "b"}) {
                    assertEquals(freshStacking.has(page.el(id), MotionTable.ELEMENT), keptStacking.has(page.el(id), MotionTable.ELEMENT), id + " @" + now);
                }
                moved |= !fresh.isEmpty();
            }
            assertTrue(moved, "前提: 途中で動いていた");
            assertTrue(ViewMotion.frameAt(table(page), T0 + 900).isEmpty(), "終わった補間は動いている値に残らない");
        }
    }

    /** 文書から外した要素のチャネルの曲線は、次のフレームで表から落ち、描かない。 */
    @Test
    void removedElementsDropTheirChannelCurves() {
        String css = "#b{width:20px;height:20px;background:rgb(0,0,255);transition:opacity 1s linear}#b.go{opacity:0}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='b'></div>", T0 - 100)) {
            HtmlElement b = page.el("b");
            b.setAttribute("class", "go");
            page.frame(T0);
            assertEquals(1, table(page).channelCount());
            b.getParentNode().removeChild(b);
            page.frame(T0 + 100);
            assertEquals(0, table(page).channelCount(), "外した要素の曲線は表から落ちる");
            assertNull(table(page).channel(key(b)));
            assertTrue(ViewMotion.frameAt(table(page), T0 + 100).isEmpty());
        }
    }

    /** 1 回だけのフレーム（{@link FrameRender}）が始めた補間は、描く時刻に始めたものとして描く（どの時刻で描いても始まりの値）。 */
    @Test
    void oneShotFrameStartsItsCurvesAtTheDrawTime() {
        String html = "<style>body{margin:0}@keyframes k{from{opacity:1}to{opacity:0}}#b{width:20px;height:20px;background:#00f;"
                + "animation:k 1s linear}</style><div id='b'></div>";
        Document doc = DocumentLoader.parseDocument(html, "", 100, 60);
        FrameRender.Frame f = FrameRender.document(doc, 100, 60, FontResolver.FALLBACK);
        assertNotNull(f.motion(), "1 回だけのフレームも組み立てが始めた補間の表を持つ");
        assertEquals(1, f.motion().channelCount());
        assertNotNull(f.renderFrameAt(90_000).scene(), "描く時刻のフレームを組める");
        MotionCurve curve = ViewMotion.frameAt(f.motion(), f.motionOrigin()).rebased(f.motionOrigin(), 90_000).curveAt(0);
        assertEquals(90_000L, curve.animStartTime(), "描く時刻に始める");
        assertTrue(curve.activeAt(90_500), "描く時刻から 1 秒走る");
        assertFalse(curve.activeAt(91_000));
    }
}
