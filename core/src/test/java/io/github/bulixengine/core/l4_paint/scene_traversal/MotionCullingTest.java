package io.github.bulixengine.core.l4_paint.scene_traversal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-236・BX-282・BX-283: 補間の宣言だけではカリングから外さず、外すのは property tree に曲線を持つ節から根まで（{@code MovingLayers}。変形の木が
 * 作るときに 1 度だけ作る値を {@link WalkMotion} が読む）だけ。補間の始まりはスタイルの解決の段が決めるので、走査は「始まりうる層」を探さない。
 *
 * <ul>
 *   <li>宣言だけのカードの格子は、同じシーンのフレーム（スクロール）で見えるチャンクだけを組む（以前は宣言で全部を組んだ）。</li>
 *   <li>動いている節は包含矩形（静的な変形と変形の前の範囲）の外を通っても描く（画素が同じ描画器で全部を組んだ絵と一致）。</li>
 *   <li>見えない節の目標が変わったフレームに補間が始まる（見えないまま後で見えたときに始まるのではない）。</li>
 *   <li>静的な変形は包含矩形に入り、1 つの塊の流れ（flex・grid・表）はシーンで 32 個ずつのチャンクに分ける（{@code SceneEmitter}）。</li>
 *   <li>BX-237・BX-282: シーンを組み直したフレームでも、範囲の外で組むのは動いている節だけ（分けたチャンクは毎回新しい実体）。描き直す
 *   範囲が空のフレームでも、スタイルが変われば補間は始まる。</li>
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
    private static int composed(StandaloneHost v, WalkMotion motion) {
        RenderFrame f = v.ui().renderFrame(null, null, 0L);
        SceneTraversal t = new SceneTraversal(W, H, f.scene().keyframes());
        int[] n = {0};
        t.walk(f.scene().scene(), f.scene().properties(), new float[]{0f, 0f, W, H}, new SceneTraversal.Visitor() {
            @Override public void anchor(WalkAnchor a) { n[0]++; }
            @Override public void item(io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem item, WalkAnchor parent, boolean mask) { n[0]++; }
        }, motion);
        return n[0];
    }

    @Test
    void idleDeclaredTransitionsAreCulledOnUnchangedFrames() {
        try (StandaloneHost v = new StandaloneHost(cards(600), W, H, FontResolver.FALLBACK)) {
            assertTrue(v.ui().renderFrame(null, null, 0L).scene() != null);
            int all = TestItems.of(v.ui()).size();
            int same = composed(v, WalkMotion.NONE);
            assertTrue(same * 10 < all, "補間の宣言だけでは組まない（見えるチャンクだけ）: " + same + " / 全部 " + all);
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
        try (StandaloneHost v = new StandaloneHost(sb.toString(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            int all = TestItems.of(v.ui()).size();
            int culled = composed(v, WalkMotion.NONE);
            assertTrue(culled * 10 < all, "見えるチャンクだけ: " + culled + " / " + all);
            assertTrue(Arrays.equals(reference(v, b, t), b.pixmap().pixels()), "画素 = カリングしない全面");
            for (int i = 0; i < 6; i++) {
                v.input().scrolling().wheel(20, 20, 0, -7); // 文書を下へ
                v.frame(t += 16, b, true);
                assertTrue(Arrays.equals(reference(v, b, t), b.pixmap().pixels()), "スクロール後の画素 = カリングしない全面: " + i);
            }
        }
    }

    /**
     * BX-237: 1 つの塊の流れ（flex）を分けたチャンクはシーンを組み直すたびに新しい実体になる（デモの {@code CatalogApp} の毎秒の更新）。
     * それでも範囲の外で組むのは、補間を宣言し前と違う実体の層（目標が変わったカード）だけで、前と同じ実体のカードは組まない（以前はチャンクが
     * 違えば中のカードを全部組み、作り直しのフレームが約 110 ms だった）。目標が変わった見えないカードの補間はそのフレームに始まり、画素は
     * カリングしない全面と同じ。
     */
    @Test
    void rebuiltFlexChunksComposeOnlyChangedLayersOutsideTheView() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}#l{display:flex;flex-wrap:wrap;gap:4px}.c{width:50px;height:30px;background:#cde;"
                + "transition:transform 1s linear}.c.m{transform:translateY(10px)}</style><div id=l>");
        for (int i = 0; i < 600; i++) sb.append("<div class=c id=c").append(i).append("></div>");
        sb.append("</div><div><span id=z></span></div>");
        try (StandaloneHost v = new StandaloneHost(sb.toString(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            v.frame(t += 16, b, true);
            SceneLayer before = v.ui().renderFrame(null, null, t).scene().scene().root;
            Element far = v.document().getElementById("c500");
            int node = ((HtmlNode) far).nodeId();
            far.setAttribute("class", "c m");
            v.frame(t += 16, b, true);
            int[] live = anchorsMovingAt(v, t + 1);
            assertTrue(Arrays.stream(live).anyMatch(n -> n == node), "見えないカードの補間が目標の変わったフレームに始まる: " + Arrays.toString(live));
            assertTrue(Arrays.equals(reference(v, b, t), b.pixmap().pixels()), "画素 = カリングしない全面");
            SceneLayer after = v.ui().renderFrame(null, null, t).scene().scene().root;
            assertTrue(before != after && before.children.chunks[0] != after.children.chunks[0], "前提: シーンを組み直した");
            int changed = composed(v, new WalkMotion(v.ui().renderFrame(null, null, t).scene().properties().transform.unculled()));
            int quiet = composed(v, WalkMotion.NONE);
            assertTrue(changed <= quiet + 160, "動いていないカードは、チャンクが新しい実体でも組まない: " + changed + " / 見える分 " + quiet);
        }
    }

    /**
     * BX-237 で見つけた欠陥: 見えない節の目標だけが変わったフレームは、CPU の描画器が描き直す範囲をビューポートに収めると空になり、走査器が
     * 走査ごと飛ばしていた（描画器の {@code beginWalk} が偽。範囲そのものはビューポートの外の矩形で空でないので、前の描画を持ち続ける描画先は
     * {@code needsRepaint} が真で描く。それも確かめる）。補間はそのフレームに始まらず、
     * 後でその節をたどったとき（スクロールで見えたとき）に遅れて始まった。ほかに動いている補間があると範囲が空にならず見えなかった
     * （{@link #offscreenTargetChangeStartsTheTransitionWhenItHappens} は見えるカードの補間の途中で変える）。
     */
    @Test
    void offscreenOnlyChangeStartsTheTransitionEvenWithNothingToRepaint() {
        try (StandaloneHost v = new StandaloneHost(cards(600), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            v.frame(t += 16, b, true);
            Element far = v.document().getElementById("c500");
            int node = ((HtmlNode) far).nodeId();
            far.setAttribute("class", "c m");
            v.frame(t += 16, b, true);
            int[] live = anchorsMovingAt(v, t + 1);
            assertTrue(Arrays.stream(live).anyMatch(n -> n == node), "見えない節だけが変わったフレームに補間が始まる: " + Arrays.toString(live));
            v.frame(t += 3000, b, true); // 補間（1 秒）は終わっている
            assertTrue(v.scrollToAnchor("c500"), "前提: スクロールして見せる");
            v.frame(t += 16, b, true);
            int[] after = anchorsMovingAt(v, t + 1);
            assertTrue(Arrays.stream(after).noneMatch(n -> n == node), "見えたときに遅れて補間が始まらない: " + Arrays.toString(after));
        }
    }

    /** 描画器 {@code b} と同じ補間の状態で、新しい描画器がカリングせずに全面に描いた画素。 */
    private static int[] reference(StandaloneHost v, SoftwareRenderBackend b, long t) {
        v.ui().setPaintOffset("z", 0.5f, 0f); // 利用者の平行移動: 全部を組む（中身の無い節なので絵は同じ）
        try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f)) {
            fresh.render(v.ui().renderFrame(null, null, t));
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
        try (StandaloneHost v = new StandaloneHost(sb.toString(), W, H, FontResolver.FALLBACK);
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
     * BX-283 で見つけた欠陥: キーフレームの {@code forwards} で終わった後も静的な位置の外（ビューポートの中）に止まる行。曲線は終わっても
     * property tree に残るが、走査器はいま動いている節だけをカリングから外していたので、チャンクごと飛ばして描かなかった（当たり判定は曲線を持つ
     * 節の全部を外していた）。外す層の列は曲線を持つ節から根までの 1 つの値で、走査器・当たり判定・描き直す範囲が同じ値を読む。
     */
    @Test
    void forwardsFilledAnimationOutsideTheStaticBoundsIsDrawnAfterItEnds() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}.r{height:20px}@keyframes up{to{transform:translateY(-1550px)}}"
                + "#m{background:#f00;animation:up 100ms linear forwards}</style>");
        for (int i = 0; i < 100; i++) sb.append(i == 80 ? "<div class=r id=m></div>" : "<div class=r></div>");
        sb.append("<div><span id=z></span></div>");
        try (StandaloneHost v = new StandaloneHost(sb.toString(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            v.frame(t += 16, b, true);
            v.frame(t += 1000, b, true); // 終わっている（forwards で止まる）
            assertEquals(0, anchorsMovingAt(v, t).length, "前提: もう動いていない");
            assertTrue(v.ui().propertyTrees().transform.motion().size() > 0, "前提: 止まった曲線は残る");
            int[] ref = reference(v, b, t);
            assertTrue(hasRed(ref), "前提: 止まった変形で見えている");
            try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f)) {
                fresh.render(v.ui().renderFrame(null, null, t));
                assertTrue(Arrays.equals(ref, fresh.pixmap().pixels()), "止まった変形の行の画素 = カリングしない全面");
            }
        }
    }

    /**
     * 静的な変形でビューポートへ持ってきた行（レイアウトの位置は外）: 包含矩形が変形の後の範囲を含まないと、チャンクごと飛ばして描かれない
     * （以前は変形を持つ層をカリングから外していた）。回転・拡縮・原点を含む。
     */
    @Test
    void staticTransformIntoViewIsDrawn() {
        // 変形した行はビューポートのスクロールの窓（見える範囲に先読みの帯を足した所。BX-356）の中に置く: 帯を超えて窓へ入る塗りは帯に入るまで
        // 描かない（SceneWindows。内側のスクロールの箱と同じ）。ここで確かめるのは描く範囲のカリング（窓の中で、見える範囲の外のチャンクを飛ばす）
        StringBuilder sb = new StringBuilder("<style>body{margin:0}.r{height:20px}#m{width:60px;background:#f00;transform-origin:0 0;"
                + "transform:translate(40px,-450px) rotate(12deg) scale(1.5)}</style>");
        for (int i = 0; i < 100; i++) sb.append(i == 25 ? "<div class=r id=m></div>" : "<div class=r></div>");
        sb.append("<div><span id=z></span></div>");
        try (StandaloneHost v = new StandaloneHost(sb.toString(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.frame(1000, b, true);
            int[] ref = reference(v, b, 1000);
            assertTrue(hasRed(ref), "前提: 変形で見えている");
            assertTrue(Arrays.equals(ref, b.pixmap().pixels()), "変形で見えている行の画素 = カリングしない全面");
            assertTrue(composed(v, WalkMotion.NONE) < TestItems.of(v.ui()).size(),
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
        try (StandaloneHost v = new StandaloneHost(cards(600), W, H, FontResolver.FALLBACK);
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
            int[] live = anchorsMovingAt(v, t + 1);
            assertTrue(Arrays.stream(live).anyMatch(n -> n == node), "見えないカードの補間が目標の変わったフレームに始まる: " + Arrays.toString(live));
        }
    }

    /** 時刻 {@code t} に動いている錨の節（錨の変形の補間は論理の側が始め、property tree の動いている値に入る。BX-281）。 */
    private static int[] anchorsMovingAt(StandaloneHost v, long t) {
        MotionFrame m = v.ui().propertyTrees().transform.motion();
        return java.util.stream.IntStream.range(0, m.size()).filter(i -> m.curveAt(i).activeAt(t))
                .map(i -> MotionFrame.handleOf(m.keyAt(i))).distinct().sorted().toArray();
    }
}
