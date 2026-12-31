package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l4_paint.software_renderer.MotionPartialRepaintTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.CpuLayerStore;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.RetainedLayers;
import io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor.TileSurface;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * 保つ画素の置き場（BX-301。計画書 §3.5d）: 段は描いた範囲の大きさだけ画素を持ち、画面の大きさの作業用の画素 1 枚に描いてから移す。保つ層は
 * 画面に見える窓だけを画素にし、窓が格子をまたげば描き直す。層自身のフィルターは画素にその場でかける。どの形でも、差分で描いた絵は同じフレームを
 * 新しい描画器で一から描いた絵と画素で一致し（{@link MotionPartialRepaintTest.Twin}）、窓とフィルターは層を保たない描き方と同じ絵になる。
 */
class RetainedPixelsTest {
    private static final int W = 400, H = 300; // MotionPartialRepaintTest.Twin と同じ大きさ

    /**
     * 頁の背景の無い面に、描く順で保つ層の間に小さな止まった箱を挟む（段ごとに小さな範囲）。最初の段は、離れた 2 つの色の動く箱の間に止まった
     * 箱を持つ（1 フレームの描き直す範囲が 2 か所に分かれ、描いた範囲の外接矩形の中に前のままの画素がある）。2 つ目の段は止まった箱を 2 つ持ち、
     * 片方が描き直す範囲の外のもう片方から離れた所へ動くと、段の画素を作り直して前の画素を写す。前のままの画素は回る層の下にあり、毎フレーム
     * 重ね直す範囲に入る（段の画素が壊れていれば画面に出る）。
     */
    private static final String SPARSE = "<style>html,body{margin:0;background:transparent}@keyframes spin{to{transform:rotate(360deg)}}"
            + "@keyframes tint{from{background-color:rgba(200,50,50,.6)}to{background-color:rgba(50,50,200,.9)}}"
            + ".m{position:absolute;width:40px;height:40px;background:#36c;animation:spin 1s linear infinite}"
            + ".s{position:absolute;width:24px;height:16px;background:#c63}"
            + ".c{position:absolute;width:20px;height:20px;animation:tint 300ms infinite alternate}</style>"
            + "<div class=c style='left:4px;top:150px'></div><div class=s style='left:180px;top:150px'></div><div class=c style='left:340px;top:150px'></div>"
            + "<div class=s id=s0 style='left:10px;top:10px'></div><div class=m style='left:60px;top:40px'></div>"
            + "<div class=s id=s1 style='left:330px;top:190px'></div><div class=s style='left:290px;top:52px'></div><div class=m style='left:150px;top:120px'></div>"
            + "<div class=s id=s2 style='left:300px;top:220px'></div><div class=m style='left:280px;top:60px'></div>"
            + "<div class=s id=s3 style='left:30px;top:250px'></div>";

