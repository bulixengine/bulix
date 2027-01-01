package io.github.bulixengine.benchmark.paper_experiments;

import io.github.bulixengine.api.View;

import io.github.bulixengine.api.testing.InputScript;
import io.github.bulixengine.api.testing.UiCase;
import java.util.Locale;
import io.github.bulixengine.api.dom.FrameRequestCallback;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 瞳孔の頁（PX/27 の中心の例と評価の頁。Chrome 版は {@code core/src/benchmark/paper_experiments/pupil.html}）。
 *
 * <p>光のボタンを押すと、反射の遅れ（タイマー 200 ms）の後に瞳孔が素早く縮んでゆっくり戻る（keyframes 1000 ms。縮む区間 150 ms。
 * 始めと終わりは同じ）。目に乗ると瞳孔が開き（transition 400 ms）、押すと目がボタンの方へ向く（{@code requestAnimationFrame} で毎フレーム
 * 20% ずつ近づける）。瞼は 2 s ごとに瞬く（無限の keyframes）。右のログの箱はホイールでスクロールする。</p>
 *
 * <p>版: {@code base}・{@code layout}（目を 4px 下げる）・{@code motion}（縮む区間 150 → 400 ms）・{@code text}（ボタンの文字）・
 * {@code refactor}（見た目を変えずに CSS を書き換える）・{@code latency+N}（反射の遅れ 200 → 200+N ms）・{@code constrict+N}（縮む区間 150 → 150+N ms）・
 * {@code race}（光を消しても、待っている反射のタイマーを取り消さない。消すのが点けてから 200 ms 以内のときだけ、暗いのに瞳孔が縮む）・
 * {@code hold}（動きを止めるボタン〔WCAG 2.2.2〕を足した頁: 押すと目に {@code held} が付き、瞳孔の反射と瞬きが {@code animation-play-state: paused}
 * で止まる。もう一度押すと続きから動く）・{@code holdbug}（{@code hold} の、止める規則から瞳孔が抜けた版。瞬きだけ止まる）。</p>
 *
 * <p>光のボタンは押すたびに点く・消える。消すと目は正面へ戻り、待っている反射は取り消され、途中の反射は止まる。</p>
 */
public final class PupilScenario {
    private PupilScenario() {}

    /** 評価の台本: 目に乗る → 光を押す（目から離れる）→ ログの箱でホイール。 */
    public static InputScript evalScript() {
        return InputScript.empty().move(200, 200, 130).click(700, 120, 270).wheel(2000, 570, 140, -5);
    }

    /** 中心の例の台本: 200 ms に光を押すだけ。 */
    public static InputScript centralScript() {
        return InputScript.empty().click(200, 120, 270);
    }

    /** 掃引の台本: 目に乗る → 700 ms に光を点ける → {@code offAtMs} に光を消す → ログの箱でホイール（0〜2500 ms）。 */
    public static InputScript toggleScript(double offAtMs) {
        return InputScript.empty().move(200, 200, 130).click(700, 120, 270).click(offAtMs, 120, 270).wheel(2000, 570, 140, -5);
    }

    /** 止めるボタンの台本: 200 ms に光を押し、500 ms に止め、1000 ms に続ける（0〜2500 ms）。 */
    public static InputScript holdScript() {
        return InputScript.empty().click(200, 120, 270).click(500, 260, 270).click(1000, 260, 270);
    }

    /** 版の頁と配線。 */
    public static UiCase uiCase(String variant) {
        Version v = Version.parse(variant);
        return UiCase.of(v.html()).setup(s -> wire(s, v.latencyMs(), v.cancels()));
    }

    /** 版の中身: 頁の HTML・反射の遅れ・光を消すときに待っている反射を取り消すか。 */
    public record Version(String html, int latencyMs, boolean cancels) {
        private static final Pattern STEP = Pattern.compile("(latency|constrict)\\+(\\d+)");

        public static Version parse(String variant) {
            int latency = 200;
            int constrict = 150;
            Matcher m = STEP.matcher(variant);
            if (m.matches()) {
                if ("latency".equals(m.group(1))) latency += Integer.parseInt(m.group(2));
                else constrict += Integer.parseInt(m.group(2));
            }
            if ("motion".equals(variant)) constrict = 400;
            String html = page(constrict);
            String base = page(150);
            html = switch (variant) {
                case "layout" -> html.replace("#eye{position:absolute;left:60px;top:40px;", "#eye{position:absolute;left:60px;top:44px;");
                case "text" -> html.replace(">Light<", ">Lamp<");
                case "refactor" -> html.replace("#light{position:absolute;left:60px;", "#light{position:absolute;left:0;margin-left:60px;");
                case "hold", "holdbug" -> html.replace("</style>", "#hold{position:absolute;left:200px;top:250px;width:120px;height:40px}"
                                + ("hold".equals(variant) ? "#eye.held #pupil,#eye.held #lid" : "#eye.held #lid") + "{animation-play-state:paused}</style>")
                        .replace("<div id=\"log\">", "<button id=\"hold\">Pause</button><div id=\"log\">");
                default -> html;
            };
            boolean race = "race".equals(variant);
            if (!"base".equals(variant) && !race && !m.matches() && html.equals(base)) throw new IllegalArgumentException("unknown variant: " + variant);
            return new Version(html, latency, !race);
        }
    }

