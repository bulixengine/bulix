package io.github.bulixengine.benchmark.paper_experiments;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;

import java.util.List;
import io.github.bulixengine.api.dom.FrameRequestCallback;

/**
 * 記録した入力の列を、{@link View.Builder#manualTime} の面で決まった時刻に流し直す見本（BX-384A。PX の比較実験で
 * Chrome の {@code --deterministic-mode} と同じ頁・同じ入力の列を流したものの :core 版）。
 *
 * <p>1 枚に、hover で始まる遷移（transform・背景色）・回り続けるキーフレーム・クリックから 250 ms 後にタイマーで出す通知（不透明度の遷移）・
 * ホイールのスクロール・{@code requestAnimationFrame} で動く棒を置く。ホストは 60 Hz（16 ms おき）でフレームを出し、
 * {@code stepMs} ごとの標本の時刻で画素のハッシュを採り、その時刻の入力を渡す。</p>
 */
public final class ReplayScenario {

    /** 1 回の再生の結果: 標本ごとの画素のハッシュと、文書の状態（通知の class・スクロール箱の位置）。 */
    public record Run(long[] pixels, String[] states) {}

    /** 入力の 1 件（{@code t} ms の標本を採った直後に渡す）。 */
    public record Input(long t, String type, double x, double y, double notches) {}

    /** Chrome の実験と同じ入力の列: hover → ボタンを押す → 離れる → スクロール箱でホイール。 */
    public static final List<Input> LOG = List.of(
            new Input(200, "move", 140, 100, 0),
            new Input(700, "click", 100, 240, 0),
            new Input(1500, "move", 500, 560, 0),
            new Input(1600, "wheel", 190, 400, -5));

    private ReplayScenario() {}

    /** 基準の頁（遷移 300 ms ease・回転 1 s）。 */
    public static String page() {
        return page("300ms ease", "1s");
    }