    @Test
    void segmentsHoldOnlyTheirDrawnTilesAndSquashUnderStillLayers() {
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(SPARSE, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 8; i++) v.frame(t += 16, twin, true);
            RetainedSegments segs = twin.partial.retainer().cpu().segments();
            assertTrue(segs.count() >= 4, "保つ層の間の段: " + segs.count());
            // 止まった箱はどれも、下の回る層の動く範囲から離れている: 全部が最初の段のタイルへ併合され、後の段はタイルを持たない
            for (int e = 1; e < segs.count(); e++) {
                TileSurface s = segs.surface(e);
                assertEquals(0, s.filledTiles() + s.solidTiles(), "段 " + e + " が併合されていない");
            }
            TileSurface first = segs.surface(0);
            assertTrue(first.filledTiles() > 0 && first.filledTiles() <= 12, "最初の段のタイルが描いた所より多い: " + first.filledTiles());
            long screen = 4L * W * H;
            assertTrue(segs.bytes() <= screen + 12L * 4 * TileSurface.AREA, "段の画素が描いたタイルと作業用の画素 1 枚を越える: " + segs.bytes());
            // 止まった箱が別の所へ動く・動く層が増える（形が変わったフレームは全面）: 差分の絵は一から描いた絵と一致し続ける
            v.root().getNodeById("s1").setAttribute("style", "left:20px;top:190px");
            for (int i = 0; i < 4; i++) v.frame(t += 16, twin, true);
            v.root().getNodeById("s3").setAttribute("class", "s m");
            for (int i = 0; i < 3; i++) v.frame(t += 16, twin, true);
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertEquals(0, twin.partial.retainer().escapes(), "層が動く範囲の見積もりの外へ出た");
        }
        // 併合しない絵との差は丸めだけ
        for (long dt : new long[]{0, 130}) {
            int[] squashed = drawAt(SPARSE, 1000, 1000 + dt, true, true), apart = drawSquash(SPARSE, 1000, 1000 + dt, false);
            assertTrue(maxDiff(squashed, apart) <= 1, "併合した段の絵が分けて持った絵と違う（最大 " + maxDiff(squashed, apart) + "）");
        }
    }

    /**
     * 回る層の上に重なる止まった札（描く順で後）: 札のタイルは下の層の動く範囲に掛かるので最初の段へ併合せず、層の上に描く（併合すると層の下に
     * 隠れる）。札から離れたタイルだけが併合される。
     */
    @Test
    void stillPartsAboveAMovingLayerStayAboveIt() {
        String html = "<style>html,body{margin:0;background:#fff}@keyframes spin{to{transform:rotate(360deg)}}"
                + ".m{position:absolute;left:100px;top:90px;width:90px;height:90px;background:#36c;animation:spin 1s linear infinite}"
                + ".tag{position:absolute;width:50px;height:20px;background:#d22}</style>"
                + "<div class=m></div><div class=tag style='left:120px;top:125px'></div><div class=tag style='left:320px;top:240px'></div>";
        for (long dt : new long[]{0, 90, 230}) {
            int[] squashed = drawSquash(html, 1000, 1000 + dt, true), apart = drawSquash(html, 1000, 1000 + dt, false);
            int[] plain = drawAt(html, 1000, 1000 + dt, false, true);
            assertTrue(maxDiff(squashed, apart) <= 1, "併合で札が層の下へ回った（" + dt + " ms 後。最大 " + maxDiff(squashed, apart) + "）");
            assertTrue(maxDiff(squashed, plain) <= 2, "層を保たない絵と違う（" + dt + " ms 後。最大 " + maxDiff(squashed, plain) + "）");
            assertEquals(0xFFDD2222, squashed[135 * W + 145], "札が見えない");
        }
    }

    /** 画面よりずっと長い層（showcase の流れる帯と同じ形）が動いて窓の格子を何度もまたぐ。 */
    private static final String MARQUEE = "<style>body{margin:0;background:#123}"
            + "@keyframes slide{from{transform:translateX(0)}to{transform:translateX(-2400px)}}"
            + ".run{position:absolute;left:0;top:40px;width:3000px;height:60px;"
            + "background:repeating-linear-gradient(90deg,#f33 0,#f33 37px,#3cf 37px,#3cf 90px);animation:slide 2s linear infinite}"
            + ".k{position:absolute;left:20px;top:160px;width:120px;height:40px;background:#fc3}</style><div class=run></div><div class=k></div>";

    @Test
    void longLayersAreDrawnThroughAWindowThatFollowsThem() {
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(MARQUEE, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            long most = 0;
            for (int i = 0; i < 40; i++) { // 1 フレームに 19 px 動く: 窓は格子を何度もまたぐ
                v.frame(t += 16, twin, true);
                most = Math.max(most, layerBytes(twin.partial.retainer()));
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            long full = 4L * 3004 * 64;
            assertTrue(most > 0 && most < full / 2, "層の画素が窓に絞られていない: " + most + " / 包含矩形 " + full);
        }
        // 窓が中身を切っていない: 整数の平行移動の時刻（2 s で 2400 px = 1 ms に 1.2 px。5 ms ごとに整数）は層を保たない絵と一致
        for (long dt : new long[]{0, 500, 1250}) {
            int[] kept = drawAt(MARQUEE, 1000, 1000 + dt, true, true), plain = drawAt(MARQUEE, 1000, 1000 + dt, false, true);
            assertTrue(maxDiff(kept, plain) <= 2, "窓で描いた層が層を保たない絵と違う（" + dt + " ms 後。最大 " + maxDiff(kept, plain) + "）");
        }
    }

    /**
     * 画面の外へはみ出す、ぼかした大きな層（showcase の玉と同じ形。縞にして、窓の縁の外を端の画素で伸ばすと違う絵になるようにする。画面の右の
     * 縁が、余白だけ広げた窓なら格子の線のすぐ内に来る位置）: 窓はぼかしの届く距離だけ広いので、見える所は包含矩形の全部を画素にした絵
     * （{@link SoftwareRenderBackend#layerWindows} が偽）と同じ。層を保たない絵とは比べない（層を保たない描き方は画面の大きさのグループの層で
     * ぼかすので、画面の外の中身が切れて縁が違う。保つ層は Chrome と同じく層の局所でぼかす）。中で色の動く子があれば、フィルターをその場で
     * かけた層を毎フレーム全部描き直し、一から描いた絵と一致する。
     */
    @Test
    void blurredLayersOutsideTheScreenKeepTheirEdgesAndRedrawWhole() {
        String html = "<style>body{margin:0;background:#102}@keyframes drift{from{transform:translate(0,0)}to{transform:translate(40px,10px)}}"
                + "@keyframes tint{from{background-color:#c33}to{background-color:#33c}}"
                + ".a{position:absolute;left:-1083px;top:-700px;width:2400px;height:1600px;border-radius:50%;"
                + "background:repeating-linear-gradient(90deg,#f39 0,#f39 30px,#39f 30px,#39f 70px);filter:blur(80px);animation:drift 800ms linear infinite alternate}"
                + ".a i{position:absolute;left:1143px;top:760px;width:60px;height:60px;animation:tint 300ms infinite alternate}</style>"
                + "<div class=a><i></i></div>";
        for (long dt : new long[]{0, 400}) {
            int[] win = drawAt(html, 1000, 1000 + dt, true, true), whole = drawAt(html, 1000, 1000 + dt, true, false);
            assertTrue(maxDiff(win, whole) <= 2, "窓の縁のぼかしが包含矩形の全部を画素にした絵と違う（" + dt + " ms 後。最大 " + maxDiff(win, whole) + "）");
        }
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 20; i++) v.frame(t += 16, twin, true);
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            long full = 4L * (2400 + 2 * 245 + 4) * (1600 + 2 * 245 + 4);
            long layer = layerBytes(twin.partial.retainer());
            assertTrue(layer > 0 && layer < full / 2, "画面の外の部分まで画素にした: " + layer + " / 包含矩形 " + full);
        }
    }

    /**
     * 層割りが毎フレーム入れ替わる（動く箱が 2 つの間を行き来する。毎フレーム全面）と、段の番号と中身の対応がずれる: 段は空きの列の別の段の
     * 器を使い回すが、取り出した器は透明にしてから描く（2 つ目の段の丸い箱の角に、前のフレームで同じ器を使った 1 つ目の段の四角い箱が残らない）。
     */
    @Test
    void segmentsReuseFreedPixelsOnlyAfterClearingThem() {
        String html = "<style>html,body{margin:0;background:transparent}@keyframes spin{to{transform:rotate(360deg)}}"
                + "div{position:absolute;width:40px;height:40px}.m{animation:spin 1s linear infinite}</style>"
                + "<div id=a style='left:10px;top:10px;background:#d22'></div><div id=m1 style='left:60px;top:100px;background:#2a2'></div>"
                + "<div id=b style='left:110px;top:10px;background:#22d'></div><div id=m2 style='left:160px;top:50px;background:#aa2'></div>"
                + "<div id=c style='left:210px;top:10px;background:#2aa;border-radius:50%'></div>";
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 8; i++) {
                v.root().getNodeById("m1").setAttribute("class", i % 2 == 0 ? "m" : "");
                v.root().getNodeById("m2").setAttribute("class", i % 2 == 0 ? "" : "m");
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
    }

    /**
     * 層の並びが毎フレーム入れ替わる（ホバーの往復。並びが違えば同じフレームを全面で描き直す）: 1 度目の走査で作業用の画素に描いた段の中身は捨て、
     * 2 度目の走査の段へ混ぜない（最後の段の半透明の色の動く箱が二重に重ならない。頁の背景が不透明だと、2 度目の走査の最初の段が残りを
     * 覆って見えないので、背景は透明）。
     */
    @Test
    void reorderedFramesDropWhatTheFirstWalkDrewIntoTheWorkPixels() {
        String html = "<style>html{background:transparent}body{margin:0;font:14px sans-serif}@keyframes spin{to{transform:rotate(360deg)}}"
                + "@keyframes tint{from{background-color:rgba(200,50,50,.5)}to{background-color:rgba(50,50,200,.7)}}"
                + ".b{display:block;margin:8px;width:120px;padding:6px;background:#345;color:#fff;transition:transform .25s ease}"
                + ".b:hover{transform:scale(1.04) translateY(-2px)}"
                + "#k{position:absolute;left:200px;top:60px;width:150px;height:120px;background:#eee;animation:spin 2s linear infinite}"
                + "#z{position:absolute;left:20px;top:20px;width:300px;height:200px;animation:tint 200ms infinite alternate}</style>"
                + "<div id=b1 class=b>one</div><div id=b2 class=b>two</div><div id=k></div><div id=z></div>";
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 24; i++) {
                v.ui().edits().hover(v.root().getNodeById(i % 2 == 0 ? "b1" : "b2"));
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
    }

    /**
     * 持っている画素のバイト（決定 CK ④）: 層割りが採った層を描いても、段・作業用・層の画素の合計は上限に収まる（段を層の画面の大きさで、層を窓で
     * 切った包含矩形で、上から見積もって採るので、実際はそれより小さい）。
     */
    @Test
    void heldPixelsStayWithinTheBudget() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0;background:#fff}@keyframes spin{to{transform:rotate(360deg)}}"
                + ".b{position:absolute;width:900px;height:800px;background:#36c;filter:blur(4px);animation:spin 2s linear infinite}</style>");
        for (int i = 0; i < 30; i++) sb.append("<div class=b style='left:").append(i % 6 * 250).append("px;top:").append(i / 6 * 220).append("px'></div>");
        int bw = 1600, bh = 1200;
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(bw, bh, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(sb.toString(), bw, bh, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 4; i++) v.frame(t += 16, be, true);
            var kept = be.retainer().afford(v.ui().propertyTrees().transform.layers());
            assertTrue(kept.size() > 0 && kept.size() < 30, "上限で絞っていない: " + kept.size());
            long held = be.retainer().heldBytes();
            assertTrue(held > 0 && held <= CpuLayerStore.MAX_BYTES, "持っている画素が上限を越える: " + held);
        }
    }

    /** {@code t0} で描いてから {@code t1} で描いた画素（段のタイルを併合するかを {@code squash} で切り替える）。 */
    private static int[] drawSquash(String html, long t0, long t1, boolean squash) {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false).squashSegments(squash);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            Clock.Manual clock = new Clock.Manual(t0 * 1_000_000L);
            v.clock(clock);
            v.frame(t0, be, true);
            if (t1 != t0) {
                clock.advanceMillis(t1 - t0);
                v.frame(t1, be, true);
            }
            return be.pixmap().pixels().clone();
        }
    }

    /** {@code t0} で描いてから {@code t1} で描いた画素（{@code retain} で層を保つか、{@code windows} で層を窓に絞るかを切り替える）。 */
    private static int[] drawAt(String html, long t0, long t1, boolean retain, boolean windows) {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false).retainLayers(retain).layerWindows(windows);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            Clock.Manual clock = new Clock.Manual(t0 * 1_000_000L);
            v.clock(clock);
            v.frame(t0, be, true);
            if (t1 != t0) {
                clock.advanceMillis(t1 - t0);
                v.frame(t1, be, true);
            }
            return be.pixmap().pixels().clone();
        }
    }

    /** 保つ層のタイルのバイトの和。 */
    static long layerBytes(RetainedLayers rl) {
        long n = 0;
        for (int i = 0; i < 64; i++) if (rl.cpu().layerTiles(i) != null) n += rl.cpu().layerTiles(i).bytes();
        return n;
    }

    private static int maxDiff(int[] a, int[] b) {
        assertEquals(a.length, b.length);
        int m = 0;
        for (int i = 0; i < a.length; i++) {
            for (int s = 0; s < 32; s += 8) m = Math.max(m, Math.abs(((a[i] >>> s) & 0xFF) - ((b[i] >>> s) & 0xFF)));
        }
        return m;
    }
}
