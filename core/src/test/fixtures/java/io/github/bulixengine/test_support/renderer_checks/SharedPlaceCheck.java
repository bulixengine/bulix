package io.github.bulixengine.test_support.renderer_checks;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.frame.ResourceBudget;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.spi.element.HostDrawing;
import io.github.bulixengine.spi.element.IntrinsicSize;
import io.github.bulixengine.spi.gpu.HostGpu;
import io.github.bulixengine.spi.image.SurfaceImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 同じホストの場所のビューが、シェーダーと作業用の層を分け合っても、どの絵も 1 枚だけで描いたものと 1 画素も違わない（BX-403。GL と Vulkan の実物で
 * 同じ筋書きを回す）。交互に描く・描き手の中で別のビューを描く・片方だけ閉じる・片方だけ大きさを変える・見えなくする・予算を変える、のどれでも。
 */
public final class SharedPlaceCheck {
    private static final int STEPS = 9;

    private SharedPlaceCheck() { }

    /** 全ての筋書き。{@code host} は、呼ぶたびに別の口（{@code HostTurn}）の、同じ文脈か装置。 */
    public static void check(Supplier<HostGpu> host) {
        takingTurns(host);
        insideAPainter(host, ResourceBudget.UNLIMITED);
        insideAPainter(host, 0);
        oneCloses(host);
        oneIsResized(host);
        oneIsHidden(host);
        anyBudget(host);
        differentPlaces(host);
    }

    /** 作業用の層を何種類も使う頁。{@code hue} で頁ごとに色を変える（ほかの頁の層の残りが見えたら、差になる）。 */
    private static String page(int hue, String inside) {
        String c = "hsl(" + hue + ",80%,45%)", d = "hsl(" + (hue + 120) + ",70%,60%)";
        StringBuilder many = new StringBuilder("polygon(");
        for (int i = 0; i < 90; i++) { // 辺の多い切り抜き: GPU の層で開けず、描いた画素を途中で読み戻す
            many.append(i == 0 ? "" : ",").append(Math.round(50 + 50 * Math.cos(i * Math.PI / 45))).append("% ").append(Math.round(50 + 50 * Math.sin(i * Math.PI / 45))).append('%');
        }
        return "<style>body{margin:0;height:100vh;background:linear-gradient(90deg," + d + ",#fff)}div{position:absolute}</style>"
                + "<div style='left:4px;top:4px;width:60px;height:40px;background:" + c + ";filter:blur(3px)'></div>"
                + "<div id=m style='left:70px;top:6px;width:44px;height:30px;background:" + c + ";filter:drop-shadow(5px 4px 2px #123)'>t</div>"
                + "<div style='left:8px;top:60px;width:50px;height:36px;background:" + d + ";clip-path:circle(40%);opacity:.7'>" + inside + "</div>"
                + "<div style='left:70px;top:56px;width:60px;height:40px;filter:blur(1px) sepia(.4)'>" + inside + "<b style='opacity:.5'>text</b></div>"
                + "<div style='left:30px;top:20px;width:60px;height:50px;backdrop-filter:blur(4px)'></div>"
                + "<div style='left:90px;top:30px;width:40px;height:40px;backdrop-filter:invert(1);clip-path:" + many + ")'></div>"
                + "<div style='left:20px;top:80px;width:70px;height:20px;background:" + c + ";mix-blend-mode:multiply'></div>"
                // 描いた画素を読み戻す（溜めた命令を途中で流す）物の後に、同じグループの中でホストの描き手を呼ぶ
                + "<div style='left:60px;top:66px;width:70px;height:40px;background:" + d + ";opacity:.8'>"
                + "<div style='left:2px;top:2px;width:30px;height:30px;backdrop-filter:invert(1);clip-path:" + many + ")'></div>"
                + "<div style='left:40px;top:8px'>" + inside + "</div></div>";
    }

