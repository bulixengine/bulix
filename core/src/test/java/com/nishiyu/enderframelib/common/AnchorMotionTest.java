package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.api.dom.DOMRect;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.scene.MotionFrame;
import com.nishiyu.enderframelib.core.paint.scene.SceneHit;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 錨の変形・不透明度の補間は論理の側が始め、property tree の動いている値（{@link MotionFrame}。不変の曲線）として渡す（M3d-5。計画書 §3.5a）:
 * 描画（走査器）・当たり判定・CSSOM の 3 つの読み手が同じ曲線を引くので、補間の途中でも同じ箱を答える。描画の側の補間の表（項目の色）は錨の状態を
 * 持たない。
 */
class AnchorMotionTest {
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
                assertEquals(140f, r.x(), 0.5f, "CSSOM の境界の矩形は補間の途中の位置");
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
                assertEquals(160f, r.x(), 0.5f, "CSSOM は最後のキーフレーム");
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
                HtmlNode b = v.root().getNodeById("b");
                assertNull(v.ui().cssAnimations().peek(b.paintHandle(), b.key()), "描画の側の表は錨の状態を持たない");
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
}