    /** 遷移（{@code transition} の長さと緩急）と回転の周期を差し替えた頁（前後の比較・別案の分岐に使う）。 */
    public static String page(String transition, String spinPeriod) {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 40; i++) rows.append("<div>row ").append(i).append("</div>");
        return "<html><head><style>"
                + "body{margin:0;font:16px sans-serif;background:#fff}"
                + "#card{position:absolute;left:40px;top:40px;width:200px;height:120px;background:#4a7;"
                + "transition:transform " + transition + ", background-color " + transition + "}"
                + "#card:hover{transform:scale(1.25) rotate(8deg);background:#a47}"
                + "#spin{position:absolute;left:600px;top:40px;width:60px;height:60px;background:#47a;animation:spin " + spinPeriod + " linear infinite}"
                + "@keyframes spin{to{transform:rotate(360deg)}}"
                + "#btn{position:absolute;left:40px;top:220px;width:120px;height:40px}"
                + "#toast{position:absolute;left:200px;top:220px;padding:8px;background:#333;color:#fff;opacity:0;transition:opacity 200ms}"
                + "#toast.show{opacity:1}"
                + "#scroller{position:absolute;left:40px;top:300px;width:300px;height:200px;overflow:auto;border:1px solid #888}"
                + "#scroller div{height:40px;border-bottom:1px solid #ccc}"
                + "#bar{position:absolute;left:400px;top:300px;width:20px;height:20px;background:#e83}"
                + "</style></head><body>"
                + "<div id=\"card\"></div><div id=\"spin\"></div>"
                + "<button id=\"btn\">Save</button><div id=\"toast\">Saved</div>"
                + "<div id=\"scroller\">" + rows + "</div><div id=\"bar\"></div>"
                + "</body></html>";
    }

    /**
     * 比べる版（Chrome 版の {@code core/src/benchmark/paper_experiments/page.html?v=} と同じ）: base・layout（カードを 4px 下げる）・
     * motion（遷移だけ 800 ms linear）・text（ボタンの文字）・refactor（見た目を変えずに CSS を書き換える）。
     */
    public static String variant(String v) {
        String base = page();
        String out = switch (v) {
            case "base" -> base;
            case "layout" -> base.replace("#card{position:absolute;left:40px;top:40px;", "#card{position:absolute;left:40px;top:44px;");
            case "motion" -> page("800ms linear", "1s");
            case "text" -> base.replace(">Save<", ">Store<");
            case "refactor" -> base.replace("#btn{position:absolute;left:40px;", "#btn{position:absolute;left:0;margin-left:40px;");
            default -> throw new IllegalArgumentException("unknown variant: " + v);
        };
        if (!"base".equals(v) && out.equals(base)) throw new IllegalStateException("variant did not change the page: " + v);
        return out;
    }

    /** 文書の振る舞いを Java で付ける（Chrome 版の頁の script と同じ: クリックで 250 ms 後に通知・rAF で棒を動かす）。 */
    public static void wire(View s) {
        var window = s.window();
        var dom = window.getDocument();
        var toast = dom.getElementById("toast");
        dom.getElementById("btn").addEventListener("click", e -> window.setTimeout(() -> toast.setAttribute("class", "show"), 250));
        var bar = dom.getElementById("bar");
        FrameRequestCallback[] loop = new FrameRequestCallback[1];
        loop[0] = t -> {
            bar.setAttribute("style", "left:" + (400 + (long) (t / 5) % 300) + "px");
            window.requestAnimationFrame(loop[0]);
        };
        window.requestAnimationFrame(loop[0]);
    }

    /** 入力を面へ渡す。 */
    static void apply(View s, Input in) {
        s.input().dispatch(HostInput.pointerMove(in.x(), in.y()));
        switch (in.type()) {
            case "click" -> {
                s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
                s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            }
            case "wheel" -> s.input().dispatch(HostInput.wheel(0, in.notches()));
            default -> { }
        }
    }

    /**
     * {@code page} を 800×600 の CPU の面で開き、{@link #LOG} を流して {@code 0..endMs} の {@code stepMs} ごとの標本を採る。
     * 書体は内蔵の標準フォントだけ（OS に依らない）。
     */
    public static Run run(String page, int stepMs, int endMs) {
        return run(page, stepMs, endMs, false);
    }

    /**
     * 全部入りの版（Chrome 版の頁の {@code ?common} を付けない版と同じ）: スクロール箱を {@code scroll-behavior: smooth} にし、クリックで
     * {@code scrollTop = 600} にする（プログラムからのスムーズスクロール）。減速の曲線は Chrome と違うので、比べるのは決定性だけ。
     */
    public static Run runFull(int stepMs, int endMs) {
        return run(page().replace("#scroller{position:absolute;", "#scroller{scroll-behavior:smooth;position:absolute;"), stepMs, endMs, true);
    }

    private static Run run(String page, int stepMs, int endMs, boolean smoothScrollOnClick) {
        try (View s = BulixEngine.html(page).size(800, 600).systemFonts(false).clearColor(0xFFFFFFFF).manualTime().build()) {
            wire(s);
            if (smoothScrollOnClick) {
                var sc = s.window().getDocument().getElementById("scroller");
                s.window().getDocument().getElementById("btn").addEventListener("click", e -> sc.setScrollTop(600));
            }
            long[] out = new long[endMs / stepMs + 1];
            String[] states = new String[out.length];
            for (int i = 0, t = 0; t <= endMs; t += stepMs, i++) {
                if (t > 0) {
                    for (long k = t - stepMs + 16; k < t; k += 16) s.frame(k, false); // 60 Hz のホストの間のフレーム
                }
                s.frame(t, true);
                out[i] = hash(s.pixels());
                var toast = s.window().getDocument().getElementById("toast");
                states[i] = toast.getAttribute("class") + "|" + s.window().getDocument().getElementById("scroller").getScrollTop();
                for (Input in : LOG) if (in.t() == t) apply(s, in);
            }
            return new Run(out, states);
        }
    }

    /** 画素の列の 64 bit の FNV-1a。 */
    public static long hash(int[] px) {
        long h = 0xcbf29ce484222325L;
        for (int p : px) {
            h ^= p;
            h *= 0x100000001b3L;
        }
        return h;
    }
}