    /** 縮む区間を {@code constrictMs} にした頁（keyframes の 2 つ目の位置 = constrictMs / 1000）。 */
    public static String page(int constrictMs) {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 40; i++) rows.append("<div>event ").append(i).append("</div>");
        String at = new java.math.BigDecimal(constrictMs).movePointLeft(1).stripTrailingZeros().toPlainString();
        return "<html><head><style>"
                + "body{margin:0;font:16px sans-serif;background:#fff}"
                + "#eye{position:absolute;left:60px;top:40px;width:280px;height:180px;border-radius:50%;background:#f4f1ea;border:2px solid #333;overflow:hidden}"
                + "#iris{position:absolute;left:80px;top:30px;width:120px;height:120px;border-radius:50%;background:#4a7}"
                + "#dil{position:absolute;left:30px;top:30px;width:60px;height:60px;transition:transform 400ms ease}"
                + "#eye:hover #dil{transform:scale(1.2)}"
                + "#pupil{width:60px;height:60px;border-radius:50%;background:#111}"
                + "#pupil.react{animation:reflex 1000ms ease-out}"
                + "@keyframes reflex{0%{transform:scale(1)}"
                + at + "%{transform:scale(.5)}100%{transform:scale(1)}}"
                + "#lid{position:absolute;left:0;top:0;width:280px;height:180px;background:#c96;transform:scaleY(0);transform-origin:top;animation:blink 2s infinite}"
                + "@keyframes blink{0%,94%{transform:scaleY(0)}97%{transform:scaleY(1)}100%{transform:scaleY(0)}}"
                + "#light{position:absolute;left:60px;top:250px;width:120px;height:40px}"
                + "#log{position:absolute;left:420px;top:40px;width:300px;height:200px;overflow:auto;border:1px solid #888}"
                + "#log div{height:40px;border-bottom:1px solid #ccc}"
                + "</style></head><body>"
                + "<div id=\"eye\"><div id=\"iris\"><div id=\"dil\"><div id=\"pupil\"></div></div></div><div id=\"lid\"></div></div>"
                + "<button id=\"light\">Light</button>"
                + "<div id=\"log\">" + rows + "</div>"
                + "</body></html>";
    }

    /** 振る舞い（光を消すときに待っている反射を取り消す版）。 */
    public static void wire(View s, int latencyMs) {
        wire(s, latencyMs, true);
    }

    /**
     * 振る舞い（Chrome 版の頁の script と同じ）: 点けると目がボタンへ向き、{@code latencyMs} 後に瞳孔が反射する。消すと目は正面へ戻り、
     * 反射は止まる。{@code cancels} が偽の版は、待っている反射のタイマーを取り消し忘れる。
     */
    public static void wire(View s, int latencyMs, boolean cancels) {
        var window = s.window();
        var dom = window.getDocument();
        var hold = dom.getElementById("hold"); // hold・holdbug の版だけ: 押すたびに目の held を付け外しする
        if (hold != null) {
            var eye = dom.getElementById("eye");
            hold.addEventListener("click", e -> eye.setAttribute("class", "held".equals(eye.getAttribute("class")) ? "" : "held"));
        }
        var pupil = dom.getElementById("pupil");
        var iris = dom.getElementById("iris");
        double[] g = new double[4]; // gx, gy, tx, ty
        boolean[] on = {false};
        int[] timer = {0};
        dom.getElementById("light").addEventListener("click", e -> {
            on[0] = !on[0];
            if (on[0]) {
                g[2] = -30;
                g[3] = 15;
                timer[0] = window.setTimeout(() -> pupil.setAttribute("class", "react"), latencyMs);
            } else {
                g[2] = 0;
                g[3] = 0;
                if (cancels) window.clearTimeout(timer[0]);
                pupil.setAttribute("class", "");
            }
        });
        FrameRequestCallback[] loop = new FrameRequestCallback[1];
        loop[0] = t -> {
            g[0] += (g[2] - g[0]) * 0.2;
            g[1] += (g[3] - g[1]) * 0.2;
            iris.setAttribute("style", String.format(Locale.ROOT, "transform:translate(%.2fpx,%.2fpx)", g[0], g[1]));
            window.requestAnimationFrame(loop[0]);
        };
        window.requestAnimationFrame(loop[0]);
    }
}
