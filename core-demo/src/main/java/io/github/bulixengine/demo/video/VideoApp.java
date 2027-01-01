package io.github.bulixengine.demo.video;

import io.github.bulixengine.api.event.KeyboardEvent;
import io.github.bulixengine.api.event.MouseEvent;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.html.HTMLMediaElement;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.host_media.VideoDecoderBridge;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.demo.DemoLaunch;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * 動画の再生の操作を確かめる頁（計画書 §3.8 BX-216 ⑤・⑥）。{@code <video>} を Java の分離器と OS のデコーダ（{@code :core-desktop}）で
 * 再生し、ボタンとキーから {@code Element} の再生の API（{@code play}・{@code pause}・{@code setCurrentTime}・{@code setPlaybackRate}）を呼ぶ:
 * 再生 / 一時停止・停止（一時停止して先頭へ）・先頭・±5 秒・±10 秒・終わりの 3 秒前・0.25〜4 倍。進み具合の帯のクリックでその位置へ移る。
 * 位置・長さ・状態・速さを 100 ms ごとに出し、操作を右の欄に記録する。
 *
 * <p>動画は頁のディレクトリの下のファイルだけを読む（{@code ImageProvider.Web} の規則）。既定は {@code core-demo/src/main/resources/video/media/sample.mp4}
 * （素材は利用者が置く。リポジトリには入れない）。{@code -Dvideo.src=media/other.webm} で頁からの相対パスを替えられる。
 * <pre>
 * ./gradlew :core-desktop:runVideo                                  窓で表示
 * ./gradlew :core-desktop:runVideo -Dvideo.src=media/other.webm     別の動画
 * </pre>
 * 復号の口（Java の分離器と OS のデコーダ）は {@code :core-desktop} にあるので、{@code :core} の demo のクラスパスだけで
 * {@code main} を直に起動する（IDE の実行ボタンなど）と動画は開かない。その場合は頁にそう出す。
 */
public final class VideoApp {
    private VideoApp() {}

    static final String PAGE = "core-demo/src/main/resources/video/video.html";
    static final String DEFAULT_SRC = "media/sample.mp4";
    static final double[] RATES = {0.25, 0.5, 1, 1.5, 2, 4};
    static final int LOG_LINES = 16;

    public static void main(String[] args) throws Exception {
        DemoLaunch.open(PAGE, 1280, 760, args, VideoApp::wire);
    }

