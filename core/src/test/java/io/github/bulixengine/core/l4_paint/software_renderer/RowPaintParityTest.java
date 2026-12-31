package io.github.bulixengine.core.l4_paint.software_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.SceneRasterizer;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * BX-401: 行ごとにまとめて計算する塗り（{@code GradientRamp#paintRow}・{@code Ring#flat}・{@code Ring#band}・{@code Ring#clipRow}）と、横幅いっぱいの
 * 帯の並列は、画素を変えない。比べる相手は、近道も帯も使わずに 1 画素ずつ計算した同じ文書
 * （{@link SceneRasterizer.Switches#withFastSolid}・{@link SceneRasterizer.Switches#withStrips}）。{@code SoftwarePaintCostTest} の乱数の文書に無い、
 * 敷き詰めた勾配・角丸の切り抜きの中の勾配・中心が箱の中にある放射・半端な位置と拡縮・端数の画素密度を通す。
 */
class RowPaintParityTest {
    private static final int W = 420, H = 300;

    private static int[] pixels(String html, float dpr, SceneRasterizer.Switches switches) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, dpr, switches)) {
            view.frame(1000, cpu, true);
            return cpu.pixmap().pixels().clone();
        } finally {
            view.close();
        }
    }

    private static void assertSamePicture(String what, String body, float dpr) {
        String html = "<style>body{margin:0;background:#fafafa}div{position:absolute;box-sizing:border-box}</style>" + body;
        int[] want = pixels(html, dpr, SceneRasterizer.Switches.DEFAULT.withFastSolid(false).withStrips(false));
        int[] got = pixels(html, dpr, SceneRasterizer.Switches.DEFAULT);
        int w = Math.round(W * dpr);
        for (int i = 0; i < want.length; i++) {
            if (want[i] != got[i]) {
                assertEquals(Integer.toHexString(want[i]), Integer.toHexString(got[i]), what + " dpr " + dpr + " (" + i % w + ", " + i / w + ")\n" + body);
            }
        }
    }

    private static String color(Random r, boolean opaque) {
        return "rgba(" + r.nextInt(256) + "," + r.nextInt(256) + "," + r.nextInt(256) + "," + (opaque ? "1" : "." + (1 + r.nextInt(9))) + ")";
    }

    private static String gradient(Random r) {
        boolean opaque = r.nextInt(3) > 0;
        StringBuilder stops = new StringBuilder(color(r, opaque));
        int n = 1 + r.nextInt(4);
        for (int i = 1; i <= n; i++) {
            if (r.nextInt(6) == 0) stops.append(",").append(100 * i / (n + 1)).append("%"); // 補間のヒント
            stops.append(",").append(color(r, opaque)).append(r.nextInt(4) == 0 ? "" : " " + (100 * i / n) + "%");
        }
        return switch (r.nextInt(6)) {
            case 0 -> "linear-gradient(" + stops + ")";
            case 1 -> "linear-gradient(90deg," + stops + ")";
            case 2 -> "radial-gradient(circle at " + r.nextInt(100) + "% " + r.nextInt(100) + "%," + stops + ")";
            case 3 -> "radial-gradient(" + (10 + r.nextInt(90)) + "px " + (10 + r.nextInt(60)) + "px at 40% 60%," + stops + ")";
            default -> "linear-gradient(" + r.nextInt(360) + "deg," + stops + ")";
        };
    }

    private static String box(Random r, String inner) {
        StringBuilder s = new StringBuilder("<div style='left:" + r.nextInt(200) + (r.nextInt(3) == 0 ? ".37" : "") + "px;top:" + r.nextInt(150)
                + (r.nextInt(3) == 0 ? ".61" : "") + "px;width:" + (20 + r.nextInt(260)) + "px;height:" + (10 + r.nextInt(170)) + "px;");
        if (r.nextInt(3) > 0) s.append("border-radius:").append(r.nextInt(30)).append("px").append(r.nextInt(3) == 0 ? " " + r.nextInt(40) + "px" : "").append(";");
        s.append(r.nextInt(4) > 0 ? "background:" + gradient(r) : "background:" + color(r, r.nextBoolean())).append(";");
        if (r.nextInt(2) == 0) { // 敷き詰め（隙間なし・縮めて揃える・隙間あり）
            s.append("background-size:").append(5 + r.nextInt(60)).append(r.nextBoolean() ? "px " : ".4px ").append(5 + r.nextInt(50)).append("px;background-repeat:")
                    .append(new String[]{"repeat", "round", "space", "repeat-x"}[r.nextInt(4)]).append(";");
        }
        if (r.nextInt(3) == 0) s.append("border:").append(1 + r.nextInt(9)).append("px solid ").append(color(r, r.nextBoolean())).append(";");
        if (r.nextInt(4) == 0) s.append("box-shadow:0 0 0 ").append(1 + r.nextInt(8)).append("px ").append(color(r, false)).append(";");
        if (r.nextInt(3) == 0) s.append("overflow:hidden;");
        if (r.nextInt(4) == 0) s.append("opacity:.").append(1 + r.nextInt(9)).append(";");
        if (r.nextInt(4) == 0) s.append("transform:scale(").append(r.nextBoolean() ? "" : "-").append(".").append(4 + r.nextInt(6)).append(",1.3);");
        return s + "'>" + inner + "</div>";
    }

    @Test
    void randomBoxesMatchThePixelByPixelPainter() {
        Random r = new Random(911);
        for (int doc = 0; doc < 90; doc++) {
            StringBuilder body = new StringBuilder();
            for (int i = 0; i < 6; i++) body.append(box(r, r.nextBoolean() ? box(r, "") : ""));
            assertSamePicture("乱数 " + doc, body.toString(), new float[]{1f, 1.25f, 2f}[doc % 3]);
        }
    }

    /** {@code showcase} で最も重かった形: 角丸の切り抜きの中の、敷き詰めた不透明の 2 色の勾配。 */
    @Test
    void tiledGradientsUnderRoundedClipsMatch() {
        for (float dpr : new float[]{1f, 1.25f, 1.5f, 2f}) {
            assertSamePicture("敷き詰め", "<div style='left:7.5px;top:9px;width:400px;height:270px;overflow:hidden;border-radius:18px'>"
                    + "<div style='left:-20px;top:-5px;width:430px;height:290px;border-radius:14px;"
                    + "background:linear-gradient(135deg,#1e293b,#0f172a) 3px 4px/37px 23px'></div></div>", dpr);
        }
    }

    /** 左右で角の半径が違う箱。上下の縁の距離は、どちらの角の式で測るかで末尾の桁が変わるので、縁の行は中心の左右で別に求める。 */
    @Test
    void differentCornersOnEachSideMatch() {
        for (float dpr : new float[]{1f, 1.25f, 1.5f}) {
            StringBuilder body = new StringBuilder();
            for (int i = 0; i < 48; i++) {
                String at = "left:" + (4 + i % 4 * 104) + "px;top:" + (3 + i / 4 * 24 + i * 0.0217f) + "px;width:97px;height:" + (17 + i * 0.013f) + "px;";
                body.append("<div style='").append(at).append("border-radius:0 ").append(1 + i % 8).append(".3px 7px 0;")
                        .append(i % 2 == 0 ? "background:#c03" : "border:2px solid #36c").append("'></div>");
            }
            assertSamePicture("左右の角", body.toString(), dpr);
        }
    }

    /** 角丸の切り抜きの縁に掛かる文字。行の全体が切り抜きの内側のときだけ、被覆率を画素ごとに求めない。 */
    @Test
    void textUnderRoundedClipsMatches() {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            body.append("<div style='left:").append(5 + i % 2 * 200).append("px;top:").append(6 + i / 2 * 70).append(".5px;width:180px;height:41px;overflow:hidden;border-radius:")
                    .append(4 + 3 * i).append("px'><div style='left:-3px;top:").append(-9 - i).append("px;width:300px;font-size:19px;line-height:20px;color:")
                    .append(i % 3 == 0 ? "#123" : "rgba(200,40,60,.6)").append("'>MWMW HXHX MWMW MWMW HXHX MWMW MWMW HXHX</div></div>");
        }
        for (float dpr : new float[]{1f, 1.25f, 2f}) assertSamePicture("文字", body.toString(), dpr);
    }

    /** 左右・上下に反転した放射と線形。放射の位置は中心で増減が逆になるので、行をそこで分ける（反転では列の項が正から負へ変わる）。 */
    @Test
    void mirroredGradientsMatch() {
        for (String t : new String[]{"scaleX(-1)", "scaleY(-1)", "scale(-.4,1.3)", "scale(-1.7,-.6)"}) {
            assertSamePicture(t, "<div style='left:90px;top:60px;width:200px;height:120px;border-radius:16px;transform:" + t
                    + ";background:radial-gradient(84px 43px at 40% 60%,#c03,#fc0 30%,#36c 60%,#102030)'></div>"
                    + "<div style='left:110px;top:190px;width:180px;height:60px;transform:" + t
                    + ";background:linear-gradient(70deg,rgba(204,0,51,.4),#36c 40%,#3c6)'></div>", 1f);
        }
    }
}