    private static View.Builder builder(View.Builder b, HostGpu host, String html, int w, int h, Runnable painter) {
        return b.html(html).size(w, h).manualTime().target(BulixEngine.Target.GPU).hostDevice(host)
                .extension(ctx -> ctx.elements().define("x-host").intrinsicSize(a -> IntrinsicSize.of(12, 12)).renderer(slot -> {
                    painter.run();
                    int[] px = new int[slot.pixelWidth() * slot.pixelHeight()];
                    java.util.Arrays.fill(px, 0xFF20A060);
                    return HostDrawing.pixels(SurfaceImage.of(slot.pixelWidth(), slot.pixelHeight(), px));
                }).register());
    }

    /** ビュー 1 枚と、同じ手順を 1 枚だけの別のエンジンで描いた絵。 */
    private static final class Actor {
        final View view;
        final List<int[]> alone = new ArrayList<>();
        private final int resizeAt;
        private int step;

        Actor(BulixEngine engine, HostGpu host, int hue, int w, int h, int resizeAt, Runnable painter) {
            this.resizeAt = resizeAt;
            String html = page(hue, "<x-host></x-host>");
            try (View v = builder(BulixEngine.html(html), host, html, w, h, () -> { }).build()) {
                for (int i = 0; i < STEPS; i++) {
                    move(v, i);
                    alone.add(v.pixels().clone());
                }
            }
            view = builder(engine.createView(), host, html, w, h, painter).build();
        }

        Actor(BulixEngine engine, HostGpu host, int hue, int w, int h) {
            this(engine, host, hue, w, h, -1, () -> { });
        }

        private void move(View v, int i) {
            if (i == resizeAt) v.resize(150, 118);
            HTMLElement m = (HTMLElement) v.window().getDocument().getElementById("m");
            m.getStyle().setProperty("left", 70 - 7 * i + "px");
            m.getStyle().setProperty("height", 30 + i + "px");
            v.frame(16 * i, true);
        }

        void draw(String when) {
            move(view, step);
            assertArrayEquals(alone.get(step), view.pixels(), when + "（" + step + " 手目）: 1 枚だけで描いた絵と違う");
            step++;
        }
    }

    private static long layers(BulixEngine engine) {
        return engine.budget().usage().categories().get("gpu.work");
    }

    /** 交互に描く。同じ大きさの頁なら、何枚でも層の量は 1 枚のときと同じ。 */
    private static void takingTurns(Supplier<HostGpu> host) {
        HostGpu gpu = host.get();
        long one;
        try (BulixEngine engine = BulixEngine.builder().build()) {
            Actor a = new Actor(engine, gpu, 10, 140, 110);
            for (int i = 0; i < 3; i++) a.draw("1 枚");
            one = layers(engine);
            assertTrue(one > 0, "作業用の層を使う頁であること");
        }
        try (BulixEngine engine = BulixEngine.builder().build()) {
            Actor[] same = {new Actor(engine, gpu, 10, 140, 110), new Actor(engine, gpu, 130, 140, 110), new Actor(engine, gpu, 250, 140, 110)};
            for (int i = 0; i < 4; i++) for (Actor a : same) a.draw("交互");
            assertEquals(one, layers(engine), "同じ大きさの頁 3 枚の作業用の層の量");
            assertEquals(0, same[0].view.resourceUsage().categories().get("gpu.work"), "分け合う層は、エンジンの合計だけが数える");
            Actor small = new Actor(engine, gpu, 60, 100, 90);
            for (int i = 0; i < 4; i++) {
                small.draw("大きさの違う頁");
                for (Actor a : same) a.draw("大きさの違う頁と交互");
            }
            for (Actor a : same) a.view.close();
            small.draw("ほかを全て閉じた後");
        }
    }

    /** 描き手の中で別のビューを描く: 外のビューは、層を借りて命令を溜めている途中。 */
    private static void insideAPainter(Supplier<HostGpu> host, long limit) {
        HostGpu gpu = host.get();
        try (BulixEngine engine = BulixEngine.builder().build()) {
            engine.budget().limits(ResourceBudget.UNLIMITED, limit);
            Actor inner = new Actor(engine, gpu, 200, 140, 110);
            int[] calls = new int[1];
            Actor outer = new Actor(engine, gpu, 20, 140, 110, -1, () -> {
                if (calls[0]++ % 2 == 0 && inner.step < STEPS) inner.draw("描き手の中");
            });
            for (int i = 0; i < STEPS; i++) outer.draw("描き手の外");
            assertTrue(inner.step > 2, "描き手の中で描いた場面であること: " + inner.step);
        }
    }

