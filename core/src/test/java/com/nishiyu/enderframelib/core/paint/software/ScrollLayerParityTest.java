package com.nishiyu.enderframelib.core.paint.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.PreparedFrame;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * スクロールの中身の保つ層（M9-2F。計画書 §3.5 の M9-2F）: スクロールしたコンテナの中身を補間の層と同じ置き場・簿記で 1 層に持ち、スクロールでは
 * 重ねる位置だけを変え、窓がタイルを越えたら画素をずらして入った帯だけを描く。どのフレームも、同じ状態を一から描いた描画器（同じ層割りを値で
 * 決める）と画素で一致すること: 入れ子・部分的に画面の外・端数の dpr・背景のフィルター・保持を断念する場合・補間の層の中のスクロール。
 */
class ScrollLayerParityTest {
    private static final int W = 360, H = 300;

    private static String rows(int n, String extra) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append("<div class=row style='").append(extra).append("'>row ").append(i).append(" text ").append(i * 37 % 91).append("</div>");
        }
        return b.toString();
    }

    private static final String STYLE = "<style>body{margin:0;font:13px sans-serif;background:#123}"
            + ".row{height:22px;margin:2px;padding:2px 6px;background:rgba(230,230,255,.8);color:#223;border:1px solid #99a;border-radius:5px}"
            + ".row:nth-child(3n){background:rgba(255,220,200,.7)}";

    /** 枠の中だけ縦にスクロールするコンテナ（{@code box} の追加の宣言）。 */
    private static String box(String boxCss, String inner) {
        return STYLE + "#box{position:absolute;left:40px;top:50px;width:220px;height:180px;overflow-y:auto;background:#ccd;" + boxCss + "}</style>"
                + "<div id=box>" + inner + "</div><div style='position:absolute;left:280px;top:20px;width:60px;height:60px;background:#c33'>side</div>";
    }

    // ---- 場合 ----

    @Test
    void aSquareContainerMatchesFreshRenders() {
        Result r = scroll(box("", rows(60, "")), 1f, 170, 120, 1, 40, 2.0);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(r.scrollLayerSeen, "中身の層を保っていない");
        assertTrue(r.shifts > 0, "窓をずらして使っていない（タイルを越えるスクロール）");
        assertTrue(r.fullRedraws * 3 < r.frames, "スクロールのたびに中身の全部を描き直した: " + r.fullRedraws + " / " + r.frames);
    }

    @Test
    void aRoundedBorderedContainerMatchesFreshRenders() {
        // 丸い切り取りの縁で、半透明の行が重なる（層に溜めてから切るのと項目ごとに切るのとで丸めが違う所。一から描いても同じ層割り）
        Result r = scroll(box("border-radius:22px;border:3px solid #446;", rows(60, "")), 1f, 170, 120, 2, 40, 2.0);
        r.assertSame();
        assertTrue(r.scrollLayerSeen);
    }

    @Test
    void fractionalDevicePixelRatiosMatchFreshRenders() {
        for (float dpr : new float[]{1.25f, 1.5f}) {
            // 端数の CSS px ずつ: 中身の移動量はデバイス画素の整数倍に丸め、層は錨の位置の端数を画素に持つ
            Result r = scroll(box("left:41.3px;top:50.6px;border-radius:9px;", rows(60, "")), dpr, 170, 120, 3, 40, 0.85);
            r.assertSame();
            assertTrue(r.scrollLayerSeen && r.shifts > 0, "dpr " + dpr + ": 中身の層をずらして使っていない");
            // 位置の端数は 1/256 画素に丸める（以前は float の誤差で端数が揺れ、ほぼ毎フレーム層の全部を描き直した）
            assertTrue(r.fullRedraws * 3 < r.frames, "dpr " + dpr + ": スクロールのたびに中身の全部を描き直した: " + r.fullRedraws);
        }
    }

    @Test
    void aContainerPartlyOutsideTheViewportMatchesFreshRenders() {
        Result r = scroll(box("left:-60px;top:160px;height:260px;", rows(80, "")), 1f, 60, 220, 4, 40, 2.0);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(r.scrollLayerSeen);
    }

    @Test
    void nestedScrollersMatchFreshRenders() {
        String inner = "<div id=inner style='height:90px;margin:6px;overflow-y:auto;background:#eec;border-radius:6px'>" + rows(20, "") + "</div>";
        String html = box("", rows(5, "") + inner + rows(40, ""));
        try (Twin t = new Twin(html, 1f)) {
            t.v.mouseMove(170, 100);
            t.wheel(new Random(5), 10, 1.5); // 外側をスクロールする
            t.v.mouseMove(150, 130);
            t.wheel(new Random(6), 20, 1.0); // 内側に入った所で回す（内側か外側のどちらかがスクロールする）
            t.v.mouseMove(150, 70);
            t.wheel(new Random(7), 10, 1.0);
            t.result().assertSame();
        }
    }

    @Test
    void aBackdropFilterOverTheScrollerMatchesFreshRenders() {
        String glass = "<div style='position:absolute;left:120px;top:90px;width:180px;height:90px;border-radius:14px;"
                + "background:rgba(255,255,255,.1);backdrop-filter:blur(6px)'>glass</div>";
        Result r = scroll(box("", rows(60, "")) + glass, 1f, 80, 200, 8, 30, 1.5);
        r.assertSame();
    }

    @Test
    void aBackdropFilterInsideTheContentIsNotLayeredAndMatchesFreshRenders() {
        String inner = rows(6, "") + "<div style='height:40px;margin:4px;background:rgba(255,255,255,.2);backdrop-filter:blur(3px)'>glass</div>"
                + rows(40, "");
        Result r = scroll(box("", inner), 1f, 170, 120, 9, 30, 1.5);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(!r.scrollLayerSeen, "背景を読む子孫を持つ中身を層にした（層の中では下の絵を読めない）");
    }

    @Test
    void descendantsThatDoNotMoveWithTheContentKeepItUnlayeredAndMatchFreshRenders() {
        // 中身と一緒に動かない子孫（sticky・包含ブロックが外にある絶対配置）を持つ中身は層にしない。層に入れると、スクロールで一緒に動いた。
        // fixed の箱はシーンを組むときにビューポートの層へ出る（中身に残らない）ので、中身は層にしてよい。どれも絵は合う
        String[][] stays = {
                {"", "<div style='position:sticky;top:0;height:22px;background:#a63;color:#fff'>sticky head</div>", "refused"},
                {"", "<div style='position:fixed;left:300px;top:200px;width:40px;height:40px;background:#3a6'>fixed</div>", "either"},
                // 位置指定でないコンテナの中の絶対配置: 包含ブロックは初期包含ブロック
                {"position:static;margin:50px 0 0 40px;", "<div style='position:absolute;left:290px;top:120px;width:50px;height:30px;background:#36a'>escapes</div>", "refused"},
        };
        for (String[] stay : stays) {
            Result r = scroll(box(stay[0], rows(10, "") + stay[1] + rows(50, "")), 1f, 170, 120, 15, 30, 2.0);
            r.assertSame();
            r.assertNearPlain();
            if (stay[2].equals("refused")) assertTrue(!r.scrollLayerSeen, "中身と一緒に動かない子孫を持つ中身を層にした: " + stay[1]);
        }
    }

    @Test
    void aRefusedLayerizationStillMatchesFreshRenders() {
        // 透明な塗りの上で背景を読む板（CPU の置き場は不透明でない背景を読んだ層割りを保たない。M9-1 ⑤）: 中身の層も保てず、ふつうに描く
        String glass = "<div style='position:absolute;left:100px;top:80px;width:150px;height:80px;background:rgba(255,255,255,.08);"
                + "backdrop-filter:blur(4px)'>glass</div>";
        String html = box("", rows(60, "")).replace("background:#123", "") + glass;
        Result r = scroll(html, 1f, 70, 200, 10, 30, 1.5);
        r.assertSame();
    }

    @Test
    void aScrollerInsideAnAnimatedLayerMatchesFreshRenders() {
        // 以前は子孫にスクロールコンテナのある層を保たなかった（scrollsBelow）。今は保ち、中でスクロールしたフレームは層の全部を描き直す
        String html = STYLE + "@keyframes sway{from{transform:translateX(0)}to{transform:translateX(30px)}}"
                + "#card{position:absolute;left:30px;top:40px;width:240px;height:220px;background:#eef;animation:sway 2s linear infinite alternate}"
                + "#box{width:200px;height:160px;margin:10px;overflow-y:auto;background:#ccd}</style>"
                + "<div id=card><div id=box>" + rows(60, "") + "</div></div>";
        Result r = scroll(html, 1f, 140, 130, 11, 30, 1.0);
        r.assertSame();
        assertTrue(r.motionLayerSeen, "スクロールコンテナを含む補間の層を保っていない");
    }

    @Test
    void clipsOfBoxesInsideTheContentStayInsideTheLayer() {
        // 中身の中の overflow:hidden の箱（錨を持たない箱も）の切り取りは層の中で掛ける（層の外の持ち主として落とさない）。幅 0 まで縮んだ札は見えない
        String card = "<div style='display:flex;gap:6px;margin:4px;width:120px;border:1px solid #445'><span style='flex-shrink:0;white-space:nowrap'>TOP RATED BADGE</span>"
                + "<span style='white-space:nowrap;overflow:hidden;text-overflow:ellipsis;min-width:0;color:#fff'>Fitness and GPS</span></div>";
        Result r = scroll(box("", (card + rows(2, "")).repeat(15)), 1f, 170, 120, 13, 20, 1.0);
        r.assertSame();
        r.assertNearPlain(); // 以前は錨の無い札の切り取りを層の外の持ち主として落とし、縮んだ札の文字が見えた
        assertTrue(r.scrollLayerSeen);
    }

    @Test
    void hoverChangesWhileScrollingMatchFreshRenders() {
        String html = box("", rows(60, "")).replace("</style>", ".row:hover{background:#f80}</style>");
        Result r = scroll(html, 1f, 170, 120, 12, 40, 1.0);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(r.scrollLayerSeen);
    }

    @Test
    void changesAwayFromTheScrollerKeepItsLayerAndStayPartial() {
        // 描き直す範囲がコンテナに掛からないフレームは、中身の層を描き直さず部分の描き直しのまま重ねる
        String html = box("", rows(60, "")).replace("</style>", "#far{position:absolute;left:280px;top:250px;width:50px;height:30px;background:#f00}</style>")
                + "<div id=far></div>";
        try (Twin t = new Twin(html, 1f)) {
            t.v.mouseMove(170, 120);
            t.wheel(new Random(14), 6, 1.0);
            long full = t.be.fullFrames(), redraws = t.be.retainer().fullRedraws;
            for (int i = 0; i < 8; i++) {
                t.v.document().getElementById("far").setAttribute("style", "background:" + (i % 2 == 0 ? "#0f0" : "#00f"));
                t.frame();
            }
            Result r = t.result();
            r.assertSame();
            assertTrue(r.scrollLayerSeen);
            assertEquals(full, t.be.fullFrames(), "離れた所の変化で全面を描き直した");
            assertEquals(redraws, t.be.retainer().fullRedraws, "離れた所の変化で中身の層を描き直した");
        }
    }

    // ---- 補助 ----

    /** マウスを {@code (mx, my)} に置き、乱数 {@code seed} で上下に {@code frames} 回ホイールを回した結果。 */
    private static Result scroll(String html, float dpr, double mx, double my, long seed, int frames, double notches) {
        try (Twin t = new Twin(html, dpr)) {
            t.v.mouseMove(mx, my);
            t.wheel(new Random(seed), frames, notches);
            return t.result();
        }
    }

    record Result(String report, String plain, int frames, long shifts, long fullRedraws, boolean scrollLayerSeen, boolean motionLayerSeen) {
        void assertSame() {
            assertEquals("", report, "層を保った絵が一から描いた絵と違う");
        }

        /** 層を保たない描画器とも ±{@link #PLAIN_TOLERANCE} で合う（整数の画素に揃った直角の切り取りだけの場合。丸い・端数の縁は層を重ねてから切る）。 */
        void assertNearPlain() {
            assertEquals("", plain, "層を保った絵が層を保たない絵と ±" + PLAIN_TOLERANCE + " を越えて違う");
        }
    }

    /**
     * 層を保たない描画器との差の上限（色の成分ごと）: 半透明の項目が重なる所は、層に溜めてから重ねると 8 ビットの丸めが 1 だけ違う。見える物の
     * 有無の違い（切り取りの落ち・古い画素）はこれを大きく越える。
     */
    static final int PLAIN_TOLERANCE = 2;

    /** 層を保つ描画器で描き、毎フレーム同じフレームを新しい描画器で一から描いた絵と比べる。 */
    private static final class Twin implements RenderBackend, AutoCloseable {
        final StandaloneHost v;
        final SoftwareRenderBackend be;
        final float dpr;
        final Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        final StringBuilder report = new StringBuilder(), plain = new StringBuilder();
        long t = 1000;
        int frames;
        boolean scrollSeen, motionSeen;

        Twin(String html, float dpr) {
            this.dpr = dpr;
            this.v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
            this.be = new SoftwareRenderBackend(W, H, dpr);
            v.clock(clock);
            frame();
        }

        void wheel(Random rnd, int n, double notches) {
            for (int i = 0; i < n; i++) {
                double d = (rnd.nextInt(5) - 1) * notches * 0.5; // 下へ寄せる（窓がタイルを越える）
                v.scroll(0, -d);
                frame();
            }
        }

        void frame() {
            clock.advanceMillis(16);
            v.frame(t += 16, this, true);
        }

        Result result() {
            RetainedLayers r = be.retainer();
            return new Result(report.toString(), plain.toString(), frames, r.shifts, r.fullRedraws, scrollSeen, motionSeen);
        }

        @Override public PreparedFrame prepare(com.nishiyu.enderframelib.core.paint.RenderFrame f) { return be.prepare(f); }

        @Override
        public void render(PreparedFrame p) {
            be.render(p);
            for (int k : be.retainer().heldKeys()) {
                scrollSeen |= k < 0;
                motionSeen |= k > 0;
            }
            int[] got = be.pixmap().pixels();
            try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, dpr)) {
                fresh.render(fresh.prepare(p.frame()));
                int[] want = fresh.pixmap().pixels();
                if (!Arrays.equals(want, got)) {
                    int diff = 0, first = -1, pw = fresh.pixmap().width();
                    for (int i = 0; i < want.length; i++) if (want[i] != got[i] && diff++ == 0) first = i;
                    report.append("\n  frame ").append(frames).append(": ").append(diff).append(" 画素が違う（最初は ")
                            .append(first % pw).append(',').append(first / pw).append(' ').append(Integer.toHexString(got[first]))
                            .append(" / ").append(Integer.toHexString(want[first])).append('）');
                }
            }
            try (SoftwareRenderBackend flat = new SoftwareRenderBackend(W, H, dpr).retainLayers(false)) {
                flat.render(flat.prepare(p.frame()));
                int[] want = flat.pixmap().pixels();
                int worst = 0, at = -1, pw = flat.pixmap().width();
                for (int i = 0; i < want.length; i++) {
                    if (want[i] == got[i]) continue;
                    for (int sh = 0; sh < 32; sh += 8) {
                        int d = Math.abs(((want[i] >>> sh) & 0xFF) - ((got[i] >>> sh) & 0xFF));
                        if (d > worst) { worst = d; at = i; }
                    }
                }
                if (worst > PLAIN_TOLERANCE) {
                    plain.append("\n  frame ").append(frames).append(": 最大差 ").append(worst).append("（").append(at % pw).append(',').append(at / pw).append('）');
                }
            }
            frames++;
        }

        @Override public Pixmap pixmap() { return be.pixmap(); }
        @Override public float devicePixelRatio() { return dpr; }

        @Override
        public void close() {
            be.close();
            v.close();
        }
    }
}
