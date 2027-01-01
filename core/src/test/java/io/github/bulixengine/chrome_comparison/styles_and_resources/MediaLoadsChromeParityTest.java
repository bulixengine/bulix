package io.github.bulixengine.chrome_comparison.styles_and_resources;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.AddEventListenerOptions;
import io.github.bulixengine.api.event.EventTarget;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.html.HTMLImageElement;
import io.github.bulixengine.api.html.HTMLMediaElement;
import io.github.bulixengine.api.html.HTMLTemplateElement;
import io.github.bulixengine.core.l5_host.view_surface.ViewInternals;
import io.github.bulixengine.spi.image.EncodedImage;
import io.github.bulixengine.spi.image.HostImage;
import io.github.bulixengine.spi.image.ImageSource;
import io.github.bulixengine.spi.media.VideoDecoder;
import io.github.bulixengine.spi.media.VideoStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 画像の {@code load}・{@code error} と動画の {@code loadeddata}・{@code error} の届き方を、実機の Chrome で測った表（{@code chrome_comparison/activation/chrome-media-loads.txt}。
 * {@code scripts/chrome-recordings/media-loads.mjs} が書く）と照合する（BX-397）。することの名前は、両方で同じ。
 *
 * <p>すぐ返るファイルは一時の置き場から読み、{@code slow-} のファイルは、静かになるのを待つとき（{@link Rig#quiet}）まで返さない。</p>
 */
class MediaLoadsChromeParityTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/activation/chrome-media-loads.txt");
    /** 比べるイベント（ほかの、取得の段階のイベントは送らない）。 */
    private static final Set<String> COMPARED = Set.of("load", "error", "loadeddata");

    /** Chrome と違う所（することの名前 → このエンジンの結果）。 */
    private static final Map<String, String> DIFFERENT = Map.of(
            // 失敗の応答（404）に付いた画像は使わない。ここではファイルが無い
            "missing with a picture", "| error@i:t[done 0x0 gone-a.png] | done 0x0 gone-a.png",
            // SVG は HTML の読み方で解くので、閉じていないタグも読める
            "broken svg", "| load@i:t[done 300x150 broken.svg] | done 300x150 broken.svg",
            // complete と naturalWidth は、前に読んだ画像でも、結果を知らせるときに変わる（届くイベントは同じ）
            "second after the first", "load@i:t[done 8x6 a.png] ~ (wait 0x0 -) load@c:t[done 8x6 a.png] (done 8x6 a.png) | | done 8x6 a.png",
            // 動画は、文書の中で描かれるときに開く
            "video detached", "| | ok",
            "video hidden", "| | ok",
            "video removed while loading", "| | ok",
            // 再生中の動画に同じ src を書いても、開き直さずに続ける
            "video same src after load", "loadeddata@i:t[ok] ~ | | ok");
    /** 2 つの要素が同じ画像を待つ組（Chrome でも順が走らせるたびに変わる）: 順は比べない。 */
    private static final Set<String> ANY_ORDER = Set.of("two of the same", "cloned while loading");

    @TempDir
    static Path files;

    private interface Act {
        void run(Rig r);
    }

    private static final Map<String, Act> ACTS = new LinkedHashMap<>();

    private static void act(String name, Act act) {
        ACTS.put(name, act);
    }

    static {
        act("attached", r -> { r.add(r.i); r.src(r.i, "a.png"); });
        act("detached", r -> r.src(r.i, "a.png"));
        act("hidden", r -> { r.display(r.i, "none"); r.add(r.i); r.src(r.i, "a.png"); });
        act("src then attached", r -> { r.src(r.i, "a.png"); r.add(r.i); });
        act("parsed", r -> { r.host.setInnerHTML("<img id=i src=a.png>"); r.watch((Element) r.host.getFirstChild()); });
        act("parsed detached", r -> {
            Element d = r.doc.createElement("div");
            d.setInnerHTML("<img id=i src=a.png>");
            r.watch((Element) d.getFirstChild());
        });
        for (String[] f : new String[][] {{"missing", "no.png"}, {"missing with a picture", "gone-a.png"}, {"broken", "broken.png"}, {"no bytes", "empty.png"},
                {"cut short", "cut.png"}, {"broken pixels", "body.png"}, {"svg with a size", "sized.svg"}, {"svg with a ratio", "ratio.svg"},
                {"svg with a wide ratio", "wide.svg"},
                {"svg with a width and a ratio", "width.svg"}, {"svg with a width", "only.svg"}, {"svg with nothing", "bare.svg"}, {"broken svg", "broken.svg"}, {"broken data", "data:image/png;base64,AAAA"}, {"empty src", ""}}) {
            act(f[0], r -> { r.add(r.i); r.src(r.i, f[1]); });
        }
        act("broken detached", r -> r.src(r.i, "broken.png"));
        act("data", r -> { r.add(r.i); r.src(r.i, "data:image/png;base64," + Base64.getEncoder().encodeToString(png(8, 6, 0xFF0000))); });
        act("nothing", r -> r.add(r.i));
        act("src removed at once", r -> { r.add(r.i); r.src(r.i, "a.png"); r.i.removeAttribute("src"); });
        act("src removed while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.png"); r.tick(); r.i.removeAttribute("src"); });
        act("src removed after load", r -> { r.loaded("a.png"); r.i.removeAttribute("src"); });
        act("src emptied after load", r -> { r.loaded("a.png"); r.src(r.i, ""); });
        act("replaced at once", r -> { r.add(r.i); r.src(r.i, "a.png"); r.src(r.i, "b.png"); });
        act("replaced while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.png"); r.tick(); r.src(r.i, "b.png"); });
        act("replaced by broken while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.png"); r.tick(); r.src(r.i, "broken.png"); });
        act("broken replaced while loading", r -> { r.add(r.i); r.src(r.i, "slow-broken.png"); r.tick(); r.src(r.i, "b.png"); });
        act("replaced after load", r -> { r.loaded("a.png"); r.src(r.i, "slow-b.png"); r.mark(r.i); r.tick(); r.mark(r.i); });
        act("replaced by broken after load", r -> { r.loaded("a.png"); r.src(r.i, "broken.png"); });
        act("broken replaced", r -> { r.loaded("broken.png"); r.src(r.i, "b.png"); });
        act("same src at once", r -> { r.add(r.i); r.src(r.i, "a.png"); r.src(r.i, "a.png"); });
        act("same src while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.png"); r.tick(); r.src(r.i, "slow-a.png"); });
        act("same src after load", r -> { r.loaded("a.png"); r.src(r.i, "a.png"); });
        act("same broken src again", r -> { r.loaded("broken.png"); r.src(r.i, "broken.png"); });
        act("back to the first", r -> { r.loaded("a.png"); r.src(r.i, "b.png"); r.quiet(); r.src(r.i, "a.png"); });
        act("moved while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.png"); r.tick(); r.other.append(r.i); });
        act("moved after load", r -> { r.loaded("a.png"); r.other.append(r.i); });
        act("removed while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.png"); r.tick(); r.i.remove(); });
        act("broken removed while loading", r -> { r.add(r.i); r.src(r.i, "slow-broken.png"); r.tick(); r.i.remove(); });
        act("removed after load", r -> { r.loaded("a.png"); r.i.remove(); });
        act("shown after load", r -> { r.display(r.i, "none"); r.loaded("a.png"); r.display(r.i, ""); });
        act("next in load", r -> { r.once("load", () -> r.src(r.i, "b.png")); r.add(r.i); r.src(r.i, "a.png"); });
        act("fallback in error", r -> { r.once("error", () -> r.src(r.i, "b.png")); r.add(r.i); r.src(r.i, "broken.png"); });
        act("removed in load", r -> { r.once("load", () -> r.i.remove()); r.add(r.i); r.src(r.i, "a.png"); });
        act("srcset", r -> { r.add(r.i); r.i.setAttribute("srcset", "a.png 1x"); });
        act("srcset over src", r -> { r.add(r.i); r.i.setAttribute("srcset", "a.png 1x"); r.src(r.i, "b.png"); });
        act("srcset 2x", r -> { r.add(r.i); r.i.setAttribute("srcset", "a.png 2x"); });
        act("srcset with widths", r -> { r.add(r.i); r.i.setAttribute("sizes", "4px"); r.i.setAttribute("srcset", "a.png 8w"); });
        act("srcset added after load", r -> { r.loaded("b.png"); r.i.setAttribute("srcset", "a.png 1x"); });
        act("srcset removed after load", r -> { r.i.setAttribute("srcset", "a.png 1x"); r.loaded("b.png"); r.i.removeAttribute("srcset"); });
        act("sizes changed after load", r -> {
            r.add(r.i);
            r.i.setAttribute("sizes", "4px");
            r.i.setAttribute("srcset", "a.png 8w");
            r.quiet();
            r.i.setAttribute("sizes", "8px");
        });
        act("alt changed after load", r -> { r.loaded("a.png"); r.i.setAttribute("alt", "x"); r.i.setAttribute("width", "20"); });
        act("cloned after load", r -> { r.loaded("a.png"); r.watch((Element) r.i.cloneNode()).setId("c"); });
        act("cloned while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.png"); r.tick(); r.watch((Element) r.i.cloneNode()).setId("c"); });
        act("two of the same", r -> { r.add(r.i); r.src(r.i, "a.png"); r.second(); });
        act("second after the first", r -> {
            r.loaded("a.png");
            Element c = r.second();
            r.mark(c);
            r.tick();
            r.mark(c);
        });
        act("in an inert document", r -> r.watch(r.inert()));
        act("adopted from an inert document", r -> r.add(r.watch(r.inert())));
        act("in a template", r -> r.watch(r.templated()));
        act("template cloned", r -> r.watch((Element) r.templated().cloneNode()).setId("c"));
        act("document ends while loading", r -> r.ends("img", "slow-a.png"));
        act("path", r -> {
            r.hear(r.doc, "document");
            r.hear(r.view.window(), "window");
            r.hear(r.host, "host");
            r.add(r.i);
            r.src(r.i, "a.png");
        });

        act("video", r -> { r.add(r.i); r.src(r.i, "a.mp4"); });
        act("video webm", r -> { r.add(r.i); r.src(r.i, "b.webm"); });
        act("video detached", r -> r.src(r.i, "a.mp4"));
        act("video hidden", r -> { r.display(r.i, "none"); r.add(r.i); r.src(r.i, "a.mp4"); });
        act("audio", r -> { r.add(r.i); r.src(r.i, "a.mp3"); });
        act("video missing", r -> { r.add(r.i); r.src(r.i, "no.mp4"); });
        act("video broken", r -> { r.add(r.i); r.src(r.i, "broken.mp4"); });
        act("audio missing", r -> { r.add(r.i); r.src(r.i, "no.mp3"); });
        act("video without src", r -> r.add(r.i));
        act("video empty src", r -> { r.add(r.i); r.src(r.i, ""); });
        act("video replaced while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.mp4"); r.tick(); r.src(r.i, "b.webm"); });
        act("video broken replaced while loading", r -> { r.add(r.i); r.src(r.i, "slow-broken.mp4"); r.tick(); r.src(r.i, "b.webm"); });
        act("video replaced after load", r -> { r.loaded("a.mp4"); r.src(r.i, "b.webm"); });
        act("video replaced by broken after load", r -> { r.loaded("a.mp4"); r.src(r.i, "broken.mp4"); });
        act("video broken replaced", r -> { r.loaded("broken.mp4"); r.src(r.i, "a.mp4"); r.mark(r.i); });
        act("video same src after load", r -> { r.loaded("a.mp4"); r.src(r.i, "a.mp4"); });
        act("video same broken src again", r -> { r.loaded("broken.mp4"); r.src(r.i, "broken.mp4"); r.mark(r.i); });
        act("video src removed after load", r -> { r.loaded("a.mp4"); r.i.removeAttribute("src"); });
        act("video src removed after an error", r -> { r.loaded("broken.mp4"); r.i.removeAttribute("src"); r.mark(r.i); });
        act("video moved while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.mp4"); r.tick(); r.other.append(r.i); });
        act("video moved after load", r -> { r.loaded("a.mp4"); r.other.append(r.i); });
        act("video removed while loading", r -> { r.add(r.i); r.src(r.i, "slow-a.mp4"); r.tick(); r.i.remove(); });
        act("video fallback in error", r -> { r.once("error", () -> r.src(r.i, "a.mp4")); r.add(r.i); r.src(r.i, "broken.mp4"); });
        act("video document ends while loading", r -> r.ends("video", "slow-a.mp4"));
    }

    @Test
    void everyRowOfTheTableMatches() throws IOException {
        writeFiles();
        Map<String, String> chrome = new LinkedHashMap<>();
        for (String line : Files.readAllLines(TABLE)) {
            if (line.startsWith("#") || line.isBlank()) continue;
            String[] c = line.split(" => ", 2);
            chrome.put(c[0], compared(c[1]));
        }
        assertEquals(new TreeSet<>(chrome.keySet()), new TreeSet<>(ACTS.keySet()), "表と試験の組が違う");
        List<String> failures = new ArrayList<>();
        for (Map.Entry<String, Act> e : ACTS.entrySet()) {
            String want = chrome.get(e.getKey()), got, known = DIFFERENT.get(e.getKey());
            try (Rig r = new Rig(e.getKey())) {
                got = r.run(e.getValue());
            }
            if (known != null) {
                assertTrue(!known.equals(want), "Chrome と同じになった。DIFFERENT から外す: " + e.getKey());
                want = known;
            }
            if (ANY_ORDER.contains(e.getKey()) ? !sorted(got).equals(sorted(want)) : !got.equals(want)) failures.add(e.getKey() + "\n    Chrome: " + chrome.get(e.getKey()) + "\n    here:   " + got);
        }
        assertEquals(0, failures.size(), ACTS.size() + " 組のうち " + failures.size() + " 組が違う\n" + String.join("\n", failures));
    }

    private static List<String> sorted(String row) {
        return Arrays.stream(row.split(" (?=load@)")).map(s -> s.replaceFirst(" \\|.*", "")).sorted().toList();
    }

    /** 表の 1 行から、比べないイベントを除く。 */
    private static String compared(String row) {
        List<String> kept = new ArrayList<>();
        for (String token : row.split(" (?=[^ ]*[@~|(<>])")) { // 値の中の空白では切らない
            int at = token.indexOf('@');
            if (at < 0 || COMPARED.contains(token.substring(0, at))) kept.add(token.replaceFirst(":ct\\[", ":t[")); // Chrome は再生のイベントを取り消せる形で送る（標準は取り消せない。既定の動作は無い）
        }
        return String.join(" ", kept);
    }

    private static final class Rig implements AutoCloseable {
        final List<String> log = new ArrayList<>();
        final CountDownLatch gate = new CountDownLatch(1);
        final Set<String> asked = new HashSet<>(), released = new HashSet<>();
        final List<Element> media = new ArrayList<>();
        /** 結果を聞いた再生の {@code src}。 */
        final Map<Element, String> heard = new HashMap<>();
        final BulixEngine engine;
        final View view;
        final Document doc;
        final Element host, other;
        /** 表の {@code i}（音では {@code a}）。 */
        final Element i;
        private long now;

        Rig(String name) {
            engine = BulixEngine.builder().videoDecoder(new Decoder(gate)).build();
            view = engine.createView().html("<!DOCTYPE html><div id=host></div><div id=other></div>").size(400, 300).manualTime().localImages(files).videos(true)
                    .images(new Slow(this)).build();
            view.frame(0, true);
            doc = view.window().getDocument();
            host = doc.getElementById("host");
            other = doc.getElementById("other");
            i = watch(doc.createElement(name.startsWith("video") ? "video" : name.startsWith("audio") ? "audio" : "img"));
            i.setId(name.startsWith("audio") ? "a" : "i");
        }

        String run(Act act) {
            act.run(this);
            log.add("|");
            quiet();
            log.removeLast();
            log.add("| " + state(i));
            return String.join(" ", log);
        }

        void add(Element e) {
            host.append(e);
        }

        void src(Element e, String src) {
            if (!src.equals(e.getAttribute("src")) || e instanceof HTMLMediaElement m && m.getError() != null) heard.remove(e);
            e.setAttribute("src", src);
        }

        void loaded(String src) {
            add(i);
            src(i, src);
            quiet();
        }

        void display(Element e, String value) {
            ((HTMLElement) e).getStyle().setProperty("display", value);
        }

        Element second() {
            Element c = watch(doc.createElement("img"));
            c.setId("c");
            add(c);
            src(c, "a.png");
            return c;
        }

        /** 読んでいる途中で文書を替える（表では、枠の中の文書を外す）。 */
        void ends(String tag, String src) {
            Element x = watch(doc.createElement(tag));
            x.setId("i");
            add(x);
            src(x, src);
            tick();
            view.load("<p>next");
        }

        Element inert() {
            return view.window().newDOMParser().parseFromString("<img id=i src=a.png>", "text/html").querySelector("img");
        }

        Element templated() {
            host.setInnerHTML("<template><img id=i src=a.png></template>");
            return (Element) ((HTMLTemplateElement) host.getFirstChild()).getContent().getFirstChild();
        }

        Element watch(Element e) {
            for (String type : COMPARED) {
                e.addEventListener(type, ev -> {
                    if (e instanceof HTMLMediaElement) heard.put(e, e.getAttribute("src"));
                    log.add(type + "@" + e.getId() + ":" + (ev.isBubbles() ? "b" : "") + (ev.isCancelable() ? "c" : "") + (ev.isTrusted() ? "t" : "")
                            + "[" + state(e) + "]");
                });
            }
            if (e instanceof HTMLMediaElement) media.add(e);
            return e;
        }

        void once(String type, Runnable then) {
            i.addEventListener(type, e -> then.run(), new AddEventListenerOptions(false, false, true, null));
        }

        void hear(EventTarget target, String name) {
            for (String type : List.of("load", "error")) {
                for (boolean capture : new boolean[] {true, false}) {
                    target.addEventListener(type, e -> {
                        if (e.getTarget() == i) log.add(name + (capture ? ">" : "<"));
                    }, capture);
                }
            }
        }

        void mark(Element e) {
            log.add("(" + state(e) + ")");
        }

        /** 次のタスク: 遅いファイルのほかは済む。 */
        void tick() {
            for (int n = 0; n < 3; n++) {
                view.frame(now += 16, true);
                ViewInternals.settleImages(view);
            }
        }

        /** 静かになるまで: 遅いファイルも返す。 */
        void quiet() {
            tick();
            released.addAll(asked);
            gate.countDown();
            view.invalidate().images();
            long until = System.nanoTime() + 10_000_000_000L; // 再生は別のスレッドで開く。来るはずの結果が来ないときの打ち切り
            do {
                tick();
            } while (opening() && System.nanoTime() < until);
            log.add("~");
        }

        /** 描かれていて、まだ結果を聞いていない再生があるか。 */
        private boolean opening() {
            for (Element m : media) {
                String src = m.getAttribute("src");
                if (src != null && m.isConnected() && m.getOwnerDocument() == view.window().getDocument() && m.getBoundingClientRect().getWidth() > 0
                        && !src.equals(heard.get(m))) return true;
            }
            return false;
        }

        private static String state(Element e) {
            if (e instanceof HTMLMediaElement m) return m.getError() == null ? "ok" : "E" + m.getError().getCode();
            HTMLImageElement img = (HTMLImageElement) e;
            String at = img.getCurrentSrc();
            return (img.isComplete() ? "done " : "wait ") + img.getNaturalWidth() + "x" + img.getNaturalHeight() + " "
                    + (at.isEmpty() ? "-" : at.startsWith("data:") ? "data" : at.replaceFirst("^slow-", ""));
        }

        @Override
        public void close() {
            gate.countDown();
            view.close();
            engine.close();
        }
    }

    /** {@code slow-} の画像: 放すまでは取り寄せの途中。 */
    private record Slow(Rig rig) implements ImageSource {
        @Override
        public HostImage load(String src) {
            if (!src.startsWith("slow-")) return null;
            rig.asked.add(src);
            try {
                return rig.released.contains(src) ? new EncodedImage(Files.readAllBytes(files.resolve(src.substring(5)))) : null;
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }

        @Override
        public boolean isPending(String src) {
            return src.startsWith("slow-") && !rig.released.contains(src);
        }
    }

    /** 名前に {@code broken} があれば開けず、{@code slow-} なら放すまで開き終えない復号の口。 */
    private record Decoder(CountDownLatch gate) implements VideoDecoder {
        @Override
        public VideoStream open(String src) throws IOException {
            if (src.contains("slow-")) io.github.bulixengine.test_support.ThreadWaits.awaitUninterruptibly(gate);
            if (src.contains("broken")) throw new IOException("壊れている");
            return new Still();
        }
    }

    private static final class Still implements VideoStream {
        @Override public int width() { return 4; }
        @Override public int height() { return 4; }
        @Override public boolean hasAudio() { return false; }
        @Override public int audioSampleRate() { return 0; }
        @Override public int audioChannels() { return 0; }
        @Override public boolean readFrame(int[] argb) { return false; }
        @Override public int readAudio(ByteBuffer dst, int maxBytes) { return 0; }
        @Override public void setPaused(boolean p) { }
        @Override public void seek(long micros) { }
        @Override public long positionMicros() { return 0; }
        @Override public long durationMicros() { return 1_000_000; }
        @Override public void close() { }
    }

    // ---- ファイル（scripts/chrome-recordings/media-loads.mjs と同じ中身）

    private static void writeFiles() throws IOException {
        byte[] a = png(8, 6, 0xFF0000), body = a.clone();
        Arrays.fill(body, 45, body.length - 20, (byte) 0x55);
        Map<String, byte[]> all = new HashMap<>(Map.of("a.png", a, "b.png", png(10, 4, 0x0000FF), "cut.png", Arrays.copyOf(a, a.length - 24), "body.png", body,
                "broken.png", text("not an image at all, really"), "empty.png", new byte[0]));
        all.put("sized.svg", svg("width=\"30\" height=\"20\""));
        all.put("ratio.svg", svg("viewBox=\"0 0 10 20\""));
        all.put("wide.svg", svg("viewBox=\"0 0 80 20\""));
        all.put("width.svg", svg("width=\"40\" viewBox=\"0 0 10 20\""));
        all.put("only.svg", svg("width=\"40\""));
        all.put("bare.svg", svg(""));
        all.put("broken.svg", text("<svg xmlns=\"http://www.w3.org/2000/svg\"><rect"));
        for (String m : List.of("a.mp4", "slow-a.mp4", "b.webm", "a.mp3", "broken.mp4", "slow-broken.mp4")) all.put(m, text(m)); // 中身は Decoder が決める
        for (Map.Entry<String, byte[]> f : all.entrySet()) Files.write(files.resolve(f.getKey()), f.getValue());
    }

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] svg(String attributes) {
        return text("<svg xmlns=\"http://www.w3.org/2000/svg\" " + attributes + "><rect width=\"10\" height=\"10\"/></svg>");
    }

    private static byte[] png(int w, int h, int rgb) {
        try {
            ByteArrayOutputStream rows = new ByteArrayOutputStream(), out = new ByteArrayOutputStream();
            try (DeflaterOutputStream z = new DeflaterOutputStream(rows)) {
                for (int y = 0; y < h; y++) {
                    z.write(0);
                    for (int x = 0; x < w; x++) z.write(new byte[] {(byte) (rgb >> 16), (byte) (rgb >> 8), (byte) rgb});
                }
            }
            out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10});
            chunk(out, "IHDR", ByteBuffer.allocate(13).putInt(w).putInt(h).put((byte) 8).put((byte) 2).array());
            chunk(out, "IDAT", rows.toByteArray());
            chunk(out, "IEND", new byte[0]);
            return out.toByteArray();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        DataOutputStream d = new DataOutputStream(out);
        byte[] name = type.getBytes(StandardCharsets.ISO_8859_1);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        d.writeInt(data.length);
        d.write(name);
        d.write(data);
        d.writeInt((int) crc.getValue());
    }
}
