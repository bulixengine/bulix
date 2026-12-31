package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l4_paint.software_renderer.MotionPartialRepaintTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.CpuLayerStore;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Op;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * CPU の描画器の保つ層（BX-300。計画書 §1.20 決定 CI〜CK）: 変形・不透明度の補間で動く層を画素で保ち、動いたフレームは重ね直すだけにしても、
 * 毎フレームの画素が同じフレームを新しい描画器で一から描いた画素と一致する（祖先の切り抜き・自分のぼかしと混合・回転と拡大・層の中の色の補間・
 * 層の重なりの順の入れ替え・補間の終わり）。保つ層だけが動くフレームは層と段の中身を 1 つも描かない。
 */
class RetainedLayersTest {
    private static final int W = 400, H = 300; // MotionPartialRepaintTest.Twin と同じ大きさ

    /**
     * showcase の舞台と同じ形: 切り抜く舞台の中に、ぼかして混ぜる玉・回る板・明滅する板・角の丸い舞台の縁で切られる回る板。外に止まった文字。
     * （ぼかす層を祖先の縁で切るページは、層を保たない描き方が中身を切ってからぼかすので比べる相手にならない。保つ層は Chrome と同じく
     * ぼかしてから切る。）
     */
    static final String STAGE = "<style>body{margin:0;background:#102;font:16px sans-serif}"
            + "@keyframes spin{to{transform:rotate(360deg)}}"
            + "@keyframes drift{from{transform:translate(0,0) scale(1)}to{transform:translate(120px,40px) scale(1.35)}}"
            + "@keyframes fade{from{opacity:.2}to{opacity:1}}"
            + "#stage{position:absolute;left:10px;top:10px;width:380px;height:200px;overflow:hidden;border-radius:36px;background:#214}"
            + ".a{position:absolute;left:40px;top:20px;width:120px;height:120px;border-radius:50%;"
            + "background:radial-gradient(circle,#f39,rgba(255,51,153,0) 70%);filter:blur(8px);mix-blend-mode:screen;"
            + "animation:drift 900ms ease-in-out infinite alternate}"
            + ".s{position:absolute;left:220px;top:60px;width:70px;height:70px;background:linear-gradient(135deg,#fd7,#f71);"
            + "border-radius:12px;opacity:.8;color:#123;animation:spin 1.3s linear infinite}"
            + ".f{position:absolute;left:300px;top:150px;width:50px;height:30px;background:#3c9;animation:fade 700ms infinite alternate}"
            + ".c{position:absolute;left:330px;top:140px;width:80px;height:80px;background:#9cf;animation:spin 2s linear infinite}"
            + ".t{position:absolute;left:20px;top:230px;color:#fff}</style>"
            + "<div id=stage><div class=a></div><div class=s>spin</div><div class=f></div><div class=c></div></div><div class=t>static text over the page</div>";

