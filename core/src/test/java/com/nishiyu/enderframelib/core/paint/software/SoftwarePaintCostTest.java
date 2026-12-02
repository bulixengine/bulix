package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.common.TestItems;
import com.nishiyu.enderframelib.common.TestBoxes;

import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.common.UiDocumentCompiler;
import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.layout.model.ScrollState;
import com.nishiyu.enderframelib.common.TestItem;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * CPU ラスタの「単色の内側を行ごとに塗る」近道（{@code fastSolid}）の検証と、1 フレームの時間の表示。
 * 近道は結果を変えてはならない: 近道あり／なしで画素が完全に一致することを、実文書と乱数の図形で確かめる。
 */
class SoftwarePaintCostTest {

    private static final String CRLF = "\r\n", LF = "\n";
    private static final Path FIXTURES = Path.of("mod/src/main/resources/data/enderframelib/enderframe_ui");

    private static com.nishiyu.enderframelib.core.paint.RenderFrame items(String html, int w, int h) {
        UiDocumentCompiler parser = new UiDocumentCompiler();
        var document = parser.parseDocument(html, "", w, h);
        TestBoxes.Box root = TestBoxes.root(parser.layoutDocument(document, w, h, Map.of(), new ScrollState(), FontResolver.FALLBACK, new InteractionState()));
        return com.nishiyu.enderframelib.common.FrameRender.document(document, w, h, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK,
                new com.nishiyu.enderframelib.core.dom.InteractionState()).renderFrame(); // シーンのフレーム（M3b-4.30b で列だけのフレームを消した）
    }

    private static SceneRasterizer.Switches switches(boolean fast, boolean tiled) {
        return SceneRasterizer.Switches.DEFAULT.withFastSolid(fast).withTiled(tiled);
    }

    private static int[] render(com.nishiyu.enderframelib.core.paint.RenderFrame items, int w, int h, boolean fast, boolean tiled) {
        SoftwareRenderBackend cpu = new SoftwareRenderBackend(w, h, 1f, switches(fast, tiled));
        try {
            cpu.render(items.at(1000));
            return cpu.pixmap().pixels().clone();
        } finally {
            cpu.close();
        }
    }

    /** 基準（近道なし・タイルなし）と、近道／タイルの 3 つの組み合わせで画素が完全に一致する。 */
    private static void assertSame(String what, com.nishiyu.enderframelib.core.paint.RenderFrame items, int w, int h) {
        int[] base = render(items, w, h, false, false);
        boolean[][] modes = {{true, false}, {false, true}, {true, true}};
        for (boolean[] m : modes) {
            int[] a = render(items, w, h, m[0], m[1]);
            for (int i = 0; i < a.length; i++) {
                if (a[i] != base[i]) fail(what + " [近道=" + m[0] + " タイル=" + m[1] + "]: 画素 (" + (i % w) + "," + (i / w) + ") 基準=" + Integer.toHexString(base[i]) + " 実際=" + Integer.toHexString(a[i]));
            }
        }
    }

    @Test
    void realDocumentsAreIdenticalWithAndWithoutTheShortcut() throws Exception {
        for (String f : new String[]{"showcase.html"}) {
            String html = Files.readString(FIXTURES.resolve(f), StandardCharsets.UTF_8).replace("\r\n", "\n");
            assertSame(f, items(html, 800, 600), 800, 600);
        }
    }

