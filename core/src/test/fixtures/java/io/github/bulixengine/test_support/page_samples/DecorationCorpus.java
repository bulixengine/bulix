package io.github.bulixengine.test_support.page_samples;

import java.util.Random;

/**
 * 箱の飾り（背景・角丸・枠線・影・輪郭線）を乱数で組み合わせた文書（BX-253）。CPU の描画器の近道あり／なしの一致と、GPU と CPU の画素の
 * 比較（GPU のシェーダーは CPU の近道と独立した物差し）が同じ文書を使う。
 *
 * <p>角の丸み（円・角ごと・楕円・50%・半辺を超える）・辺ごとの幅と色・半透明の枠線と背景・透明な背景・ぼかしの無い影（正負の広がり・ずらし）・
 * ぼかした影・内側の影・複数の影・輪郭線・端数の位置・変形（拡縮・回転・傾き・縦横で違う拡縮）・不透明度を混ぜる。</p>
 */
public final class DecorationCorpus {
    private DecorationCorpus() {}

    public static final int W = 640, H = 480;

    /** {@code seed} から決まる 1 つの文書（{@link #W} × {@link #H}）。{@code dashes} なら点線・破線の枠線も混ぜる。 */
    public static String doc(int seed, boolean dashes) {
        Random rnd = new Random(seed);
        StringBuilder d = new StringBuilder("<html><head><style>body{margin:0;background:#")
                .append(Integer.toHexString(0x100000 + rnd.nextInt(0xEFFFFF))).append("}</style></head><body>");
        for (int i = 0; i < 14; i++) {
            int w = 1 + rnd.nextInt(150), h = 1 + rnd.nextInt(110);
            String x = rnd.nextInt(520) + (rnd.nextInt(3) == 0 ? ".37" : ""), y = rnd.nextInt(380) + (rnd.nextInt(3) == 0 ? ".5" : "");
            StringBuilder s = new StringBuilder("position:absolute;left:").append(x).append("px;top:").append(y).append("px;width:")
                    .append(w).append("px;height:").append(h).append("px;");
            s.append("border-radius:").append(switch (rnd.nextInt(7)) {
                case 0 -> "0";
                case 1 -> rnd.nextInt(40) + "px";
                case 2 -> rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px " + rnd.nextInt(30) + "px";
                case 3 -> (1 + rnd.nextInt(40)) + "px / " + (1 + rnd.nextInt(14)) + "px";
                case 4 -> "50%";
                case 5 -> rnd.nextInt(20) + "px " + rnd.nextInt(40) + "px / " + rnd.nextInt(40) + "px " + rnd.nextInt(10) + "px";
                default -> (60 + rnd.nextInt(60)) + "px";
            }).append(';');
            s.append("background:").append(switch (rnd.nextInt(5)) {
                case 0 -> "transparent";
                case 1 -> rgba(rnd);
                case 2 -> "linear-gradient(" + rnd.nextInt(360) + "deg," + rgb(rnd) + "," + rgb(rnd) + ")";
                default -> rgb(rnd);
            }).append(';');
            switch (rnd.nextInt(dashes ? 6 : 5)) {
                case 0 -> { }
                case 1 -> s.append("border:").append(1 + rnd.nextInt(9)).append("px solid ").append(rgb(rnd)).append(';');
                case 2 -> s.append("border-style:solid;border-width:").append(rnd.nextInt(9)).append("px ").append(rnd.nextInt(9)).append("px ")
                        .append(rnd.nextInt(9)).append("px ").append(rnd.nextInt(9)).append("px;border-color:").append(rgb(rnd)).append(' ')
                        .append(rgb(rnd)).append(' ').append(rgb(rnd)).append(' ').append(rgb(rnd)).append(';');
                case 3 -> s.append("border:").append(1 + rnd.nextInt(7)).append("px solid ").append(rgba(rnd)).append(';');
                case 4 -> s.append("border:").append(2 + rnd.nextInt(10)).append("px solid;border-color:").append(rgb(rnd)).append(' ')
                        .append(rgb(rnd)).append(';');
                default -> s.append("border:").append(1 + rnd.nextInt(5)).append("px ").append(rnd.nextBoolean() ? "dashed " : "dotted ")
                        .append(rgb(rnd)).append(';');
            }
            switch (rnd.nextInt(6)) {
                case 0, 1 -> { }
                case 2 -> s.append("box-shadow:").append(rnd.nextInt(17) - 8).append("px ").append(rnd.nextInt(17) - 8).append("px 0 ")
                        .append(rnd.nextInt(15) - 4).append("px ").append(rgba(rnd)).append(';');
                case 3 -> s.append("box-shadow:").append(rnd.nextInt(17) - 8).append("px ").append(rnd.nextInt(17) - 8).append("px ")
                        .append(1 + rnd.nextInt(20)).append("px ").append(rnd.nextInt(13) - 4).append("px ").append(rgba(rnd)).append(';');
                case 4 -> s.append("box-shadow:inset ").append(rnd.nextInt(13) - 6).append("px ").append(rnd.nextInt(13) - 6).append("px ")
                        .append(rnd.nextInt(14)).append("px ").append(rnd.nextInt(9) - 2).append("px ").append(rgba(rnd)).append(';');
                default -> s.append("box-shadow:0 0 0 ").append(1 + rnd.nextInt(6)).append("px ").append(rgb(rnd)).append(", ")
                        .append(rnd.nextInt(9) - 4).append("px ").append(rnd.nextInt(9) - 4).append("px ").append(rnd.nextInt(12)).append("px ")
                        .append(rgba(rnd)).append(';');
            }
            if (rnd.nextInt(6) == 0) s.append("outline:").append(1 + rnd.nextInt(4)).append("px solid ").append(rgb(rnd)).append(";outline-offset:")
                    .append(rnd.nextInt(5)).append("px;");
            s.append(switch (rnd.nextInt(8)) {
                case 0 -> "transform:scale(" + (0.4 + rnd.nextInt(180) / 100.0) + ");";
                case 1 -> "transform:rotate(" + rnd.nextInt(360) + "." + rnd.nextInt(10) + "deg);";
                case 2 -> "transform:translate(" + rnd.nextInt(20) + ".37px," + rnd.nextInt(20) + ".61px) scale(1.3, 0.8);";
                case 3 -> "transform:skew(" + (rnd.nextInt(50) - 25) + "deg," + (rnd.nextInt(20) - 10) + "deg);";
                case 4 -> "opacity:" + (0.2 + rnd.nextInt(80) / 100.0) + ";";
                default -> "";
            });
            d.append("<div style=\"").append(s).append("\"></div>");
        }
        return d.append("</body></html>").toString();
    }

    private static String rgb(Random rnd) {
        return String.format("#%06x", rnd.nextInt(0x1000000));
    }

    private static String rgba(Random rnd) {
        return String.format("rgba(%d,%d,%d,%.3f)", rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256), (20 + rnd.nextInt(236)) / 255.0);
    }
}
