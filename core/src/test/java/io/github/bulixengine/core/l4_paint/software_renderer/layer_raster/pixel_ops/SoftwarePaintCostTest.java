package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.SceneRasterizer;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.RasterProbe;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.TestDocuments;
import io.github.bulixengine.test_support.page_samples.TestBoxes;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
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
    private static final Path FIXTURES = TestDocuments.DIR;

    private static io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items(String html, int w, int h) {
        var document = DocumentLoader.parseDocument(html, "", w, h);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(document, w, h, Map.of(), new ScrollState(), FontResolver.FALLBACK, new InteractionState()).scene());
        return io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(document, w, h, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK,
                new io.github.bulixengine.core.l2_document.dom.InteractionState()).renderFrame(); // シーンのフレーム（BX-209B で列だけのフレームを消した）
    }

    private static SceneRasterizer.Switches switches(boolean fast, boolean strips) {
        return SceneRasterizer.Switches.DEFAULT.withFastSolid(fast).withStrips(strips);
    }

    private static int[] render(io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items, int w, int h, boolean fast, boolean strips) {
        SoftwareRenderBackend cpu = new SoftwareRenderBackend(w, h, 1f, switches(fast, strips));
        try {
            cpu.render(items.at(1000));
            return cpu.pixmap().pixels().clone();
        } finally {
            cpu.close();
        }
    }

    /** 基準（近道なし・帯なし）と、近道／帯の 3 つの組み合わせで画素が完全に一致する。 */
    private static void assertSame(String what, io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items, int w, int h) {
        int[] base = render(items, w, h, false, false);
        boolean[][] modes = {{true, false}, {false, true}, {true, true}};
        for (boolean[] m : modes) {
            int[] a = render(items, w, h, m[0], m[1]);
            for (int i = 0; i < a.length; i++) {
                if (a[i] != base[i]) fail(what + " [近道=" + m[0] + " 帯=" + m[1] + "]: 画素 (" + (i % w) + "," + (i / w) + ") 基準=" + Integer.toHexString(base[i]) + " 実際=" + Integer.toHexString(a[i]));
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
            io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame its = items(sb.toString(), 640, 480);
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
     * BX-237: ぼかした外側の影は、影を抜く穴（箱そのもの）の被覆率 1 の内側を距離を測らずに飛ばす（カードの影は面積のほとんどが穴）。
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
     * BX-269: ぼかしの無い外側の影（箱を穴として抜く輪）と、斜めの姿勢（回転・傾き）の近道（領域を画面へ写した四角形の行ごとの区間）で、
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

    /**
     * BX-253: 箱の飾りを乱数で組み合わせた文書（{@link io.github.bulixengine.test_support.page_samples.DecorationCorpus}。GPU と CPU の比較と同じ。
     * 辺ごとの幅と色・楕円の角・半透明・影の 3 種・輪郭線・破線と点線・変形）で、形の値から導く近道あり／なしの画素が完全に一致する。
     */
    @Test
    void randomDecorationsAreIdenticalWithAndWithoutTheShortcut() {
        int w = io.github.bulixengine.test_support.page_samples.DecorationCorpus.W, h = io.github.bulixengine.test_support.page_samples.DecorationCorpus.H;
        for (int seed = 0; seed < 16; seed++) {
            assertSame("飾り " + seed, items(io.github.bulixengine.test_support.page_samples.DecorationCorpus.doc(5000 + seed, true), w, h), w, h);
        }
    }

    /**
     * BX-253: 穴の角が平たい楕円（20px / 1px）の影の輪。楕円の近似の距離は外接矩形から半画素より外でも半画素を下回るので、外接矩形＋半画素を
     * 穴の縁の届く範囲とした手組みの近道（BX-269）は、穴の角の右下の 1 画素を影の色で埋めた（シェーダーは 94%）。形の値は範囲を半径の比で広げる。
     */
    @Test
    void flatEllipticalHoleCornersAreIdenticalWithAndWithoutTheShortcut() {
        String[] boxes = {"border-radius:20px / 1px;box-shadow:30px 50px 0 0 #000", "border-radius:1px / 20px;box-shadow:50px 30px 0 0 #000",
                "border-radius:40px / 2px;box-shadow:-30px 45px 0 3px #c03;transform:scale(1.5)",
                "border-radius:20px / 1px;border:3px solid;border-color:#c03 #36c #3a7 #fc0"};
        StringBuilder d = new StringBuilder("<html><head><style>body{margin:0;background:#fff}</style></head><body>");
        for (int i = 0; i < boxes.length; i++) {
            d.append("<div style=\"position:absolute;left:").append(40 + (i % 2) * 300).append("px;top:").append(40 + (i / 2) * 200)
                    .append("px;width:100px;height:100px;background:transparent;").append(boxes[i]).append("\"></div>");
        }
        assertSame("平たい楕円の穴", items(d.append("</body></html>").toString(), 640, 480), 640, 480);
    }

    private static final String PNG4 = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAIAAAAmkwkpAAAAG0lEQVR4nGP4z8AARAwLwAiFA+F+OMEARCgcAInbEVlQ+3eaAAAAAElFTkSuQmCC"; // 4×4

    /** 塗りの命令を作る画像以外の全ての形（背景・角丸・枠線の各種・輪郭線・円の枠線・影の 3 種・グラデーションの 4 種・文字と縁取り）。 */
    private static final String[] SLANTED_KINDS = {
            "background:#c03",
            "background:#c03;border-radius:14px",
            "background:#c03;border-radius:30px / 9px",
            "border:5px solid #36c",
            "border:1px solid #36c",
            "border:6px solid;border-color:#36c #c03 #3a7 #fc0;border-radius:16px",
            "border:4px dashed #36c;border-radius:10px",
            "border:5px dotted #36c",
            "outline:3px solid #36c;background:#fff",
            "border:6px solid;border-color:#36c #c03 #3a7 #fc0;border-radius:50%",
            "background:#fff;box-shadow:4px 6px 12px 3px rgba(0,0,0,.5)",
            "background:transparent;box-shadow:0 0 0 7px #c03",
            "background:#fff;box-shadow:inset 3px 4px 10px 2px rgba(200,0,0,.7)",
            "background:linear-gradient(37deg,#c03,#36c 60%,#fc0)",
            "background:radial-gradient(circle at 30% 40%,#c03,#36c);border-radius:12px",
            "background:conic-gradient(#c03,#36c,#fc0)",
            "background:repeating-linear-gradient(to right,#c03 0,#36c 7px)",
            "background:#eee;color:#123;font-size:22px;-webkit-text-stroke:2px #c03",
    };

    /** 回転・大きい回転と拡大・傾き・0.5 倍未満の縮小を伴う回転・90°・縦横で違う拡縮。 */
    private static final String[] SLANTED_POSES = {"rotate(17deg)", "rotate(63.5deg) scale(1.6)", "skew(-24deg,9deg)", "rotate(31deg) scale(0.3)",
            "rotate(90deg)", "rotate(200deg) scale(0.7,1.9)"};

    /**
     * {@link #SLANTED_KINDS} を姿勢 {@code pose} で並べた文書（切り抜く親の縁にかかる 1 つを足す）。{@code img} なら拡大して貼る画像
     * （画像の要素 2 つと背景の画像 1 つ）を足す。画像は貼った範囲の縁の被覆率を持たず、縦横で違う拡縮では局所の範囲の外へにじむ
     * （軸平行の姿勢では外接矩形が切る。斜めの姿勢では描く範囲が同じく切る）。
     */
    private static String slantedDoc(String pose, int seed, boolean img) {
        StringBuilder d = new StringBuilder("<html><head><style>body{margin:0;background:#f3f4f6}"
                + ".clip{position:absolute;left:470px;top:330px;width:150px;height:130px;overflow:hidden;border-radius:14px}</style></head><body>");
        for (int i = 0; i < SLANTED_KINDS.length; i++) {
            int k = seed + i, x = 20 + (i % 5) * 120, y = 20 + (i / 5) * 110, w = 37 + (k * 13) % 50, h = 23 + (k * 7) % 40;
            d.append("<div style=\"position:absolute;left:").append(x).append("px;top:").append(y).append("px;width:").append(w).append("px;height:")
                    .append(h).append("px;").append(SLANTED_KINDS[i]).append(";transform:").append(pose).append("\">")
                    .append(i == SLANTED_KINDS.length - 1 ? "Ag" : "").append("</div>");
        }
        if (img) { // 拡大して貼る画像（余白を残して収める・引き伸ばす）
            for (int i = 0; i < 2; i++) {
                d.append("<img src=\"").append(PNG4).append("\" style=\"position:absolute;left:").append(380 + 120 * i).append("px;top:350px;width:")
                        .append(57 + 9 * i).append("px;height:").append(31 + 5 * i).append("px;object-fit:").append(i == 0 ? "contain" : "fill")
                        .append(";transform:").append(pose).append("\">");
            }
            d.append("<div style=\"position:absolute;left:150px;top:425px;width:61px;height:29px;background:url(").append(PNG4)
                    .append(") center/100% 100% no-repeat;transform:").append(pose).append("\"></div>");
        }
        d.append("<div class=clip><div style=\"margin:12px 0 0 -24px;width:110px;height:70px;background:linear-gradient(#c03,#36c);"
                + "border:3px solid #fc0;border-radius:12px;box-shadow:0 3px 9px #000;transform:").append(pose).append("\"></div></div>");
        return d.append("</body></html>").toString();
    }

    /**
     * BX-270: 斜めの姿勢の命令は、外接矩形のうち画素の正方形が描く範囲（局所の範囲を写した四角形）に触れない画素でシェーダーを呼ばない。
     * 塗りの命令を作る全ての形と画像の要素を、回転・傾き・縮小を伴う回転で描き、近道（行ごとに埋める内側の四角形）あり／なしの画素が
     * 完全に一致する。
     */
    @Test
    void slantedShapesOfEveryKindAreIdenticalWithAndWithoutTheShortcut() {
        for (int p = 0; p < SLANTED_POSES.length; p++) {
            assertSame("斜めの形 " + SLANTED_POSES[p], items(slantedDoc(SLANTED_POSES[p], 7 * p, true), 640, 480), 640, 480);
        }
    }

    /**
     * BX-270: 描く範囲の外で飛ばす画素では、シェーダーが必ず 0 を返す（飛ばしても描く結果は変わらない）。診断の口 {@link RasterProbe} で
     * 受け付けた塗りの命令ごとに、描く範囲 {@link PixelOps#touchSpan} の外の画素の中心でシェーダーを呼んで確かめる（画像を除く全ての形。
     * 画像は範囲の外へにじむので、描く範囲が切る: 下の {@link #rotatedContainedImageDoesNotBleedOutsideItsPlacement}）。飛ばす画素が十分あること（範囲の外を本当に飛ばしていること）も見る。
     */
    @Test
    void shadersReturnZeroOnEveryPixelOutsideTheDrawnRange() {
        long[] skipped = {0};
        List<String> bad = new java.util.ArrayList<>();
        RasterProbe.Sink sink = new RasterProbe.Sink() {
            final int[] span = new int[2];
            @Override public void op(Op op) {
                if (!(op instanceof PixelOps.PaintOp p) || !p.bounded) return;
                for (int y = op.y0; y < op.y1; y++) {
                    boolean any = PixelOps.touchSpan(p.bound, y, op.x0, op.x1, span);
                    for (int x = op.x0; x < op.x1; x++) {
                        if (any && x >= span[0] && x < span[1]) continue;
                        skipped[0]++;
                        int c = p.shader.shade((float) p.inv.applyX(x + 0.5, y + 0.5), (float) p.inv.applyY(x + 0.5, y + 0.5));
                        if (c != 0 && bad.size() < 5) bad.add("(" + x + "," + y + ") = " + Integer.toHexString(c));
                    }
                }
            }
            @Override public void layer(RasterProbe.Layer kind, int[] region) {}
        };
        for (int p = 0; p < SLANTED_POSES.length; p++) {
            SoftwareRenderBackend cpu = new SoftwareRenderBackend(640, 480, 1f);
            try {
                cpu.probe().attach(sink);
                cpu.render(items(slantedDoc(SLANTED_POSES[p], 7 * p, false), 640, 480).at(1000));
            } finally {
                cpu.close();
            }
            assertEquals(List.of(), bad, "描く範囲の外でシェーダーが色を返した: " + SLANTED_POSES[p]);
        }
        assertTrue(skipped[0] > 10_000, "斜めの姿勢で外接矩形の隅を飛ばしていない: " + skipped[0]);
    }

    /**
     * BX-270 で直した不具合: 拡大して余白を残して収めた画像（{@code object-fit: contain}）を回すと、双一次補間が貼った範囲の外へ半テクセル
     * （ここでは約 3.9px）にじみ、余白に端の画素の色が帯になって出ていた（軸平行の姿勢では外接矩形が切るので出ない）。貼った範囲
     * （31×31 の正方形）を 1.5px 広げた範囲の外は地の色のまま。
     */
    @Test
    void rotatedContainedImageDoesNotBleedOutsideItsPlacement() {
        int bg = 0xFFF3F4F6, x = 200, y = 150, w = 57, h = 31;
        String html = "<html><head><style>body{margin:0;background:#f3f4f6}</style></head><body><img src=\"" + PNG4
                + "\" style=\"position:absolute;left:" + x + "px;top:" + y + "px;width:" + w + "px;height:" + h + "px;object-fit:contain;"
                + "transform:rotate(17deg)\"></body></html>";
        int[] px = render(items(html, 480, 360), 480, 360, true, true);
        double t = Math.toRadians(17), cx = x + w / 2.0, cy = y + h / 2.0;
        int painted = 0;
        for (int py = 0; py < 360; py++) {
            for (int qx = 0; qx < 480; qx++) {
                double dx = qx + 0.5 - cx, dy = py + 0.5 - cy;
                double lx = dx * Math.cos(t) + dy * Math.sin(t), ly = -dx * Math.sin(t) + dy * Math.cos(t);
                boolean outside = Math.abs(lx) > Math.min(w, h) / 2.0 + 1.5 || Math.abs(ly) > Math.min(w, h) / 2.0 + 1.5;
                int c = px[py * 480 + qx];
                if (!outside) { if (c != bg) painted++; continue; }
                if (c != bg) fail("貼った範囲の外 (" + qx + "," + py + ") に色 " + Integer.toHexString(c));
            }
        }
        assertTrue(painted > 200, "画像を描いていない: " + painted);
    }

    private static String rgb(Random rnd) {
        return String.format("rgba(%d,%d,%d,%.2f)", rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256), 0.3 + rnd.nextInt(70) / 100.0);
    }

    /** 並列に実行しても毎回同じ画素になる（帯の中で命令の順が守られ、帯同士は独立）。 */
    @Test
    void parallelRenderIsDeterministic() throws Exception {
        String html = Files.readString(FIXTURES.resolve("showcase.html"), StandardCharsets.UTF_8).replace(CRLF, LF);
        io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items = items(html, 800, 600);
        int[] first = render(items, 800, 600, true, true);
        for (int i = 0; i < 25; i++) assertArrayEquals(first, render(items, 800, 600, true, true), "繰り返し " + i);
    }

    @Test
    void shortcutAndStripsAreFasterOnTheShowcase() throws Exception {
        String html = Files.readString(FIXTURES.resolve("showcase.html"), StandardCharsets.UTF_8).replace("\r\n", "\n");
        io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items = items(html, 800, 600);
        double none = frameMs(items, false, false), fast = frameMs(items, true, false), both = frameMs(items, true, true);
        System.out.printf("SOFTWARE_PAINT showcase none=%.2f ms  shortcut=%.2f ms  shortcut+strips=%.2f ms%n", none, fast, both);
        assertTrue(fast < none, "近道ありのほうが速い");
        assertTrue(both < fast, "帯の並列実行のほうが速い: " + both + " vs " + fast);
    }

    private static double frameMs(io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items, boolean fast, boolean strips) {
        // 毎フレーム全面を描く（同じシーンのフレームを差分で描くと描き直す範囲が空になり、何も描かない）
        SoftwareRenderBackend cpu = new SoftwareRenderBackend(800, 600, 1f, switches(fast, strips)).partialRepaint(false);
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