    private static void oneCloses(Supplier<HostGpu> host) {
        HostGpu gpu = host.get();
        try (BulixEngine engine = BulixEngine.builder().build()) {
            Actor a = new Actor(engine, gpu, 40, 140, 110), b = new Actor(engine, gpu, 160, 140, 110);
            for (int i = 0; i < 3; i++) {
                a.draw("閉じる前");
                b.draw("閉じる前");
            }
            a.view.close(); // 層もシェーダーも a が先に作った
            for (int i = 0; i < 3; i++) b.draw("先に作った方が閉じた後");
            Actor c = new Actor(engine, gpu, 280, 140, 110);
            for (int i = 0; i < 3; i++) {
                c.draw("後から開いた");
                b.draw("ほかが後から開いた");
            }
            b.view.close();
            c.view.close();
            assertEquals(0, layers(engine), "全て閉じた後の作業用の層");
        }
    }

    private static void oneIsResized(Supplier<HostGpu> host) {
        HostGpu gpu = host.get();
        try (BulixEngine engine = BulixEngine.builder().build()) {
            Actor a = new Actor(engine, gpu, 40, 140, 110, 4, () -> { }), b = new Actor(engine, gpu, 160, 140, 110);
            for (int i = 0; i < STEPS; i++) {
                a.draw("途中で大きさを変える");
                b.draw("ほかが途中で大きさを変える");
            }
        }
    }

    private static void oneIsHidden(Supplier<HostGpu> host) {
        HostGpu gpu = host.get();
        try (BulixEngine engine = BulixEngine.builder().build()) {
            Actor a = new Actor(engine, gpu, 40, 140, 110), b = new Actor(engine, gpu, 160, 140, 110);
            for (int i = 0; i < 3; i++) {
                a.draw("見える間");
                b.draw("見える間");
            }
            a.view.setVisible(false);
            engine.budget().trim();
            assertFalse(a.view.frame(40, false));
            b.view.frame(40, false);
            assertTrue(a.view.texture().isEmpty(), "描画先を返した");
            assertEquals(0, a.view.resourceUsage().gpuBytes());
            assertEquals(0, layers(engine), "空きの層を全て返した");
            b.draw("ほかが見えない間");
            assertArrayEquals(a.alone.get(2), a.view.pixels(), "返した後の絵");
            a.view.setVisible(true);
            for (int i = 0; i < 3; i++) {
                a.draw("また見える");
                b.draw("また見える");
            }
        }
    }

    /** どの予算でも同じ絵。描き終えたら、作業用の層は予算まで返す。 */
    private static void anyBudget(Supplier<HostGpu> host) {
        HostGpu gpu = host.get();
        try (BulixEngine engine = BulixEngine.builder().build()) {
            Actor a = new Actor(engine, gpu, 40, 140, 110), b = new Actor(engine, gpu, 160, 140, 110);
            for (long limit : new long[]{ResourceBudget.UNLIMITED, 300_000, 0, 900_000, ResourceBudget.UNLIMITED}) {
                engine.budget().limits(ResourceBudget.UNLIMITED, limit);
                a.draw("予算 " + limit);
                b.draw("予算 " + limit);
                if (limit == 0) assertEquals(0, layers(engine), "予算 0 なら、描き終えた後に層を持たない");
            }
        }
    }

    /** 口が違えば、同じ装置の上でも層は分け合わない（ホストが別々の順に動かすかもしれない）。 */
    private static void differentPlaces(Supplier<HostGpu> host) {
        try (BulixEngine engine = BulixEngine.builder().build()) {
            Actor a = new Actor(engine, host.get(), 40, 140, 110);
            a.draw("1 つ目の場所");
            long one = layers(engine);
            Actor b = new Actor(engine, host.get(), 160, 140, 110);
            b.draw("2 つ目の場所");
            assertEquals(2 * one, layers(engine), "場所ごとの作業用の層");
            a.draw("1 つ目の場所");
            b.draw("2 つ目の場所");
        }
    }
}
