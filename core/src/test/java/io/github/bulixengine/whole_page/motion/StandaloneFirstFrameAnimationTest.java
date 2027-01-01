package io.github.bulixengine.whole_page.motion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 読み込んだ時点からあるアニメーションは、最初のフレームの前にスタイルを読んでも（Java の配線が {@code getComputedStyle} を読むなど）、
 * ビューの時刻から始まる。以前は単体の窓のホスト（{@link StandaloneHost}）が最初のフレームの前の時刻を 0 と答えていたので、アニメーションが
 * 時刻 0 から始まり、時計が 1000 ms から進む面では 1000 ms 先へ飛んでいた（窓では epoch ms の分だけ飛び、1 回だけ再生するものは最初から
 * 終わっていた。デモ EyePauseApp の瞬きが起動ごとにずれた）。算出値（論理の側）と画素（描く側）の両方で見る。
 */
class StandaloneFirstFrameAnimationTest {
    private static final String HTML = "<html><head><style>body{margin:0;background:#fff}"
            + "#b{position:absolute;left:0;top:0;width:20px;height:20px;background:#000;animation:slide 1000ms linear}"
            + "@keyframes slide{from{transform:translateX(0)}to{transform:translateX(100px)}}"
            + "</style></head><body><div id=b></div></body></html>";

    @Test
    void anAnimationPresentAtLoadStartsAtTheViewTime() {
        // 時計を入れる順の 2 通り: 面を作った後に入れる・空の面に時計を入れてから読み込む
        assertEquals(List.of("computed 50", "left edge 50"), run(false));
        assertEquals(List.of("computed 50", "left edge 50"), run(true));
    }

    /** 時計 1000 ms で、最初のフレームの前に算出値を読み、1000 ms と 1500 ms に描く。1500 ms の translateX と黒い箱の左端。 */
    private static List<String> run(boolean clockBeforeLoad) {
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        try (StandaloneHost view = clockBeforeLoad ? new StandaloneHost("", 140, 40, FontResolver.FALLBACK) : new StandaloneHost(HTML, 140, 40, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(140, 40, 1f)) {
            view.clock(clock);
            if (clockBeforeLoad) view.load(HTML);
            var doc = view.document();
            doc.getDefaultView().getComputedStyle(doc.getElementById("b")).getPropertyValue("transform"); // 最初のフレームの前に読む
            view.frame(clock.millis(), cpu, true);
            clock.advanceMillis(500);
            view.frame(clock.millis(), cpu, true);
            String t = doc.getDefaultView().getComputedStyle(doc.getElementById("b")).getPropertyValue("transform");
            String tx = t.startsWith("matrix(") ? String.valueOf(Math.round(Double.parseDouble(t.substring(7, t.length() - 1).split(",")[4].trim()))) : t;
            int left = -1;
            for (int x = 0; x < 140 && left < 0; x++) if ((cpu.pixmap().get(x, 10) & 0xFF) < 128) left = x;
            return List.of("computed " + tx, "left edge " + left);
        }
    }
}