    @Test
    void retainedFramesMatchAFreshRendererPixelForPixel() {
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(STAGE, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 40; i++) v.frame(t += 16, twin, true);
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertTrue(twin.partial.partialFrames() >= 36, "範囲で重ねていない: " + twin.partial.partialFrames());
        }
    }

    /**
     * 見た目は層を保たずに描いた絵と同じ（Chrome の合成と同じ形）: 層を保たない同じページ（見た目を変えない {@code backdrop-filter} を足すと
     * 層割りが空になる）と比べる。補間の始まり（姿勢が単位）は切り抜き・ぼかし・混合・不透明度まで画素で一致し、回転と拡大の途中は双一次で写した
     * 縁の差だけ（大きく違う画素がわずか）。
     */
    @Test
    void retainedLayersLookLikeDirectDrawing() {
        String direct = STAGE.replace("</style>", ".bd{position:absolute;left:0;top:290px;width:4px;height:4px;backdrop-filter:opacity(1)}</style>")
                + "<div class=bd></div>";
        for (long t : new long[]{1000, 1000 + 390}) {
            int[] kept = drawAt(STAGE, t), plain = drawAt(direct, t);
            int far = 0, maxd = 0;
            for (int i = 0; i < kept.length; i++) {
                if (i % W < 8 && i / W >= 288) continue; // 足した要素の周り
                int d = maxChannelDiff(kept[i], plain[i]);
                maxd = Math.max(maxd, d);
                if (d > 40) far++;
            }
            if (t == 1000) assertTrue(maxd <= 2, "姿勢が単位のフレームで層を保たない絵と違う（最大 " + maxd + "）");
            else assertTrue(far < kept.length / 100, "回転・拡大の途中で大きく違う画素が多い: " + far + "（最大 " + maxd + "）");
        }
    }

    private static int[] drawAt(String html, long t) {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.clock(new io.github.bulixengine.core.l1_base.primitives.Clock.Manual(t * 1_000_000L));
            v.frame(t, be, true);
            return be.pixmap().pixels().clone();
        }
    }

    private static int maxChannelDiff(int a, int b) {
        int m = 0;
        for (int s = 0; s < 32; s += 8) m = Math.max(m, Math.abs(((a >>> s) & 0xFF) - ((b >>> s) & 0xFF)));
        return m;
    }

    /** 保つ層だけが動くフレームは、層と段の中身を描かない（画素の命令が 0。重ね直すだけ）。 */
    @Test
    void framesWhereOnlyRetainedLayersMoveDrawNothing() {
        List<Integer> ops = new ArrayList<>();
        int[] count = {0};
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(STAGE, W, H, FontResolver.FALLBACK)) {
            be.probe().attach(new RasterProbe.Sink() {
                @Override public void op(Op op) { count[0]++; }
                @Override public void layer(RasterProbe.Layer kind, int[] region) { }
            });
            long t = 1000;
            for (int i = 0; i < 12; i++) {
                count[0] = 0;
                v.frame(t += 16, be, true);
                ops.add(count[0]);
            }
        }
        assertTrue(ops.get(0) > 0, "最初のフレームは描く: " + ops);
        for (int i = 2; i < ops.size(); i++) assertEquals(0, ops.get(i), "保つ層だけが動くフレームで描いた: " + ops);
    }

    /** 保つ層の中で色が動く子（層の局所で描き直す）と、層の外で色が動く項目。 */
    @Test
    void colourAnimationsInsideAndOutsideRetainedLayers() {
        String html = STAGE.replace("</style>", "@keyframes tint{from{background-color:#c33}to{background-color:#33c}}"
                + ".in{width:20px;height:20px;margin:8px;animation:tint 500ms infinite alternate}"
                + ".out{position:absolute;left:330px;top:240px;width:40px;height:30px;animation:tint 400ms infinite alternate}</style>")
                .replace("<div class=s>spin</div>", "<div class=s>spin<div class=in></div></div><div class=out></div>");
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 30; i++) v.frame(t += 16, twin, true);
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
    }

    /**
     * 画素のバイトの上限（決定 CK ④）: 大きな画面に大きな動く層が多いページは、採る順の初めの層だけを保ち（段と層のバイトの見積もりが上限に
     * 収まる）、越えた層は親の段に描く。絞った層割りでも描いた絵は新しい描画器で一から描いた絵と一致する。
     */
    @Test
    void theByteBudgetKeepsOnlyTheFirstLayers() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0;background:#fff}@keyframes spin{to{transform:rotate(360deg)}}"
                + ".b{position:absolute;width:900px;height:700px;background:rgba(51,102,204,.2);animation:spin 2s linear infinite}</style>");
        for (int i = 0; i < 30; i++) sb.append("<div class=b style='left:").append(i % 6 * 64).append("px;top:").append(i / 6 * 64).append("px'></div>");
        int bw = 1600, bh = 1200; // 画面 1 枚 7.3 MB
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(bw, bh, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(sb.toString(), bw, bh, FontResolver.FALLBACK)) {
            v.frame(1000, be, true);
            var wanted = v.ui().propertyTrees().transform.layers();
            var kept = be.retainer().afford(wanted);
            assertEquals(30, wanted.size());
            long screen = 4L * bw * bh;
            assertTrue(kept.size() > 0 && kept.size() < wanted.size(), "上限で絞っていない: " + kept.size());
            for (int i = 0; i < kept.size(); i++) assertEquals(wanted.key(wanted.byPriority(i)), kept.key(i), "採る順の初めから残す #" + i);
            v.frame(1016, be, true);
            long held = be.retainer().heldBytes();
            assertTrue(held > 0 && held + screen <= CpuLayerStore.MAX_BYTES, "持っている画素が上限を越える: " + held);
        }
        String small = sb.toString();
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(small, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 10; i++) v.frame(t += 16, twin, true);
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
    }

    /**
     * 根の段が毎フレーム全面（塗りの色の変化・ぼかしたグループの中の動く項目。showcase のオーロラと同じ形）でも、保つ層の中身は層の範囲で
     * 描き直す: 層の中で色が動く子を描き直し続け、止まった中身は描かない（層を足しても 1 フレームに描く命令は色の動く子の分しか増えない）。
     */
    @Test
    void layerRangesAreCollectedWhileTheRootIsFull() {
        String root = "<style>html{background:#123}body{margin:0}@keyframes spin{to{transform:rotate(360deg)}}"
                + "@keyframes tint{from{background-color:#c33}to{background-color:#33c}}"
                + "#g{position:absolute;left:10px;top:10px;width:150px;height:120px;filter:blur(6px)}"
                + "#g i{display:block;width:60px;height:60px;margin:20px;background:#f93;animation:spin 900ms linear infinite}"
                + "#k{position:fixed;left:200px;top:60px;width:150px;height:120px;background:#eee;animation:spin 2s linear infinite}"
                + "#k u{display:block;width:30px;height:8px;margin:2px 2px 2px 110px;background:#579}" // 色の動く子と別のタイルの列
                + "#k b{display:block;width:40px;height:20px;margin:4px;animation:tint 300ms infinite alternate}</style><div id=g><i></i></div>";
        String still = "<u></u>".repeat(10);
        String withLayer = root + "<div id=k><b></b>" + still + "</div>";
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(withLayer, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 20; i++) {
                twin.partial.clearColor(i % 2 == 0 ? 0xFF000000 : 0xFF000001); // 塗りの色の変化: 根は走査の前から全面（頁の背景が覆うので見えない）
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
        int with = opsPerFrame(withLayer), without = opsPerFrame(root + "<div id=k><b></b></div>");
        assertTrue(with <= without + 2, "根が全面のフレームで保つ層の止まった中身を描いた: 層あり " + with + " / 止まった中身なし " + without);
    }

    /** 落ち着いた後の 1 フレームに描く画素の命令の数（中央値。根は毎フレーム全面）。 */
    private static int opsPerFrame(String html) {
        return opsPerFrame(html, (v, i) -> { });
    }

    /** 同じ。各フレームの前に {@code before}（ビューとフレームの番号）を呼ぶ。 */
    private static int opsPerFrame(String html, java.util.function.BiConsumer<StandaloneHost, Integer> before) {
        int[] count = {0};
        List<Integer> ops = new ArrayList<>();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            be.probe().attach(new RasterProbe.Sink() {
                @Override public void op(Op op) { count[0]++; }
                @Override public void layer(RasterProbe.Layer kind, int[] region) { }
            });
            long t = 1000;
            for (int i = 0; i < 9; i++) {
                before.accept(v, i);
                count[0] = 0;
                v.frame(t += 16, be, true);
                if (i >= 2) ops.add(count[0]);
            }
        }
        ops.sort(Integer::compare);
        return ops.get(ops.size() / 2);
    }

    /**
     * {@code will-change} の層（BX-297）を利用者の Java の口がスタイルで動かす（変形と不透明度。補間は無い）: シーンの層は作り直されるが、子の
     * チャンクを使い回し自分の命令が姿勢だけ違うので、層の中身を描き直さず重ね直すだけ（描くのは前と今の範囲に掛かる根の段の項目）。画素の大きさも
     * 変形に依らない（自分の変形の前の範囲）。絵は毎フレーム新しい描画器で一から描いた絵と一致する。印の無い同じページは毎フレーム中身を描く。
     */
    @Test
    void javaStyleMovesOfWillChangeLayersOnlyComposite() {
        String page = "<style>body{margin:0;background:#eef;font:12px sans-serif}"
                + "#k{position:absolute;left:40px;top:30px;width:180px;height:200px;background:#fff;border-radius:12px;"
                + "transform:translate(1px,1px);opacity:.95;%s}"
                + "#k p{margin:2px;background:linear-gradient(90deg,#fde,#def);border-radius:5px}"
                + ".s{position:absolute;left:260px;top:30px;width:120px;height:200px;background:#cde}</style>"
                + "<div id=k>" + "<p>retained text line here</p>".repeat(10) + "</div><div class=s>still text</div>";
        java.util.function.BiConsumer<StandaloneHost, Integer> move = (v, i) -> {
            if (i == 0) return;
            v.ui().findNode("k").setStyleProperty("transform", "translate(" + (i * 7) + "px," + (i * 3) + "px) rotate(" + i + "deg)");
            v.ui().findNode("k").setStyleProperty("opacity", String.valueOf(0.9f - i * 0.05f));
        };
        String hinted = page.formatted("will-change:transform, opacity");
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(hinted, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 10; i++) {
                move.accept(v, i);
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
        int with = opsPerFrame(hinted, move), without = opsPerFrame(page.formatted("color:#000"), move);
        assertTrue(without > 150, "比べる基準（印なし）が中身を描いていない: " + without);
        assertTrue(with * 5 < without, "スタイルで動かした will-change の層の中身を描いた: 印あり " + with + " / 印なし " + without);
    }

    /**
     * 色の行列のフィルター（{@code grayscale}）を持つ {@code will-change} の層をスタイルで動かす: フィルターは同じ値なので、中身を描き直さず重ね直す
     * だけ。以前は作り直した層のフィルターの行列（配列）を参照で比べ、毎回中身を全部描き直した（BX-322 ⑥）。
     */
    @Test
    void sameColorMatrixFiltersAreTheSameContent() {
        String page = "<style>body{margin:0;background:#eef;font:12px sans-serif}"
                + "#k{position:absolute;left:40px;top:30px;width:180px;height:200px;background:#fff;filter:grayscale(1);%s}"
                + "#k p{margin:2px;background:linear-gradient(90deg,#fde,#def)}</style>"
                + "<div id=k>" + "<p>retained text line here</p>".repeat(10) + "</div>";
        java.util.function.BiConsumer<StandaloneHost, Integer> move = (v, i) -> {
            if (i > 0) v.ui().findNode("k").setStyleProperty("transform", "translate(" + (i * 7) + "px," + (i * 3) + "px)");
        };
        int with = opsPerFrame(page.formatted("will-change:transform"), move), without = opsPerFrame(page.formatted("color:#000"), move);
        assertTrue(without > 30, "比べる基準（印なし）が中身を描いていない: " + without);
        assertTrue(with * 5 < without, "同じ色の行列のフィルターの層の中身を描き直した: 印あり " + with + " / 印なし " + without);
    }

    /**
     * 両方向を切る {@code will-change} の層の角丸だけをスタイルで変える（層は自分を描かない）: 子を切る形が変わるので中身を描き直し、一から描いた
     * 絵と一致する。以前は自分の命令と子のチャンクが同じなので同じ中身とみなし、前の角のまま重ねた（BX-322 ⑥）。
     */
    @Test
    void radiusChangeOfAClippingLayerRepaintsItsContent() {
        String html = "<style>body{margin:0;background:#eef}#k{position:absolute;left:40px;top:30px;width:160px;height:160px;overflow:hidden;"
                + "will-change:transform}#k div{height:160px;background:#c33}</style><div id=k><div></div></div>";
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 6; i++) {
                if (i >= 2) v.ui().findNode("k").setStyleProperty("border-radius", (i * 12) + "px");
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
    }

    /** 保つ層の中のスクロールコンテナがスクロールする（量はシーンの外の動的な値）: 層の中身を描き直す。 */
    @Test
    void scrollingInsideARetainedLayerRepaintsTheLayer() {
        String html = "<style>body{margin:0;background:#fff;font:13px sans-serif}@keyframes bob{from{transform:translateY(0)}to{transform:translateY(20px)}}"
                + "#m{position:absolute;left:40px;top:30px;width:160px;height:120px;background:#eef;animation:bob 800ms linear infinite alternate}"
                + "#sc{margin:10px;height:90px;overflow:auto}#sc div{height:24px;margin:2px;background:#c63;color:#fff}</style>"
                + "<div id=m><div id=sc><div>one</div><div>two</div><div>three</div><div>four</div><div>five</div><div>six</div></div></div>";
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 4; i++) v.frame(t += 16, twin, true);
            for (int i = 1; i <= 6; i++) {
                v.ui().scrollState().setScroll(v.root().getNodeById("sc"), 0f, i * 12f);
                v.ui().requestScrollReposition();
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
    }

    /**
     * 保つ層の後に描く、層と重なる {@code mix-blend-mode} の要素（根の重ねの文脈）: 段に分けても、層と前の段の絵の上で混ぜる（層を保たない絵と
     * 同じ）。整数の平行移動の時刻で比べる（保った画素を写さずに読む）。
     */
    @Test
    void blendModesAfterARetainedLayerBlendWithWhatIsBelow() {
        String html = "<style>body{margin:0;background:#246}@keyframes slide{from{transform:translateX(0)}to{transform:translateX(100px)}}"
                + "#m{position:absolute;left:40px;top:40px;width:120px;height:80px;background:#fc3;animation:slide 1s linear infinite}"
                + "#b{position:absolute;left:60px;top:60px;width:200px;height:100px;background:#3cf;mix-blend-mode:difference}</style>"
                + "<div id=m></div><div id=b></div>";
        int[] kept = drawAt(html, 1000, 1100, true), plain = drawAt(html, 1000, 1100, false);
        int maxd = 0;
        for (int i = 0; i < kept.length; i++) maxd = Math.max(maxd, maxChannelDiff(kept[i], plain[i]));
        assertTrue(maxd <= 2, "混ぜる要素が層を保たない絵と違う（最大 " + maxd + "）");
    }

    /** {@code times} の順に描いた最後の画素（{@code retain} で層を保つか切り替える）。 */
    private static int[] drawAt(String html, long t0, long t1, boolean retain) {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false).retainLayers(retain);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            var clock = new io.github.bulixengine.core.l1_base.primitives.Clock.Manual(t0 * 1_000_000L);
            v.clock(clock);
            v.frame(t0, be, true);
            clock.advanceMillis(t1 - t0);
            v.frame(t1, be, true);
            return be.pixmap().pixels().clone();
        }
    }

    /** 保つ層の重なりの順が入れ替わる（段の区切りが変わる）フレームと、補間が終わって層を出るフレーム。 */
    @Test
    void reorderingAndLeavingLayersStayCorrect() {
        String html = STAGE.replace("</style>", "@keyframes hop{from{transform:translateX(0)}to{transform:translateX(90px)}}"
                + ".h{position:absolute;left:150px;top:100px;width:60px;height:60px;background:#39f;animation:hop 200ms linear 1}</style>")
                .replace("<div class=f></div>", "<div class=f></div><div class=h id=h></div>");
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 6; i++) v.frame(t += 16, twin, true);
            v.root().getNodeById("h").setAttribute("style", "z-index:-1"); // 舞台の中の重なりの順が変わる
            for (int i = 0; i < 20; i++) v.frame(t += 16, twin, true); // 200ms の補間が終わって層を出る
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
    }

    /**
     * ホバーが 2 つのボタンを毎フレーム行き来する（costGate の hover と同じ形）: 変形の遷移が始まり直しても、走っている補間の重ねの文脈
     * （BX-306）で 2 つのボタンは往きも戻りも重ねの文脈のまま描く順が変わらず、段を全面で描き直さない（以前は戻る遷移のボタンを流れの中で描き、
     * 保つ層の並びが毎フレーム変わって段を全面で描き直した）。絵は毎フレーム新しい描画器で一から描いた絵と一致し、止まった中身は描き直さない。
     */
    @Test
    void hoverTogglingTransitionsKeepTheLayerOrder() {
        String root = "<style>html{background:#123}body{margin:0;font:14px sans-serif}@keyframes spin{to{transform:rotate(360deg)}}"
                + "@keyframes tint{from{background-color:#c33}to{background-color:#33c}}"
                + ".b{display:block;margin:8px;width:120px;padding:6px;background:#345;color:#fff;transition:transform .25s ease,background-color .25s}"
                + ".b:hover{transform:scale(1.04) translateY(-2px);background-color:#46e}"
                + "#k{position:absolute;left:200px;top:60px;width:150px;height:120px;background:#eee;animation:spin 2s linear infinite}"
                + "#k u{display:block;width:30px;height:8px;margin:2px 2px 2px 110px;background:#579}"
                + "#k i{display:block;width:40px;height:20px;margin:4px;animation:tint 300ms infinite alternate}</style>"
                + "<div id=b1 class=b>one</div><div id=b2 class=b>two</div>";
        String withLayer = root + "<div id=k><i></i>" + "<u></u>".repeat(10) + "</div>";
        java.util.function.BiConsumer<StandaloneHost, Integer> hover = (v, i) ->
                v.ui().edits().hover(v.root().getNodeById(i % 2 == 0 ? "b1" : "b2"));
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(withLayer, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            long full = 0;
            for (int i = 0; i < 30; i++) {
                if (i == 6) full = twin.partial.fullFrames();
                hover.accept(v, i);
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertEquals(0, twin.partial.fullFrames() - full, "ホバーの往復で段を全面で描き直した");
        }
        int with = opsPerFrame(withLayer, hover), without = opsPerFrame(root + "<div id=k><i></i></div>", hover);
        assertTrue(with <= without + 2, "ホバーの往復で保つ層の止まった中身を描いた: 層あり " + with + " / 止まった中身なし " + without);
    }

    /**
     * ホバーが格子のカードを次々に移る（カードの変形の遷移が始まり終わるので、保つ層が毎フレームのように出入りする。costGate・memgate の
     * card-grid と同じ形。カードは overflow:hidden の切り取りを持つ）: 層の出入りは前と今の動く範囲・抜けた層の範囲だけを描き直し、根を全面に
     * しない（BX-313F。以前は層が出入りするたびに全面）。動く範囲の外のタイルは段の併合の形に依らず同じ画素（段を続けて描く）なので、絵は毎フレーム
     * 新しい描画器で一から描いた絵と一致する。
     */
    @Test
    void layersEnteringAndLeavingRepaintOnlyTheirRanges() {
        StringBuilder cards = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            cards.append("<div class=card id=c").append(i).append("><b>card ").append(i).append("</b><p>a few words of text</p></div>");
        }
        String html = "<style>html{background:#eef}body{margin:0;font:12px sans-serif}"
                + "#g{display:flex;flex-wrap:wrap;gap:8px;padding:10px}"
                + ".card{width:80px;height:70px;background:rgba(255,255,255,.85);border-radius:8px;overflow:hidden;box-shadow:0 1px 3px rgba(0,0,0,.3);"
                + "transition:transform .1s}.card:hover{transform:translateY(-3px)}"
                + ".t{position:absolute;left:0;top:250px;width:400px;height:40px;background:rgba(40,60,120,.5)}</style>"
                + "<div id=g>" + cards + "</div><div class=t>static band</div>";
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            v.frame(t, twin, true);
            long full = twin.partial.fullFrames();
            for (int i = 0; i < 48; i++) {
                if (i % 3 == 0) v.ui().edits().hover(v.root().getNodeById("c" + (i / 3) % 12));
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertTrue(twin.partial.retainer().fullRedraws() > 0, "前提: カードを層にした");
            assertTrue(twin.partial.fullFrames() - full <= 2, "層の出入りで根を全面で描き直した: " + (twin.partial.fullFrames() - full) + " / 48");
        }
    }

    /**
     * バイトの上限で層が抜ける（シーンの違いを伴わない）: 隅で跳び続ける（1 フレームに 125px 動く）深い層を保っている所へ、浅い大きな層が 30 枚動き始めて上限を越え、深い層は
     * 採る順の最後なので保たれなくなる。抜けた層を前のフレームに重ねた所は、層の錨の記録（根の段の座標）と、層の出入りのフレームに足す前の
     * 動く範囲（RetainedLayers#begin）で根の段を描き直す（抜けた層の中の記録は層の座標なので使わない。BX-313F）。絵は毎フレーム新しい描画器で
     * 一から描いた絵と一致する。
     */
    @Test
    void aLayerDroppedByTheByteBudgetLeavesNoTrace() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0;background:#fff}@keyframes spin{to{transform:rotate(360deg)}}"
                + ".b{position:absolute;width:900px;height:700px;background:rgba(51,102,204,.2)}.go .b{animation:spin 2s linear infinite}"
                + "@keyframes jump{from{transform:translateY(0)}to{transform:translateY(-500px)}}"
                + "#a{position:absolute;left:1450px;top:1040px;width:140px;height:140px}#a i{display:block;width:100px;height:40px;margin:50px 20px;"
                + "background:#c33;animation:jump 64ms linear infinite}</style><div id=a><div><i></i></div></div><div id=s>");
        for (int i = 0; i < 30; i++) sb.append("<div class=b style='left:").append(i % 6 * 64).append("px;top:").append(i / 6 * 64).append("px'></div>");
        sb.append("</div>");
        int bw = 1600, bh = 1200;
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(bw, bh, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(sb.toString(), bw, bh, FontResolver.FALLBACK)) {
            long t = 1000;
            StringBuilder report = new StringBuilder();
            int keptBefore = 0, keptAfter = 0;
            for (int i = 0; i < 8; i++) {
                if (i == 4) v.root().getNodeById("s").setAttribute("class", "go");
                v.frame(t += 16, be, true);
                if (i == 3) keptBefore = be.retainer().heldKeys().length;
                if (i == 7) keptAfter = be.retainer().heldKeys().length;
                int[] got = be.pixmap().pixels();
                try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(bw, bh, 1f).promoteByCost(false)) {
                    v.frame(t, fresh, true);
                    int[] want = fresh.pixmap().pixels();
                    int diff = 0, first = -1;
                    for (int k = 0; k < want.length; k++) if (want[k] != got[k] && diff++ == 0) first = k;
                    if (diff > 0) report.append("\n  frame ").append(i).append(": ").append(diff).append(" 画素（最初は ").append(first % bw).append(',').append(first / bw).append('）');
                }
            }
            assertEquals(1, keptBefore, "前提: 隅の層だけを保つ");
            assertTrue(keptAfter > 1 && keptAfter < 31, "前提: 上限で絞った: " + keptAfter);
            if (!report.isEmpty()) fail("全面描画と違う:" + report);
        }
    }
}

