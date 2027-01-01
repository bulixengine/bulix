package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.core.l5_host.live_view.InvalidationLevel;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 補間（不透明度・変形・文字色・背景色の遷移とキーフレーム）は、スタイルの解決の段が見つけたスタイルの変化から論理の側が始め、property tree の
 * 動いている値（{@link MotionFrame}。節ごとの不変の曲線）として渡す（BX-281・BX-282。計画書 §3.5a）: 描画（走査器）・当たり判定・CSSOM の 3 つの
 * 読み手が同じ曲線を引くので、補間の途中でも同じ箱を答える。始まりは、そのフレームに解き直した節の新旧のスタイルだけで決まり（名指しの節・
 * 継承し直した子孫・{@code :has()} で届く節）、見えているか・描いたかによらない。描画の側は補間の表を持たない。
 */
class StyleMotionTest {
    private static final long T0 = 5_000L;
    private static final int W = 360, H = 200;
    private static final int RED = 0xFFCC0000;
    private static final String DOC = "<html><body style='margin:0;background:#222'><style>"
            + ".b{position:absolute;left:40px;top:60px;width:60px;height:40px;background:#c00}"
            + ".t{transition:transform 1s linear}.t.go{transform:translateX(200px)}"
            + "@keyframes slide{from{transform:translateX(0)}to{transform:translateX(120px)}}"
            + ".k.go{animation:slide 400ms linear forwards}"
            + "</style><div id='b' class='b CLS'></div></body></html>";

    /** 時刻 {@code T0} に {@code go} を付けた文書を、{@code T0 + dt} まで描いたビュー（描画器 {@code backend} に最後の絵が残る）。 */
    private static StandaloneHost run(String cls, SoftwareRenderBackend backend, long... dts) {
        StandaloneHost view = new StandaloneHost(DOC.replace("CLS", cls), W, H, FontResolver.FALLBACK);
        view.frame(T0 - 100, backend, true); // 変わる前の絵
        ((HtmlElement) view.root().getNodeById("b")).setAttribute("class", "b " + cls + " go");
        view.frame(T0, backend, true);
        for (long dt : dts) view.frame(T0 + dt, backend, true);
        return view;
    }

    private static int pixel(SoftwareRenderBackend b, int x, int y) {
        return b.pixmap().pixels()[y * W + x];
    }

    private static String hitAt(StandaloneHost v, double x, double y) {
        SceneHit h = v.ui().hitTest(x, y);
        return h != null ? h.baseId() : null;
    }

