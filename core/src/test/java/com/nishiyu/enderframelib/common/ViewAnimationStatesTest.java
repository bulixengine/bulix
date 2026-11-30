package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.AnimationStates;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M4-2a: 補間の状態はビューが持つ（{@link EngineView#cssAnimations()}）。描画器はフレームのシーンが運ぶビューの表に書き足して読み、
 * セッションの名前で引くプロセス共有の表は無い。以前は描画器ごとに名前を発行して共有の表へ溜め、閉じ忘れると状態が溜まって
 * 全テストを 1 本の JVM で流す CI が OOM で落ちた（描画器を閉じると捨てる約束で防いでいた）。
 */
class ViewAnimationStatesTest {
    private static final String HTML = "<style>body{margin:0}.b{width:40px;height:20px;margin:4px;background:#48c;transition:opacity .2s}"
            + "#a:hover{opacity:.2}</style><div class=\"b\" id=\"a\"></div><div class=\"b\" id=\"b\">x</div>";

    @Test
    void drawingWritesIntoTheViewsOwnStatesAndViewsDoNotShare() {
        try (StandaloneView v1 = new StandaloneView(HTML, 200, 100, FontResolver.FALLBACK);
             StandaloneView v2 = new StandaloneView(HTML, 200, 100, FontResolver.FALLBACK);
             SoftwareRenderBackend shared = new SoftwareRenderBackend(200, 100, 1f)) {
            v1.frame(0L, shared, true);
            AnimationStates s1 = v1.ui().cssAnimations();
            AnimationStates s2 = v2.ui().cssAnimations();
            assertNotSame(s1, s2);
            assertTrue(s1.size() > 0, "描いたビューの表に補間の状態ができる");
            assertEquals(0, s2.size(), "描いていないビューの表は空（同じ描画器で描いても名前で混ざらない）");

            v2.frame(0L, shared, true);
            assertTrue(s2.size() > 0);
            assertSame(s1, v1.ui().cssAnimations(), "表はビューの寿命の間 1 つ");
        }
    }

    @Test
    void closingTheViewDropsItsStatesAndBackendsHoldNone() {
        StandaloneView v = new StandaloneView(HTML, 200, 100, FontResolver.FALLBACK);
        AnimationStates states = v.ui().cssAnimations();
        for (int i = 0; i < 20; i++) { // 描画器を作っては捨てても、状態はビューの 1 つの表だけに書かれる
            try (SoftwareRenderBackend b = new SoftwareRenderBackend(200, 100, 1f)) {
                v.frame(i * 16L, b, true);
            }
        }
        int nodes = states.nodeCount();
        assertTrue(nodes > 0 && nodes <= 8, "描画器の数だけ溜まらない: " + nodes);
        v.close();
        assertTrue(states.isEmpty(), "ビューを閉じると補間の状態を捨てる");
    }

    @Test
    void hoverTransitionRunsInTheViewsStatesAndHitTestingSeesIt() {
        try (StandaloneView v = new StandaloneView(HTML, 200, 100, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(200, 100, 1f)) {
            v.frame(1000L, b, true);
            assertFalse(v.ui().hasActiveAnimation(1000L));
            v.mouseMove(10, 10);
            v.frame(1016L, b, true);
            assertTrue(v.ui().hasActiveAnimation(1016L), "ホバーの遷移がビューの表で動く");
            assertFalse(v.ui().hasActiveAnimation(5000L), "遷移が終われば止まる");
        }
    }
}
