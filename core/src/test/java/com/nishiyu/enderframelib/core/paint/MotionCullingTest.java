package com.nishiyu.enderframelib.core.paint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.common.StandaloneView;
import com.nishiyu.enderframelib.common.TestItems;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.scene.MovingLayers;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M3b-4.26: 補間の宣言だけではカリングから外さず、外すのはいま動いている節（{@link MovingLayers}）と、シーンが変わったフレームで前に描いた
 * シーンと違うチャンクのうち補間を宣言したもの（{@link WalkMotion}）だけ。
 *
 * <ul>
 *   <li>宣言だけのカードの格子は、同じシーンのフレーム（スクロール）で見えるチャンクだけを組む（以前は宣言で全部を組んだ）。</li>
 *   <li>動いている節は包含矩形（静的な変形と変形の前の範囲）の外を通っても描く（画素が同じ描画器で全部を組んだ絵と一致）。</li>
 *   <li>見えない節の目標が変わったフレームに補間が始まる（見えないまま後で見えたときに始まるのではない）。</li>
 *   <li>静的な変形は包含矩形に入り、1 つの塊の流れ（flex・grid・表）はシーンで 32 個ずつのチャンクに分ける（{@code SceneEmitter}）。</li>
 * </ul>
 */
class MotionCullingTest {
    private static final int W = 240, H = 180;