    /** 遷移の途中（50%）: 描いた箱・当たる箱・CSSOM の境界の矩形が、同じ 100px 動いた位置にある。動く前の位置には何も無い。 */
    @Test
    void drawHitAndCssomSampleTheSameCurveMidTransition() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f)) {
            StandaloneHost v = run("t", backend, 500);
            try {
                DOMRect r = ((HtmlElement) v.root().getNodeById("b")).getBoundingClientRect();
                assertEquals(140f, r.getX(), 0.5f, "CSSOM の境界の矩形は補間の途中の位置");
                assertEquals(RED, pixel(backend, 170, 80), "描いた箱は補間の途中の位置");
                assertNotEquals(RED, pixel(backend, 60, 80), "動く前の位置は描き直された");
                assertEquals("b", hitAt(v, 170, 80), "当たり判定は補間の途中の位置");
                assertNull(hitAt(v, 60, 80), "動く前の位置には当たらない");
            } finally {
                v.close();
            }
        }
    }

    /** キーフレームが {@code forwards} で終わった後も、3 つの読み手が最後のキーフレームの位置を答える（動いている値に止まった曲線が残る）。 */
    @Test
    void fillForwardsHoldsTheLastKeyframeForEveryReader() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f)) {
            StandaloneHost v = run("k", backend, 200, 1_000);
            try {
                MotionFrame motion = v.ui().propertyTrees().transform.motion();
                assertFalse(motion.isEmpty(), "止まった値を持つ錨は動いている値に残る");
                assertFalse(motion.activeAt(T0 + 1_000), "終わった後は動いていない");
                DOMRect r = ((HtmlElement) v.root().getNodeById("b")).getBoundingClientRect();
                assertEquals(160f, r.getX(), 0.5f, "CSSOM は最後のキーフレーム");
                assertEquals(RED, pixel(backend, 190, 80), "描いた箱は最後のキーフレーム");
                assertEquals("b", hitAt(v, 190, 80), "当たり判定は最後のキーフレーム");
                assertNull(hitAt(v, 60, 80));
            } finally {
                v.close();
            }
        }
    }

    /**
     * 同じシーンのフレームでは、動いている値は始まり・終わりのときだけ作り直す（費用は動いている量に比例する）。終わったら空になる。
     * 錨の状態は論理の側だけが持ち、描画の側の補間の表（項目の色）には入らない。
     */
    @Test
    void motionFrameChangesOnlyWhenACurveStartsOrEnds() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f)) {
            StandaloneHost v = run("t", backend, 100);
            try {
                MotionFrame a = v.ui().propertyTrees().transform.motion();
                assertEquals(1, a.size());
                v.frame(T0 + 300, backend, true);
                assertSame(a, v.ui().propertyTrees().transform.motion(), "動いている間は同じ値（曲線を時刻で引くだけ）");
                assertTrue(v.ui().hasActiveAnimation(T0 + 300));
                v.frame(T0 + 1_500, backend, true);
                assertSame(MotionFrame.NONE, v.ui().propertyTrees().transform.motion(), "終わった遷移は動いている値から外れる");
                assertFalse(v.ui().hasActiveAnimation(T0 + 1_500));
                assertEquals(RED, pixel(backend, 250, 80), "終わった後は目標の位置");
            } finally {
                v.close();
            }
        }
    }

    // ---- 始まりはスタイルの解決の段で決まる（BX-282） ----

    private static final String CASES = "<html><body style='margin:0;background:#222;color:#000'><style>"
            + ".box{width:40px;height:20px}"
            + "#a{transition:opacity 1s linear}#a.go{opacity:.2}"
            + "#c.go{width:60px}"
            + "#p.go{color:#00f}#s{transition:color 1s linear}"
            + ".wrap:has(.on) #h{opacity:.2}#h{transition:opacity 1s linear}"
            + "#far{position:absolute;top:3000px;left:0;transition:transform 1s linear}#far.go{transform:translateX(50px)}"
            + "#bg{background:#000;transition:background-color 1s linear}#bg.go{background:#fff}"
            + "#ps::after{content:'';display:block;width:20px;height:20px;background:#c00;transition:transform 1s linear}"
            + "#ps.go::after{transform:translateX(100px)}"
            + "#bd{position:absolute;left:200px;top:0;width:20px;height:20px;border:4px solid #000;transition:border-color 1s linear;"
            + "transform:none}#bd.go{border-color:#fff;transform:scale(1)}"
            + "</style>"
            + "<div id='bg' class='box'></div><div id='ps' class='box'></div>"
            + "<div id='a' class='box'></div><div id='c' class='box'>x</div>"
            + "<div id='p'><span id='s'>t</span></div>"
            + "<div class='wrap'><div id='h' class='box'></div><div id='k' class='box'></div></div>"
            + "<div id='far' class='box'></div><div id='bd'></div></body></html>";

    private static StandaloneHost cases(SoftwareRenderBackend backend) {
        StandaloneHost view = new StandaloneHost(CASES, W, H, FontResolver.FALLBACK);
        view.frame(T0 - 100, backend, true);
        return view;
    }

    private static void addClass(StandaloneHost v, String id, String cls) {
        HtmlElement el = (HtmlElement) v.root().getNodeById(id);
        String old = el.getAttribute("class");
        el.setAttribute("class", old == null || old.isEmpty() ? cls : old + " " + cls);
    }

    /** そのフレームに解き直していない節・補間を宣言しない節・補間する値が変わらない節では、補間は始まらない。 */
    @Test
    void noCurveStartsWithoutAStyleChangeOfAnInterpolatedProperty() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f); StandaloneHost v = cases(backend)) {
            assertEquals(0, v.ui().motionCurveCount(), "開いただけでは曲線は無い");
            addClass(v, "c", "go"); // 補間を宣言しない節の、補間しないプロパティの変化
            v.frame(T0, backend, true);
            assertEquals(0, v.ui().motionCurveCount());
            assertSame(MotionFrame.NONE, v.ui().propertyTrees().transform.motion());
            ((HtmlElement) v.root().getNodeById("a")).setAttribute("title", "x"); // 補間を宣言した節を解き直すが、値は変わらない
            v.frame(T0 + 16, backend, true);
            assertEquals(0, v.ui().motionCurveCount());
            assertFalse(v.ui().hasActiveAnimation(T0 + 16));
        }
    }

    /** 名指しされない節でも、親の継承する値が変わって算出値が変わった節（継承し直し）で遷移が始まる。 */
    @Test
    void reinheritedDescendantStartsItsTransition() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f); StandaloneHost v = cases(backend)) {
            addClass(v, "p", "go");
            v.frame(T0, backend, true);
            assertEquals(1, v.ui().motionCurveCount(), "色を継ぐ子の遷移が始まる（親は補間を宣言しない）");
            assertTrue(v.ui().hasActiveAnimation(T0 + 500));
            v.frame(T0 + 1_500, backend, true);
            assertEquals(0, v.ui().motionCurveCount(), "終わった曲線は表から外れる");
        }
    }

    /**
     * 全体を作り直すフレーム（前回の箱の木を捨てて全ての節を解き直す）でも、作り直す前の算出スタイルを旧い値にして遷移が始まり、変わっていない
     * 節では始まらない。
     */
    @Test
    void fullRebuildStartsOnlyTheTransitionsWhoseStyleChanged() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f); StandaloneHost v = cases(backend)) {
            v.ui().markInvalidation(InvalidationLevel.RELAYOUT);
            v.frame(T0 - 50, backend, true);
            assertEquals(0, v.ui().motionCurveCount(), "作り直しただけでは始まらない");
            addClass(v, "a", "go");
            v.ui().markInvalidation(InvalidationLevel.RELAYOUT);
            v.frame(T0, backend, true);
            assertEquals(1, v.ui().motionCurveCount(), "作り直すフレームでも、スタイルが変わった節の遷移は始まる");
            assertNotNull(v.ui().propertyTrees().transform.motion().curve(MotionFrame.keyOf(v.root().getNodeById("a").paintHandle(), 0)));
        }
    }

    /** {@code :has()} の規則で届く節（名指しされたのは別の節）でも遷移が始まる。 */
    @Test
    void nodeReachedThroughHasStartsItsTransition() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f); StandaloneHost v = cases(backend)) {
            addClass(v, "k", "on");
            v.frame(T0, backend, true);
            assertEquals(1, v.ui().motionCurveCount());
            MotionFrame m = v.ui().propertyTrees().transform.motion();
            assertNotNull(m.curve(MotionFrame.keyOf(v.root().getNodeById("h").paintHandle(), 0)), ":has() で届いた節の曲線");
        }
    }

    /** 見えない節（ビューポートのずっと下）でも、スタイルが変わったフレームに遷移が始まる（描いたかによらない）。 */
    @Test
    void offscreenNodeStartsWhenItsStyleChanges() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f); StandaloneHost v = cases(backend)) {
            addClass(v, "far", "go");
            v.frame(T0, backend, true);
            assertEquals(1, v.ui().motionCurveCount());
            DOMRect r = ((HtmlElement) v.root().getNodeById("far")).getBoundingClientRect();
            assertEquals(0f, r.getX(), 0.5f, "始まった時刻は始点");
            v.frame(T0 + 500, backend, true);
            r = ((HtmlElement) v.root().getNodeById("far")).getBoundingClientRect();
            assertEquals(25f, r.getX(), 0.5f, "描いていなくても、スタイルが変わった時刻から進む");
        }
    }

    /** 背景色の遷移は、節の部品（背景）が同じ節の曲線から引く。 */
    @Test
    void backgroundColorIsSampledFromTheNodeCurve() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f); StandaloneHost v = cases(backend)) {
            addClass(v, "bg", "go");
            v.frame(T0, backend, true);
            assertEquals(0xFF000000, pixel(backend, 10, 10), "始まった時刻は始点の色");
            v.frame(T0 + 500, backend, true);
            int mid = pixel(backend, 10, 10) & 0xFF;
            assertTrue(mid > 0x78 && mid < 0x88, "途中の色: " + Integer.toHexString(mid));
            v.frame(T0 + 1_200, backend, true);
            assertEquals(0xFFFFFFFF, pixel(backend, 10, 10), "終わったら目標の色");
        }
    }

    /**
     * 枠線の色の遷移は再スタイルの補間が担い、変わったフレームは前の色から始まる。以前は描くときの項目の値の違いから始めたので、同じ変化で
     * 変形が付いて錨になった箱（項目が別の ID になる）は、遷移せず目標の色へ飛んだ。
     */
    @Test
    void borderColorTransitionStartsFromTheOldColor() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f); StandaloneHost v = cases(backend)) {
            assertEquals(0xFF000000, pixel(backend, 201, 10));
            addClass(v, "bd", "go");
            v.frame(T0, backend, true);
            assertEquals(0xFF000000, pixel(backend, 201, 10), "変わったフレームは前の色");
            v.frame(T0 + 500, backend, true);
            int mid = pixel(backend, 201, 10) & 0xFF;
            assertTrue(mid > 0x70 && mid < 0x90, "途中の色: " + Integer.toHexString(mid));
            v.frame(T0 + 1_200, backend, true);
            assertEquals(0xFFFFFFFF, pixel(backend, 201, 10), "終わったら目標の色");
        }
    }

    /** 疑似要素の遷移も、持ち主の節の疑似要素の曲線として始まる。 */
    @Test
    void pseudoElementTransitionStarts() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f); StandaloneHost v = cases(backend)) {
            assertEquals(RED, pixel(backend, 10, 30), "::after の箱");
            addClass(v, "ps", "go");
            v.frame(T0, backend, true);
            assertEquals(1, v.ui().motionCurveCount());
            v.frame(T0 + 500, backend, true);
            assertEquals(RED, pixel(backend, 60, 30), "途中の位置（50px）");
            assertNotEquals(RED, pixel(backend, 10, 30), "動く前の位置は描き直された");
        }
    }

    /** 補間の表はビューごとで、ビューを閉じると空になる。 */
    @Test
    void curvesBelongToTheViewAndAreDroppedOnClose() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f); StandaloneHost v2 = cases(backend)) {
            StandaloneHost v1 = cases(backend);
            addClass(v1, "a", "go");
            v1.frame(T0, backend, true);
            v2.frame(T0, backend, true);
            assertEquals(1, v1.ui().motionCurveCount());
            assertEquals(0, v2.ui().motionCurveCount(), "同じ描画器で描いても別のビューには入らない");
            v1.close();
            assertEquals(0, v1.ui().motionCurveCount());
        }
    }
}