    static void wire(StandaloneHost view) {
        Document doc = view.document();
        HTMLMediaElement video = (HTMLMediaElement) doc.getElementById("video");
        String src = System.getProperty("video.src", DEFAULT_SRC);
        if (!src.equals(video.getAttribute("src"))) video.setAttribute("src", src);
        doc.getElementById("srcName").setTextContent(src);
        Path file = Path.of(PAGE).getParent().resolve(src);
        Element notice = doc.getElementById("notice");
        if (!VideoDecoderBridge.installed().supported()) {
            // 復号の口はデスクトップのモジュール（:core-desktop）が出す。:core の demo だけのクラスパス（IDE の main の実行など）には無い
            notice.setTextContent("動画の復号の口がクラスパスにありません（./gradlew :core-desktop:runVideo で起動する）");
            notice.getClassList().add("on");
        } else if (!Files.isRegularFile(file)) {
            notice.setTextContent("動画が見つかりません: " + file + "（mp4・webm・ogg・mp3 を置いてから開き直す）");
            notice.getClassList().add("on");
        }

        Deque<String> log = new ArrayDeque<>();
        Element logBox = doc.getElementById("log");
        long t0 = Clock.SYSTEM.millis();
        java.util.function.Consumer<String> record = msg -> {
            double now = (Clock.SYSTEM.millis() - t0) / 1000.0;
            log.addFirst(String.format(Locale.ROOT, "%7.2fs  %-20s @%s", now, msg, clock(video.getCurrentTime())));
            while (log.size() > LOG_LINES) log.removeLast();
            logBox.setTextContent(String.join("\n", log));
        };

        Runnable toggle = () -> {
            if (video.isPaused() || video.isEnded()) {
                video.play();
                record.accept("play()");
            } else {
                video.pause();
                record.accept("pause()");
            }
        };
        Runnable stop = () -> {
            video.pause();
            video.setCurrentTime(0);
            record.accept("stop (pause+0)");
        };
        java.util.function.DoubleConsumer seekTo = s -> {
            double d = video.getDuration();
            double t = Math.max(0, Double.isNaN(d) ? s : Math.min(s, d));
            video.setCurrentTime(t);
            record.accept("currentTime=" + seconds(t));
        };
        java.util.function.DoubleConsumer skip = d -> {
            seekTo.accept(video.getCurrentTime() + d);
        };
        java.util.function.DoubleConsumer rate = r -> {
            video.setPlaybackRate(r);
            record.accept("playbackRate=" + seconds(r));
        };
        java.util.function.IntConsumer stepRate = dir -> {
            double cur = video.getPlaybackRate();
            int i = 0;
            while (i < RATES.length - 1 && RATES[i] < cur - 1e-9) i++;
            int next = Math.max(0, Math.min(RATES.length - 1, i + dir));
            rate.accept(RATES[next]);
        };

        doc.getElementById("toggle").addEventListener("click", e -> toggle.run());
        doc.getElementById("stop").addEventListener("click", e -> stop.run());
        doc.getElementById("head").addEventListener("click", e -> seekTo.accept(0));
        doc.getElementById("nearEnd").addEventListener("click", e -> {
            double d = video.getDuration();
            if (Double.isNaN(d)) {
                record.accept("duration unknown");
            } else {
                seekTo.accept(Math.max(0, d - 3));
            }
        });
        List<Element> rateButtons = new ArrayList<>();
        for (Node n : doc.querySelectorAll("button[data-skip]")) {
            Element b = (Element) n;
            double d = Double.parseDouble(b.getDataset().get("skip"));
            b.addEventListener("click", e -> skip.accept(d));
        }
        for (Node n : doc.querySelectorAll("button[data-rate]")) {
            Element b = (Element) n;
            double r = Double.parseDouble(b.getDataset().get("rate"));
            b.addEventListener("click", e -> rate.accept(r));
            rateButtons.add(b);
        }

        // 進み具合の帯: クリックの位置（clientX）の帯の中の割合へ移る
        Element bar = doc.getElementById("bar");
        bar.addEventListener("click", e -> {
            double d = video.getDuration();
            DOMRect r = bar.getBoundingClientRect();
            if (Double.isNaN(d) || r.getWidth() <= 0) return;
            if (!(e instanceof MouseEvent m)) return;
            double f = Math.max(0, Math.min(1, (m.getClientX() - r.getLeft()) / r.getWidth()));
            seekTo.accept(f * d);
        });

        doc.addEventListener("keydown", e -> {
            String key = ((KeyboardEvent) e).getKey();
            switch (key) {
                case " " -> toggle.run();
                case "s", "S" -> stop.run();
                case "ArrowLeft" -> skip.accept(-5);
                case "ArrowRight" -> skip.accept(5);
                case "j", "J" -> skip.accept(-10);
                case "l", "L" -> skip.accept(10);
                case "0" -> seekTo.accept(0);
                case "ArrowUp" -> stepRate.accept(1);
                case "ArrowDown" -> stepRate.accept(-1);
                default -> { return; }
            }
            e.preventDefault();
        });

        Element time = doc.getElementById("time");
        Element state = doc.getElementById("state");
        Element rateLabel = doc.getElementById("rate");
        Element fill = doc.getElementById("fill");
        Element toggleButton = doc.getElementById("toggle");
        boolean[] wasEnded = {false};
        Runnable show = () -> {
            double pos = video.getCurrentTime();
            double dur = video.getDuration();
            boolean ended = video.isEnded();
            boolean paused = video.isPaused();
            time.setTextContent(clock(pos) + " / " + (Double.isNaN(dur) ? "--:--.-" : clock(dur)));
            state.setTextContent(ended ? "終了" : paused ? "一時停止" : "再生中");
            state.getClassList().toggle("playing", !ended && !paused);
            state.getClassList().toggle("ended", ended);
            double r = video.getPlaybackRate();
            rateLabel.setTextContent(seconds(r) + "×");
            for (Element b : rateButtons) b.getClassList().toggle("on", Math.abs(Double.parseDouble(b.getDataset().get("rate")) - r) < 1e-9);
            toggleButton.setTextContent(paused || ended ? "再生" : "一時停止");
            double f = Double.isNaN(dur) || dur <= 0 ? 0 : Math.max(0, Math.min(1, pos / dur));
            fill.getStyle().setProperty("width", String.format(Locale.ROOT, "%.2f%%", f * 100));
            if (ended && !wasEnded[0]) record.accept("ended");
            wasEnded[0] = ended;
        };
        show.run();
        view.timers().setInterval(show, 100);
    }

    /** {@code mm:ss.s}。 */
    static String clock(double s) {
        if (Double.isNaN(s) || s < 0) return "--:--.-";
        int tenths = (int) Math.round(s * 10);
        return String.format(Locale.ROOT, "%02d:%02d.%d", tenths / 600, tenths / 10 % 60, tenths % 10);
    }

    /** 余分な 0 を付けない数（{@code 1.5}・{@code 2}・{@code 0.25}）。 */
    static String seconds(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "");
    }
}
