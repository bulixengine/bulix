package io.github.bulixengine.whole_page.style_values;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-323B の 5: 背景・勾配・枠・切り抜きの値の解き方を画素で確かめる。期待値は CSS Backgrounds 3・Images 4・Masking 1・Contain 1 から計算した
 * もので、WPT の合格の一覧（{@code wpt/tiers}）が同じ不具合の本物の試験を見張る。
 */
class VisualValuePixelsTest {
    private static final int GREEN = 0xFF008000, RED = 0xFFFF0000, BLUE = 0xFF0000FF, LIME = 0xFF00FF00;

    private static int[] pixels(String html, int... xy) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(200, 200, 1f);
             StandaloneHost h = new StandaloneHost(html, 200, 200, FontResolver.FALLBACK)) {
            h.frame(1000, sw, true);
            int[] out = new int[xy.length / 2];
            for (int i = 0; i < out.length; i++) out[i] = sw.pixmap().get(xy[2 * i], xy[2 * i + 1]);
            return out;
        }
    }

    private static int pixel(String html, int x, int y) {
        return pixels(html, x, y)[0];
    }

    /** 100×100 の箱（左上が原点）の画素。 */
    private static int[] box(String css, int... xy) {
        return pixels("<style>body{margin:0}#b{width:100px;height:100px;" + css + "}</style><div id=b></div>", xy);
    }

    // ---- 背景の伝播（CSS Backgrounds 3 §2.11.2） ----

    @Test
    void theBodyLendsItsBackgroundToTheCanvas() {
        String page = "<style>html{%s}body{margin:0;height:20px;background:green;%s}</style><body>";
        assertEquals(GREEN, pixel(page.formatted("", ""), 100, 150));
        assertEquals(GREEN, pixel(page.formatted("background:transparent", ""), 100, 150), "transparent と書いた html は背景を持たない");
        assertEquals(RED, pixel(page.formatted("background:red", ""), 100, 150));
        for (String contain : new String[]{"paint", "layout", "size", "strict"}) {
            assertEquals(0, pixel(page.formatted("", "contain:" + contain), 100, 150) & 0xFF000000, "body の contain: " + contain);
            assertEquals(0, pixel(page.formatted("contain:" + contain, ""), 100, 150) & 0xFF000000, "html の contain: " + contain);
        }
    }

    // ---- 敷き詰め（§3.4・§3.9） ----

    @Test
    void roundKeepsTheRatioOfTheAutoAxis() {
        // 40px の 2.5 枚は 3 枚（33.3px）に丸め、auto の高さも同じ比で縮む
        int[] p = box("background:linear-gradient(red 0 0) 0 0/40px auto no-repeat;background-repeat:round no-repeat", 50, 50);
        assertEquals(RED, p[0]);
        String svg = "url(\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='40' height='40'%3E%3Crect width='40' height='40' fill='red'/%3E%3C/svg%3E\")";
        int[] q = box("background:" + svg + " 0 0/40px auto;background-repeat:round no-repeat", 50, 31, 50, 36);
        assertEquals(RED, q[0]);
        assertEquals(0, q[1], "高さも 33.3px（以前は 40px のまま伸びた）");
    }

    @Test
    void spaceAlsoTilesUnderTheBorder() {
        int[] p = box("box-sizing:border-box;border:20px solid transparent;background:linear-gradient(red 0 0) 0 0/20px 20px space", 50, 10, 25, 25);
        assertEquals(RED, p[1]);
        assertEquals(RED, p[0], "枠の下にも並ぶ（background-clip は枠の箱）");
    }

    // ---- SVG の画像の大きさ（CSS Images 3 §5） ----

    @Test
    void anSvgWithOneLengthKeepsItsContentsUnscaled() {
        // 幅だけの長さで viewBox の無い SVG: 100% の図形は具体的な大きさを塗り、10px の図形は 10px のまま
        String svg = "url(\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='20'%3E%3Crect width='100%25' height='100%25' fill='lime'/%3E"
                + "%3Crect width='10' height='10' fill='red'/%3E%3C/svg%3E\")";
        int[] p = box("background:" + svg + " 0 0/60px 80px no-repeat", 5, 5, 15, 5, 5, 15, 55, 75, 65, 5);
        assertEquals(RED, p[0]);
        assertEquals(LIME, p[1]);
        assertEquals(LIME, p[2]);
        assertEquals(LIME, p[3]);
        assertEquals(0, p[4]);
    }

    // ---- 勾配（CSS Images 4 §3） ----

    @Test
    void modernColorsInterpolateInOklabAndLegacyOnesInSrgb() {
        int legacy = box("background:linear-gradient(to right, red, blue)", 50, 50)[0];
        int modern = box("background:linear-gradient(to right, color(srgb 1 0 0), blue)", 50, 50)[0];
        int written = box("background:linear-gradient(to right in oklab, red, blue)", 50, 50)[0];
        assertEquals(written, modern, "新しい書き方の色が 1 つでもあれば既定は Oklab");
        assertTrue(Math.abs((legacy >>> 16 & 0xFF) - 128) <= 2 && (legacy >>> 8 & 0xFF) == 0, "以前からの書き方の色だけなら sRGB の中間: " + Integer.toHexString(legacy));
        assertTrue(legacy != modern);
        assertEquals(written, box("background:linear-gradient(in oklab to right, red, blue)", 50, 50)[0], "in <色空間> は向きの前にも書ける");
    }

    /** 無彩色へ longer で補間すると、色相は相手の値から 1 周する（以前は、変換で色相を失った色の側だけ動かなかった）。 */
    @Test
    void aMissingHueStillGoesTheLongerWay() {
        String css = "background:linear-gradient(to right in hsl longer hue, red, %s)";
        int[] converted = box(css.formatted("black"), 25, 50, 50, 50, 75, 50);
        assertArrayEquals(box(css.formatted("hsl(0 0% 0%)"), 25, 50, 50, 50, 75, 50), converted);
        assertTrue((converted[0] >> 8 & 0xFF) > (converted[0] >> 16 & 0xFF) / 2, "4 分の 1 で色相は 90 度");
    }

    @Test
    void noneTakesTheOtherColorsComponent() {
        int[] p = box("background:linear-gradient(to right in srgb, color(srgb 1 none 0), color(srgb 1 1 0))", 1, 50, 98, 50);
        assertEquals(0xFFFFFF00, p[0], "none の緑は隣の色の値");
        assertEquals(0xFFFFFF00, p[1]);
    }

    @Test
    void anglesMayBeCalculated() {
        int[] p = box("background:linear-gradient(calc(45deg * 2), red 50%, blue 50%)", 25, 50, 75, 50);
        assertEquals(RED, p[0]);
        assertEquals(BLUE, p[1]);
    }

    /** 画像の中の長さの単位（以前は {@code background-image} の宣言の字の大きさ・行の高さを引かなかった）。 */
    @Test
    void stopsMeasureInFontAndLineUnits() {
        for (String unit : new String[]{"font-size:20px;background:linear-gradient(to right, red 2em, blue 0)",
                "font-size:10px;line-height:4;background:linear-gradient(to right, red 1lh, blue 0)"}) {
            int[] p = box(unit, 38, 50, 42, 50);
            assertEquals(RED, p[0], unit);
            assertEquals(BLUE, p[1], unit);
        }
    }

    // ---- 枠の角（CSS Backgrounds 3 §4.3） ----

    @Test
    void sidesOfDifferentColorsMeetOnTheDiagonal() {
        String triangle = "<style>body{margin:0}div{width:0;height:0;border:40px solid transparent;border-top:0;border-bottom-color:red}</style><div></div>";
        int[] p = pixels(triangle, 40, 20, 40, 38, 5, 5, 75, 5, 10, 38, 5, 25);
        assertEquals(RED, p[0]);
        assertEquals(RED, p[1]);
        assertEquals(0, p[2], "左上の角は透明（以前は下の枠が箱の全体を塗った）");
        assertEquals(0, p[3]);
        assertEquals(RED, p[4]);
        assertEquals(0, p[5]);
        int[] q = box("box-sizing:border-box;border:20px solid;border-color:red lime blue green", 15, 5, 5, 15, 95, 15, 85, 5, 95, 85, 85, 95, 5, 85, 15, 95);
        assertEquals(RED, q[0]);
        assertEquals(GREEN, q[1]);
        assertEquals(LIME, q[2]);
        assertEquals(RED, q[3]);
        assertEquals(LIME, q[4]);
        assertEquals(BLUE, q[5]);
        assertEquals(GREEN, q[6]);
        assertEquals(BLUE, q[7]);
    }

    @Test
    void translucentCornersAreNotPaintedTwice() {
        int[] p = box("box-sizing:border-box;border:20px solid rgba(255,0,0,.5)", 50, 10, 5, 5, 95, 95, 50, 50);
        assertEquals(p[0], p[1], "左上の角は辺と同じ濃さ");
        assertEquals(p[0], p[2]);
        assertEquals(0, p[3]);
    }

    // ---- 切り抜きとマスク（CSS Masking 1） ----

    @Test
    void theLegacyClipCutsOnlyOutOfFlowBoxes() {
        String css = "background:green;clip:rect(10px, 60px, auto, 20px);position:";
        int[] p = box(css + "absolute", 40, 5, 40, 50, 15, 50, 65, 50, 40, 98);
        assertEquals(0, p[0]);
        assertEquals(GREEN, p[1]);
        assertEquals(0, p[2]);
        assertEquals(0, p[3]);
        assertEquals(GREEN, p[4], "auto は枠の箱の辺");
        assertEquals(GREEN, box(css + "relative", 5, 5)[0], "流れの中の箱は切らない");
    }

    @Test
    void theLegacyClipIsNotAStackingContext() {
        String css = "<style>body{margin:0}div{position:absolute}#a{width:100px;height:100px;background:red;z-index:1}"
                + "#k{clip:rect(0,80px,80px,0)%s}#t{width:100px;height:100px;background:green;z-index:3}</style><div id=a></div><div id=k><div id=t></div></div>";
        int[] p = pixels(css.formatted(""), 40, 40, 90, 40);
        assertEquals(GREEN, p[0], "中の z-index: 3 は、外の z-index: 1 より上（大きさ 0 の箱でも切る）");
        assertEquals(RED, p[1], "clip の外は描かない");
        p = pixels(css.formatted(";z-index:2;transform:translateX(10px);filter:opacity(1)"), 5, 40, 40, 40, 85, 40, 95, 40);
        assertEquals(RED, p[0]);
        assertEquals(GREEN, p[1]);
        assertEquals(GREEN, p[2], "切る矩形は変形と一緒に動く");
        assertEquals(RED, p[3]);
    }

    @Test
    void changingTheLegacyClipRepaintsOnlyWhatItUncovers() {
        String html = "<style>body{margin:0}#k{position:absolute;width:100px;height:100px;background:green}</style><div id=k></div>";
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(200, 200, 1f);
             StandaloneHost h = new StandaloneHost(html, 200, 200, FontResolver.FALLBACK)) {
            io.github.bulixengine.api.dom.Element k = h.document().getElementById("k");
            String[] clips = {"", "clip:rect(0,50px,50px,0)", "clip:rect(20px,100px,100px,20px)", "clip:rect(0,0,0,0)", "clip:auto"};
            int[][] want = {{GREEN, GREEN, GREEN}, {GREEN, GREEN, 0}, {0, GREEN, GREEN}, {0, 0, 0}, {GREEN, GREEN, GREEN}};
            long t = 0;
            for (int i = 0; i < clips.length; i++) {
                k.setAttribute("style", clips[i]);
                h.frame(t += 100, sw, i == 0);
                int[] got = {sw.pixmap().get(10, 10), sw.pixmap().get(40, 40), sw.pixmap().get(80, 80)};
                org.junit.jupiter.api.Assertions.assertArrayEquals(want[i], got, clips[i]);
            }
        }
    }

    @Test
    void anUnreadableMaskHidesTheBox() {
        assertEquals(0, box("background:green;mask-image:url(no-such-file.png)", 50, 50)[0], "読めない画像は透明な黒の層");
        assertEquals(GREEN, box("background:green;mask-image:none", 50, 50)[0]);
    }
}
