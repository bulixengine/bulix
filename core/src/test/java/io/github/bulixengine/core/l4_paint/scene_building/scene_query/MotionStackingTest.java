package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * 走っている補間の重ねの文脈（BX-306。計画書 §3.5d）: {@code transform}・{@code opacity} の補間（遷移・キーフレーム）が走っている要素は、
 * 値が none（不透明度 1）でも重ねの文脈で、位置指定の層の順で描く（Chrome の {@code HasCurrentTransformAnimation}・Web Animations 1 の
 * 「補間が current か in effect なら {@code will-change} に足したように振る舞う」）。戻りの遷移の間に重なりの順が変わらず、補間が終われば
 * 流れの中の順へ戻る。
 *
 * <p>形: 赤い {@code #a} の下半分に、後ろの兄弟の青い {@code #b} が負の余白で重なる。{@code #a} が重ねの文脈なら重なり（点 {@link #PX},
 * {@link #PY}）は赤、流れの中の順なら青。</p>
 */
class MotionStackingTest {
    private static final int W = 200, H = 200;
    private static final int PX = 60, PY = 75;
    private static final String BASE = "<style>body{margin:0;background:#fff}"
            + "#a{width:100px;height:100px;background:rgb(255,0,0)}"
            + "#b{width:100px;height:100px;margin-top:-50px;background:rgb(0,0,255)}";

    private static String doc(String css) {
        return BASE + css + "</style><div id=a></div><div id=b></div>";
    }

    /** 戻りの遷移（transform → none）の間は重ねの文脈のまま。終われば流れの中の順。当たり判定も描く順と同じ。 */
    @Test
    void returningTransformTransitionKeepsTheStackingContext() {
        try (Run r = new Run(doc("#a{transition:transform 1000ms linear}#a.on{transform:translateX(10px)}"))) {
            r.frame(1000);
            assertBlue(r, "補間の無い初めのフレーム");
            r.cls("on");
            r.frame(1016);
            assertRed(r, "行きの遷移の初め");
            r.frame(2100);
            assertRed(r, "行きの遷移の後（値で重ねの文脈）");
            r.cls("");
            r.frame(2116);
            assertRed(r, "戻りの遷移の初め");
            r.frame(2600);
            assertRed(r, "戻りの遷移の途中");
            assertEquals("a", r.hitId(), "戻りの遷移の途中の当たり判定");
            r.frame(3200);
            assertBlue(r, "戻りの遷移の後（流れの中の順へ戻る）");
            assertEquals("b", r.hitId(), "遷移の後の当たり判定");
        }
    }

    /** 値が none のままのキーフレームの変形: 走っている間は重ねの文脈。終わって値を持たなければ流れの中の順へ戻る。 */
    @Test
    void runningTransformKeyframesMakeAStackingContext() {
        try (Run r = new Run(doc("@keyframes k{from{transform:translateX(0)}to{transform:translateX(10px)}}"
                + "#a{animation:k 500ms linear 1}"))) {
            r.frame(1000);
            assertRed(r, "キーフレームの初め");
            r.frame(1250);
            assertRed(r, "キーフレームの途中");
            r.frame(1600);
            assertBlue(r, "終わったキーフレーム（fill なし）");
        }
    }

    /** {@code animation-fill-mode: forwards} で終わりの値に止まる補間は効いている（in effect）ので重ねの文脈のまま。 */
    @Test
    void forwardsFilledKeyframesStayAStackingContext() {
        try (Run r = new Run(doc("@keyframes k{from{transform:translateX(10px)}to{transform:translateX(0)}}"
                + "#a{animation:k 300ms linear 1 forwards}"))) {
            r.frame(1000);
            assertRed(r, "初め");
            r.frame(1500);
            assertRed(r, "終わった後も終わりの値に止まる");
        }
    }

    /** 不透明度の戻りの遷移（0.5 → 1）: 途中は重ねの文脈で、半透明の赤が青の上に重なる。 */
    @Test
    void returningOpacityTransitionKeepsTheStackingContext() {
        try (Run r = new Run(doc("#a{transition:opacity 1000ms linear}#a.on{opacity:.5}"))) {
            r.frame(1000);
            r.cls("on");
            r.frame(1016);
            r.frame(2100);
            r.cls("");
            r.frame(2116);
            r.frame(2600);
            int p = r.pixel();
            assertTrue(((p >> 16) & 0xFF) > 120, "戻りの遷移の途中で赤が青の下に描かれた: " + Integer.toHexString(p));
            r.frame(3200);
            assertBlue(r, "遷移の後");
        }
    }

    /** 色だけの遷移（変形・不透明度を動かさない）は重ねの文脈を作らない。{@code transition: all} でも動かない変形は数えない。 */
    @Test
    void colourOnlyTransitionsDoNotMakeAStackingContext() {
        try (Run r = new Run(doc("#a{transition:all 1000ms linear}#a.on{background-color:rgb(250,0,0)}"))) {
            r.frame(1000);
            r.cls("on");
            r.frame(1016);
            r.frame(1500);
            assertBlue(r, "色の遷移の途中");
        }
    }

    /** 遅延の間の遷移も走っている（current）ので重ねの文脈。 */
    @Test
    void delayedTransitionIsAlreadyAStackingContext() {
        try (Run r = new Run(doc("#a{transition:transform 500ms linear 400ms}#a.on{transform:translateX(10px)}"))) {
            r.frame(1000);
            r.cls("on");
            r.frame(1016);
            r.frame(1500); // 行きは終わった（値で重ねの文脈）
            r.frame(1900);
            r.cls("");
            r.frame(1916);
            r.frame(2100); // 戻りの遅延の間
            assertRed(r, "戻りの遷移の遅延の間");
            r.frame(2900);
            assertBlue(r, "戻りの遷移の後");
        }
    }

    private static void assertRed(Run r, String what) {
        int p = r.pixel();
        assertTrue(((p >> 16) & 0xFF) > 200 && (p & 0xFF) < 60, what + ": 重なりが赤でない（" + Integer.toHexString(p) + "）");
    }

    private static void assertBlue(Run r, String what) {
        int p = r.pixel();
        assertTrue((p & 0xFF) > 200 && ((p >> 16) & 0xFF) < 60, what + ": 重なりが青でない（" + Integer.toHexString(p) + "）");
    }

    /** 1 つのページを CPU の描画器で時刻を進めて描く。 */
    private static final class Run implements AutoCloseable {
        final SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f);
        final StandaloneHost v;

        Run(String html) {
            v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
            v.clock(new Clock.Manual(1000L * 1_000_000L));
        }

        void frame(long t) {
            v.frame(t, be, true);
        }

        void cls(String c) {
            v.root().getNodeById("a").setAttribute("class", c);
        }

        int pixel() {
            return be.pixmap().pixels()[PY * W + PX];
        }

        String hitId() {
            SceneHit h = v.ui().hitTest(PX, PY);
            return h != null && h.node() != null ? h.node().getAttribute("id") : null;
        }

        @Override
        public void close() {
            v.close();
            be.close();
        }
    }
}