    @Test
    @Tag("slow") // 乱数の文書 120 本で約 45 秒。quickTest からは外し、全件の test で流す
    void randomShapesAreIdentical() {
        Random rnd = new Random(7);
        for (int doc = 0; doc < 120; doc++) {
            StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0;background:#" + Integer.toHexString(0x100000 + rnd.nextInt(0xEFFFFF)) + "}</style></head><body>");
            for (int i = 0; i < 12; i++) {
                int x = rnd.nextInt(300), y = rnd.nextInt(200), w = 1 + rnd.nextInt(200), h = 1 + rnd.nextInt(120);
                int alpha = 20 + rnd.nextInt(236);
                String color = String.format("rgba(%d,%d,%d,%.3f)", rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256), alpha / 255.0);
                String radius = switch (rnd.nextInt(4)) {
                    case 0 -> "0";
                    case 1 -> rnd.nextInt(30) + "px";
                    case 2 -> rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px";
                    default -> "50%";
                };
                String border = switch (rnd.nextInt(4)) {
                    case 0 -> "";
                    case 1 -> "border:" + (1 + rnd.nextInt(6)) + "px solid " + rgb(rnd) + ";";
                    case 2 -> "border-style:solid;border-width:" + rnd.nextInt(6) + "px " + rnd.nextInt(6) + "px " + rnd.nextInt(6) + "px " + rnd.nextInt(6)
                            + "px;border-color:" + rgb(rnd) + " " + rgb(rnd) + " " + rgb(rnd) + " " + rgb(rnd) + ";";
                    default -> "border:" + (1 + rnd.nextInt(4)) + "px " + (rnd.nextBoolean() ? "dashed" : "dotted") + " " + rgb(rnd) + ";";
                };
                String extra = border + switch (rnd.nextInt(6)) {
                    case 0 -> "opacity:" + (0.2 + rnd.nextInt(80) / 100.0) + ";";
                    case 1 -> "transform:scale(" + (0.4 + rnd.nextInt(180) / 100.0) + ");";
                    case 2 -> "transform:rotate(" + rnd.nextInt(90) + "deg);";
                    case 3 -> "overflow:hidden;";
                    case 4 -> "transform:translate(" + rnd.nextInt(20) + ".37px," + rnd.nextInt(20) + ".61px) scale(1.3, 0.8);";
                    default -> "";
                };
                String bg = switch (rnd.nextInt(7)) {
                    case 0 -> "background:linear-gradient(" + rgb(rnd) + "," + rgb(rnd) + ");";
                    case 1 -> "background:linear-gradient(to right," + rgb(rnd) + "," + rgb(rnd) + " 70%," + rgb(rnd) + ");";
                    case 2 -> "background:linear-gradient(" + rnd.nextInt(360) + "deg," + rgb(rnd) + "," + rgb(rnd) + ");";
                    case 3 -> "background:radial-gradient(circle at 30% 40%," + rgb(rnd) + "," + rgb(rnd) + ");";
                    case 4 -> "background:repeating-linear-gradient(to bottom," + rgb(rnd) + " 0," + rgb(rnd) + " " + (3 + rnd.nextInt(12)) + "px);";
                    case 5 -> "background:conic-gradient(" + rgb(rnd) + "," + rgb(rnd) + "," + rgb(rnd) + ");";
                    default -> "";
                };
                String text = rnd.nextInt(3) == 0 ? "" : "<span style=\"color:" + rgb(rnd) + ";font-size:" + (8 + rnd.nextInt(20)) + "px;" + (rnd.nextInt(4) == 0 ? "-webkit-text-stroke:" + (1 + rnd.nextInt(3)) + "px " + rgb(rnd) + ";" : "") + "\">Hello World " + doc + " " + (i * 7) + "</span>";
                sb.append("<div style=\"position:absolute;left:").append(x).append("px;top:").append(y).append("px;width:").append(w)
                        .append("px;height:").append(h).append("px;background:").append(color).append(";border-radius:").append(radius)
                        .append(";").append(bg).append(extra).append("\">").append(text);
                if (rnd.nextBoolean()) { // クリップされる子
                    sb.append("<div style=\"width:").append(w + 20).append("px;height:").append(h / 2 + 3).append("px;background:#3a7;\"></div>");
                }
                sb.append("</div>");
            }
            sb.append("</body></html>");
            com.nishiyu.enderframelib.core.paint.RenderFrame its = items(sb.toString(), 640, 480);
            assertSame("乱数 " + doc, its, 640, 480);
            // 命令の置き場を使い回す（2 フレーム目以降は前のフレームの命令を再利用する）。何度目のフレームも毎回新しく作った基準と一致する
            int[] base = render(its, 640, 480, false, false);
            SoftwareRenderBackend reuse = new SoftwareRenderBackend(640, 480, 1f, switches(true, true));
            try {
                for (int frame = 0; frame < 4; frame++) {
                    reuse.render(its.at(1000));
                    assertArrayEquals(base, reuse.pixmap().pixels(), "使い回し 文書 " + doc + " フレーム " + frame);
                }
            } finally {
                reuse.close();
            }
        }
    }

    /**
     * M3b-4.27: ぼかした外側の影は、影を抜く穴（箱そのもの）の被覆率 1 の内側を距離を測らずに飛ばす（カードの影は面積のほとんどが穴）。
     * 角の丸み（円・楕円・50%・角ごと）・広げる量（正・負）・ずらし・変形（拡縮・回転・端数の平行移動）・不透明度・切り抜き・複数の影で、
     * 近道あり／なしの画素が完全に一致する。
     */
    @Test
    void blurredOuterShadowsAreIdenticalWithAndWithoutTheShortcut() {
        String[] radii = {"0", "10px", "50%", "4px 18px 30px 2px", "20px / 8px", "40px"};
        String[] extras = {"", "transform:scale(1.7);", "transform:rotate(17deg);", "transform:translate(3.37px,1.61px) scale(0.6, 1.4);",
                "opacity:0.55;", "transform:scale(2.5) rotate(3deg);"};
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0;background:#f3f4f6}"
                + ".clip{position:absolute;left:330px;top:250px;width:150px;height:110px;overflow:hidden;border-radius:14px}</style></head><body>");
        int k = 0;
        for (String r : radii) {
            for (String e : extras) {
                int x = 12 + (k % 6) * 105, y = 12 + (k / 6) * 78;
                String shadow = switch (k % 5) {
                    case 0 -> "0 1px 3px rgba(0,0,0,.15)";
                    case 1 -> "0 6px 14px rgba(0,0,0,.25)";
                    case 2 -> "3px -2px 9px 4px rgba(200,30,30,.6)";
                    case 3 -> "-4px 5px 12px -3px #2563eb, 0 0 2px rgba(0,0,0,.5)";
                    default -> "0 0 20px 6px rgba(16,120,90,.4)";
                };
                sb.append("<div style=\"position:absolute;left:").append(x).append("px;top:").append(y).append("px;width:")
                        .append(60 + (k * 7) % 30).append("px;height:").append(40 + (k * 11) % 25).append("px;background:#fff;border-radius:")
                        .append(r).append(";box-shadow:").append(shadow).append(";").append(e).append("\"></div>");
                k++;
            }
        }
        // 切り抜く親の縁にかかる影（クリップの被覆率が 1 でない画素は従来の経路）
        sb.append("<div class=clip><div style=\"margin:20px 0 0 -30px;width:120px;height:120px;background:#fff;border-radius:16px;"
                + "box-shadow:0 4px 10px 2px rgba(0,0,0,.4)\"></div></div>");
        sb.append("</body></html>");
        assertSame("外側の影", items(sb.toString(), 640, 480), 640, 480);

        Random rnd = new Random(427);
        for (int doc = 0; doc < 12; doc++) {
            StringBuilder d = new StringBuilder("<html><head><style>body{margin:0;background:#" + Integer.toHexString(0x100000 + rnd.nextInt(0xEFFFFF)) + "}</style></head><body>");
            for (int i = 0; i < 10; i++) {
                String r = switch (rnd.nextInt(4)) {
                    case 0 -> "0";
                    case 1 -> rnd.nextInt(40) + "px";
                    case 2 -> rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px";
                    default -> rnd.nextInt(30) + "px / " + rnd.nextInt(30) + "px";
                };
                String t = switch (rnd.nextInt(4)) {
                    case 0 -> "transform:scale(" + (0.4 + rnd.nextInt(200) / 100.0) + ");";
                    case 1 -> "transform:rotate(" + rnd.nextInt(90) + "deg);";
                    case 2 -> "opacity:" + (0.2 + rnd.nextInt(80) / 100.0) + ";";
                    default -> "";
                };
                d.append("<div style=\"position:absolute;left:").append(rnd.nextInt(500)).append("px;top:").append(rnd.nextInt(360))
                        .append("px;width:").append(1 + rnd.nextInt(160)).append("px;height:").append(1 + rnd.nextInt(120))
                        .append("px;background:").append(rgb(rnd)).append(";border-radius:").append(r).append(";box-shadow:")
                        .append(rnd.nextInt(21) - 10).append("px ").append(rnd.nextInt(21) - 10).append("px ").append(1 + rnd.nextInt(24)).append("px ")
                        .append(rnd.nextInt(17) - 8).append("px ").append(rgb(rnd)).append(";").append(t).append("\"></div>");
            }
            d.append("</body></html>");
            assertSame("乱数の影 " + doc, items(d.toString(), 640, 480), 640, 480);
        }
    }

    /**
     * M3e-1: ぼかしの無い外側の影（箱を穴として抜く輪）と、斜めの姿勢（回転・傾き）の近道（領域を画面へ写した四角形の行ごとの区間）で、
     * 角の丸み・広げる量・ずらし・不透明度・切り抜き・半透明の背景の組み合わせの画素が、近道あり／なしで完全に一致する。
     */
    @Test
    void hardShadowsAndSlantedFillsAreIdenticalWithAndWithoutTheShortcut() {
        Random rnd = new Random(31);
        for (int doc = 0; doc < 10; doc++) {
            StringBuilder d = new StringBuilder("<html><head><style>body{margin:0;background:#" + Integer.toHexString(0x100000 + rnd.nextInt(0xEFFFFF))
                    + "}.clip{position:absolute;left:300px;top:200px;width:180px;height:150px;overflow:hidden;border-radius:18px}</style></head><body>");
            for (int i = 0; i < 12; i++) {
                String r = switch (rnd.nextInt(4)) {
                    case 0 -> "0";
                    case 1 -> rnd.nextInt(40) + "px";
                    case 2 -> rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px";
                    default -> "50%";
                };
                String t = switch (rnd.nextInt(6)) {
                    case 0 -> "transform:rotate(" + (rnd.nextInt(360) + rnd.nextInt(100) / 100.0) + "deg);";
                    case 1 -> "transform:skew(" + (rnd.nextInt(60) - 30) + "deg," + (rnd.nextInt(30) - 15) + "deg);";
                    case 2 -> "transform:rotate(" + rnd.nextInt(90) + "deg) scale(" + (0.5 + rnd.nextInt(150) / 100.0) + ");";
                    case 3 -> "transform:rotate(90deg);";
                    case 4 -> "opacity:" + (0.2 + rnd.nextInt(80) / 100.0) + ";transform:rotate(" + rnd.nextInt(90) + "deg);";
                    default -> "";
                };
                String shadow = rnd.nextInt(3) == 0 ? "" : "box-shadow:" + (rnd.nextInt(21) - 10) + "px " + (rnd.nextInt(21) - 10) + "px 0 "
                        + (rnd.nextInt(17) - 4) + "px " + rgb(rnd) + ";";
                String bg = rnd.nextBoolean() ? rgb(rnd) : "transparent";
                String box = "width:" + (1 + rnd.nextInt(160)) + "px;height:" + (1 + rnd.nextInt(120)) + "px;background:" + bg
                        + ";border-radius:" + r + ";" + shadow + t;
                if (i == 11) d.append("<div class=clip><div style=\"margin:10px 0 0 -20px;").append(box).append("\"></div></div>");
                else d.append("<div style=\"position:absolute;left:").append(rnd.nextInt(500)).append("px;top:").append(rnd.nextInt(360))
                        .append("px;").append(box).append("\"></div>");
            }
            d.append("</body></html>");
            assertSame("影と斜めの塗り " + doc, items(d.toString(), 640, 480), 640, 480);
        }
    }

    private static String rgb(Random rnd) {
        return String.format("rgba(%d,%d,%d,%.2f)", rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256), 0.3 + rnd.nextInt(70) / 100.0);
    }

    /** 並列に実行しても毎回同じ画素になる（タイルの中で命令の順が守られ、タイル同士は独立）。 */
    @Test
    void tiledRenderIsDeterministic() throws Exception {
        String html = Files.readString(FIXTURES.resolve("showcase.html"), StandardCharsets.UTF_8).replace(CRLF, LF);
        com.nishiyu.enderframelib.core.paint.RenderFrame items = items(html, 800, 600);
        int[] first = render(items, 800, 600, true, true);
        for (int i = 0; i < 25; i++) assertArrayEquals(first, render(items, 800, 600, true, true), "繰り返し " + i);
    }

    @Test
    void shortcutAndTilesAreFasterOnTheShowcase() throws Exception {
        String html = Files.readString(FIXTURES.resolve("showcase.html"), StandardCharsets.UTF_8).replace("\r\n", "\n");
        com.nishiyu.enderframelib.core.paint.RenderFrame items = items(html, 800, 600);
        double none = frameMs(items, false, false), fast = frameMs(items, true, false), both = frameMs(items, true, true);
        System.out.printf("SOFTWARE_PAINT showcase none=%.2f ms  shortcut=%.2f ms  shortcut+tiles=%.2f ms%n", none, fast, both);
        assertTrue(fast < none, "近道ありのほうが速い");
        assertTrue(both < fast, "タイルの並列実行のほうが速い: " + both + " vs " + fast);
    }

    private static double frameMs(com.nishiyu.enderframelib.core.paint.RenderFrame items, boolean fast, boolean tiled) {
        // 毎フレーム全面を描く（同じシーンのフレームを差分で描くと描き直す範囲が空になり、何も描かない）
        SoftwareRenderBackend cpu = new SoftwareRenderBackend(800, 600, 1f, switches(fast, tiled)).partialRepaint(false);
        try {
            long now = 1000;
            for (int i = 0; i < 150; i++) cpu.render(items.at(now += 16));
            int n = 150;
            long t0 = System.nanoTime();
            for (int i = 0; i < n; i++) cpu.render(items.at(now += 16));
            double ms = (System.nanoTime() - t0) / 1e6 / n;
            return ms;
        } finally {
            cpu.close();
        }
    }
}