    private static String cards(int n) {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}#s{height:180px;overflow-y:auto}.c{height:20px;margin:2px;background:#cde;"
                + "transition:transform 1s linear}.c.m{transform:translateY(10px)}</style><div id=s>");
        for (int i = 0; i < n; i++) sb.append("<div class=c id=c").append(i).append(">card ").append(i).append("</div>");
        return sb.append("</div>").toString();
    }

    /** 走査 {@code motion} で組む項目の数（描く範囲はビューポート）。 */
    private static int composed(StandaloneView v, WalkMotion motion) {
        RenderFrame f = v.ui().renderFrame(List.of(), null, 0L);
        SceneTraversal t = new SceneTraversal(W, H, f.scene().keyframes());
        int[] n = {0};
        t.walk(f.scene().scene(), f.scene().dynamic(), new float[]{0f, 0f, W, H}, new SceneTraversal.Visitor() {
            @Override public void anchor(WalkAnchor a) { n[0]++; }
            @Override public void item(DisplayItem item, WalkAnchor parent, boolean mask) { n[0]++; }
        }, motion);
        return n[0];
    }

    @Test
    void idleDeclaredTransitionsAreCulledOnUnchangedFrames() {
        try (StandaloneView v = new StandaloneView(cards(600), W, H, FontResolver.FALLBACK)) {
            assertTrue(v.ui().hasFrame());
            SceneLayer root = v.ui().renderFrame(List.of(), null, 0L).scene().scene().root;
            int declared = composed(v, WalkMotion.ALL_DECLARED);
            int same = composed(v, new WalkMotion(false, null, MovingLayers.NONE));
            int pairedWithItself = composed(v, new WalkMotion(true, root, MovingLayers.NONE));
            assertTrue(same * 10 < declared, "同じシーンのフレームは見えるチャンクだけ: " + same + " / 宣言で全部 " + declared);
            assertEquals(same, pairedWithItself, "前と同じ実体のチャンクは、シーンが変わったフレームでも宣言で組まない");
        }
    }

    /**
     * flex の折り返しに並べた 600 個の箱: レイアウトは 1 つの塊（{@code FlowChunk}）に置くが、シーンは 32 個ずつのチャンクに分けて包含矩形を持つので、
     * 見えるチャンクだけを組む（以前は 1 つのチャンクで、カリングが効かなかった）。画素はカリングしない全面と同じ。
     */
    @Test
    void largeFlexContainersComposeOnlyTheVisibleChunks() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}#l{display:flex;flex-wrap:wrap;gap:4px}.c{width:50px;height:30px;background:#cde}"
                + ".c:nth-child(3n){background:#f00}</style><div id=l>");
        for (int i = 0; i < 600; i++) sb.append("<div class=c></div>");
        sb.append("</div><div><span id=z></span></div>");
        try (StandaloneView v = new StandaloneView(sb.toString(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            int all = TestItems.of(v.ui()).size();
            int culled = composed(v, new WalkMotion(false, null, MovingLayers.NONE));
            assertTrue(culled * 10 < all, "見えるチャンクだけ: " + culled + " / " + all);
            assertTrue(Arrays.equals(reference(v, b, t), b.pixmap().pixels()), "画素 = カリングしない全面");
            for (int i = 0; i < 6; i++) {
                v.ui().handleScrollLocally(20, 20, 0, -7); // 文書を下へ
                v.frame(t += 16, b, true);
                assertTrue(Arrays.equals(reference(v, b, t), b.pixmap().pixels()), "スクロール後の画素 = カリングしない全面: " + i);
            }
        }
    }

    /** 描画器 {@code b} と同じ補間の状態で、新しい描画器がカリングせずに全面に描いた画素。 */
    private static int[] reference(StandaloneView v, SoftwareRenderBackend b, long t) {
        v.ui().setPaintOffset("z", 0.5f, 0f); // 利用者の平行移動: 全部を組む（中身の無い節なので絵は同じ）
        try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f, b.sessionId())) {
            fresh.render(v.ui().renderFrame(List.of(), null, t));
            return fresh.pixmap().pixels().clone();
        } finally {
            v.ui().clearPaintOffset("z");
        }
    }

    /**
     * 行 80（y = 1,600 の外）が {@code translateY(-1550px)} で見えている状態から変形を外す 1 秒の補間: 変形の前も後も（静的な包含矩形は）
     * ビューポートの外の位置だが、補間の途中はビューポートを通る。動いている節のチャンクを飛ばすと描かれない。
     */
    @Test
    void elementMovingThroughTheViewportIsDrawnMidTransition() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}.r{height:20px}#m{background:#f00;transition:transform 1s linear}"
                + "#m.up{transform:translateY(-1550px)}</style>");
        for (int i = 0; i < 100; i++) {
            sb.append(i == 80 ? "<div class='r up' id=m></div>" : "<div class=r></div>");
        }
        sb.append("<div><span id=z></span></div>");
        try (StandaloneView v = new StandaloneView(sb.toString(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            assertTrue(hasRed(b.pixmap().pixels()), "前提: 変形で見えている");
            Element m = v.document().getElementById("m");
            m.setAttribute("class", "r");
            v.frame(t += 16, b, true); // 目標が変わったフレーム（補間が始まる）
            boolean seenMid = false;
            for (int i = 0; i < 4; i++) {
                v.frame(t += 16, b, true); // 同じシーンのフレーム: 宣言では外さず、動いている節で外す
                int[] ref = reference(v, b, t);
                seenMid |= hasRed(ref);
                assertTrue(Arrays.equals(ref, b.pixmap().pixels()), "補間の途中の画素 = カリングしない全面: " + i);
            }
            assertTrue(seenMid, "前提: 補間の途中でビューポートを通る");
        }
    }

    /**
     * 静的な変形でビューポートへ持ってきた行（レイアウトの位置は外）: 包含矩形が変形の後の範囲を含まないと、チャンクごと飛ばして描かれない
     * （以前は変形を持つ層をカリングから外していた）。回転・拡縮・原点を含む。
     */
    @Test
    void staticTransformIntoViewIsDrawn() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}.r{height:20px}#m{width:60px;background:#f00;transform-origin:0 0;"
                + "transform:translate(40px,-1550px) rotate(12deg) scale(1.5)}</style>");
        for (int i = 0; i < 100; i++) sb.append(i == 80 ? "<div class=r id=m></div>" : "<div class=r></div>");
        sb.append("<div><span id=z></span></div>");
        try (StandaloneView v = new StandaloneView(sb.toString(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.frame(1000, b, true);
            int[] ref = reference(v, b, 1000);
            assertTrue(hasRed(ref), "前提: 変形で見えている");
            assertTrue(Arrays.equals(ref, b.pixmap().pixels()), "変形で見えている行の画素 = カリングしない全面");
            assertTrue(composed(v, new WalkMotion(false, null, MovingLayers.NONE)) < TestItems.of(v.ui()).size(),
                    "前提: 外のチャンクは飛ばしている（変形で見えている行のチャンクは飛ばさない）");
        }
    }

    private static boolean hasRed(int[] px) {
        for (int p : px) if ((p & 0xFFFFFF) == 0xFF0000) return true;
        return false;
    }

    /**
     * 見えないカード（チャンクごとカリングで飛ぶ）の目標を変えたフレームに、そのカードの補間が始まる。その前に別のカードを変えたフレーム
     * （見えないカードはたどらない）を挟んでも、補間を宣言した節の状態はシーンにある限り残る（無ければ目標から作り直して補間が始まらない）。
     */
    @Test
    void offscreenTargetChangeStartsTheTransitionWhenItHappens() {
        try (StandaloneView v = new StandaloneView(cards(600), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            v.frame(t += 16, b, true);
            v.document().getElementById("c0").setAttribute("class", "c m"); // 見えるカードの変更（見えないカードの状態の後片付けが走る）
            v.frame(t += 2000, b, true);
            v.frame(t += 16, b, true);
            Element far = v.document().getElementById("c500");
            int node = ((HtmlNode) far).nodeId();
            far.setAttribute("class", "c m");
            v.frame(t += 16, b, true);
            int[] live = CssAnimator.states(b.sessionId(), false).liveNodes(t + 1);
            assertTrue(Arrays.stream(live).anyMatch(n -> n == node), "見えないカードの補間が目標の変わったフレームに始まる: " + Arrays.toString(live));
        }
    }
}
