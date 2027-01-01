package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code transform} の遷移とキーフレームを関数ごとに補間し、長さを要素の文脈で解く（BX-329 ⑤。計画書 §1.8 の実測の再現）。期待値は Chrome と同じ:
 * 描いた画素・当たり判定・CSSOM の境界の矩形が同じ値を読む。
 *
 * <p>直す前は、キーフレームの変形を描画がビューポート 0・字の大きさ 16px で移動・回転・拡大の数へ潰してから補間したので、{@code translateX(10vw)}
 * は動かず、{@code 2em}（40px の字）は 32px、{@code rotate(0→360deg) translateX(100px)} の 50% は回らず始点のままだった。遷移も同じ 6 つの数で
 * 補間した。</p>
 */
class TransformInterpolationTest {
    private static final long T0 = 5_000L;
    private static final int W = 360, H = 200;
    private static final int RED = 0xFFCC0000;

    private static String doc(String css) {
        return "<html><body style='margin:0;background:#222'><style>"
                + ".b{position:absolute;left:40px;top:60px;width:60px;height:40px;background:#c00}" + css
                + "</style><div id='b' class='b'></div></body></html>";
    }

    /** 時刻 {@code T0} に {@code go} を付けた文書を {@code T0 + dt} まで描いたビュー。 */
    private static StandaloneHost run(String css, SoftwareRenderBackend backend, long dt) {
        StandaloneHost view = new StandaloneHost(doc(css), W, H, FontResolver.FALLBACK);
        view.frame(T0 - 100, backend, true);
        ((HtmlElement) view.root().getNodeById("b")).setAttribute("class", "b go");
        view.frame(T0, backend, true);
        view.frame(T0 + dt, backend, true);
        return view;
    }

    private static DOMRect rect(StandaloneHost v) {
        return ((HtmlElement) v.root().getNodeById("b")).getBoundingClientRect();
    }

    private static String computedTransform(StandaloneHost v) {
        HtmlElement b = (HtmlElement) v.root().getNodeById("b");
        return ((HtmlDocument) v.root()).computedStyle(b).getPropertyValue("transform");
    }

    private static int pixel(SoftwareRenderBackend b, int x, int y) {
        return b.pixmap().pixels()[y * W + x];
    }

    private static String hitAt(StandaloneHost v, double x, double y) {
        SceneHit h = v.ui().hitTest(x, y);
        return h != null ? h.baseId() : null;
    }

    /** キーフレームの {@code vw} はビューポートで解く（360px の 10vw = 36px。50% で 18px）。 */
    @Test
    void keyframeViewportUnitsResolveAgainstTheViewport() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = run("@keyframes k{from{transform:translateX(0)}to{transform:translateX(10vw)}}"
                     + ".go{animation:k 1s linear forwards}", backend, 500)) {
            assertEquals(58f, rect(v).getX(), 0.5f);
        }
    }

    /** キーフレームの {@code em} は要素の字の大きさで解く（40px の字の 2em = 80px）。 */
    @Test
    void keyframeFontRelativeUnitsUseTheElementFontSize() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = run("@keyframes k{from{transform:translateX(0)}to{transform:translateX(2em)}}"
                     + ".b{font-size:40px}.go{animation:k 400ms linear forwards}", backend, 1_000)) {
            assertEquals(120f, rect(v).getX(), 0.5f);
        }
    }

    /**
     * キーフレームの {@code rotate(0→360deg) translateX(100px)} は関数ごとに補間する: 50% は {@code rotate(180deg) translateX(100px)}、
     * 箱は原点の反対側（Chrome と同じ）。描いた画素・当たり判定・CSSOM が同じ位置を答える。
     */
    @Test
    void keyframeRotateThenTranslateOrbitsForEveryReader() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = run(".b{left:200px}@keyframes k{from{transform:rotate(0deg) translateX(100px)}"
                     + "to{transform:rotate(360deg) translateX(100px)}}.go{animation:k 1s linear}", backend, 500)) {
            assertEquals(100f, rect(v).getX(), 0.5f, "CSSOM: 200 − 100");
            assertEquals("matrix(-1, 0, 0, -1, -100, 0)", computedTransform(v), "getComputedStyle も rotate(180deg) translateX(100px)");
            assertEquals(RED, pixel(backend, 130, 80), "描いた箱は反対側");
            assertNotEquals(RED, pixel(backend, 330, 80), "始点（+100px）には無い");
            assertEquals("b", hitAt(v, 130, 80), "当たり判定も反対側");
            assertNull(hitAt(v, 330, 80));
        }
    }

    /** 遷移も同じ: {@code rotate(0) translateX(100px)} から {@code rotate(360deg) translateX(100px)} の 50% は反対側。 */
    @Test
    void transitionRotateThenTranslateOrbits() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = run(".b{left:200px;transition:transform 1s linear;transform:rotate(0deg) translateX(100px)}"
                     + ".b.go{transform:rotate(360deg) translateX(100px)}", backend, 500)) {
            assertEquals(100f, rect(v).getX(), 0.5f);
            assertEquals(RED, pixel(backend, 130, 80));
            assertEquals("b", hitAt(v, 130, 80));
        }
    }

    /** 関数の並びが合わない遷移は行列で補間する（{@code translateX(100px)} → {@code scale(2)} の 50% は平行移動 50px・拡大 1.5）。 */
    @Test
    void transitionWithMismatchedFunctionsInterpolatesMatrices() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = run(".b{transition:transform 1s linear;transform:translateX(100px)}.b.go{transform:scale(2)}",
                     backend, 500)) {
            DOMRect r = rect(v);
            assertEquals(90f, r.getWidth(), 0.5f, "幅 60 × 1.5");
            assertEquals(40f + 50f - 15f, r.getX(), 0.5f, "原点（中心）の周りに 1.5 倍して 50px 動く");
        }
    }

    /** 変形を宣言しないキーフレームは変形の補間の間に入らない（50% は 0 と 100px の間の 50px。以前は恒等の変形を挟んで 0）。 */
    @Test
    void keyframesWithoutTransformDoNotBreakTheTransformTrack() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = run("@keyframes k{0%{transform:translateX(0)}50%{opacity:.9}100%{transform:translateX(100px)}}"
                     + ".go{animation:k 1s linear}", backend, 500)) {
            assertEquals(90f, rect(v).getX(), 0.5f);
        }
    }

    /** {@code translate} と {@code transform} は別のプロパティとしてそれぞれのキーフレームで補間する。 */
    @Test
    void individualTransformPropertiesHaveTheirOwnKeyframes() {
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = run("@keyframes k{0%{translate:0px}100%{translate:100px}25%{transform:translateY(20px)}}"
                     + ".go{animation:k 1s linear}", backend, 500)) {
            DOMRect r = rect(v);
            assertEquals(90f, r.getX(), 0.5f, "translate は 0 → 100px の半分");
            // transform は 25%（20px）→ 100%（要素自身の none）: 50% は 3 分の 1 進んで 20 × 2/3
            assertEquals(60f + 20f * 2f / 3f, r.getY(), 0.5f);
        }
    }
}
