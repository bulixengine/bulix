package io.github.bulixengine.platform.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.raster.image_decoding.GifAnimationTest;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ErrorReport;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.media.VideoAudioContractTest.Stream;
import io.github.bulixengine.web.HTMLMediaElement;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.Window;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 頁の {@code <video>}・{@code <audio>} の名前の読み替え（公開の {@code View.Builder#mediaNames}。BX-404）: 相対の名前を、頁の場所を知るホストが開く中身の
 * 名前にする。返した名前にも、書いた名前と同じ規則が掛かる。
 */
class MediaNamesTest {

    /** 開いた名前を覚え、名前に {@code missing} を含むものは開かない口。 */
    private static final class Decoder implements VideoDecoder {
        final List<String> opened = new CopyOnWriteArrayList<>();

        @Override
        public VideoStream open(String src) {
            opened.add(src);
            return src.contains("missing") ? null : new Stream();
        }
    }

    /** 頁 {@code mod:dir/page.html} からの相対の名前を、ブラウザーと同じに読む。名前空間・スキームつきの名前は書いたまま。 */
    private static Function<String, String> under(String dir) {
        return src -> {
            if (src.contains(":")) return null;
            Deque<String> path = new ArrayDeque<>(List.of(dir.substring(dir.indexOf(':') + 1).split("/")));
            for (String s : src.split("/")) {
                if (s.equals("..")) path.pollLast();
                else if (!s.equals(".")) path.addLast(s);
            }
            return dir.substring(0, dir.indexOf(':') + 1) + String.join("/", path);
        };
    }

    private static final List<String> WRITTEN = List.of("intro.mp4", "clips/a.webm", "../shared/b.mp3", "https://media.test/c.mp4", "other:media/d.mp4", "loop.gif");

    private static String page() {
        StringBuilder b = new StringBuilder("<html><body style='margin:0'>");
        for (String tag : List.of("video", "audio")) {
            for (String src : WRITTEN) b.append("<").append(tag).append(" src='").append(src).append("' style='width:20px;height:10px'></").append(tag).append(">");
        }
        return b.append("</body></html>").toString();
    }

    private static Set<String> names(String dir, String up) {
        return new TreeSet<>(List.of(dir + "/intro.mp4", dir + "/clips/a.webm", up + "/shared/b.mp3", "https://media.test/c.mp4", "other:media/d.mp4", dir + "/loop.gif"));
    }

    private static void until(View v, long[] t, BooleanSupplier done, String what) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "届かない: " + what);
            v.frame(t[0] += 16, true);
            Thread.onSpinWait();
        }
    }

    /** 論理の側で値を読む。 */
    private static <T> T read(View v, Function<Window, T> read) {
        AtomicReference<T> out = new AtomicReference<>();
        v.post(w -> out.set(read.apply(w))).join();
        return out.get();
    }

    private static boolean failed(Node video) {
        return ((HTMLMediaElement) video).getError() != null;
    }

    @Test
    void twoPagesOpenAtOnceReadTheirNamesFromTheirOwnPlaces() {
        Decoder a = new Decoder(), b = new Decoder();
        long[] t = {0};
        try (BulixEngine first = BulixEngine.builder().videoDecoder(a).build();
             BulixEngine second = BulixEngine.builder().videoDecoder(b).build();
             View one = first.createView().html(page()).size(400, 100).videos(true).mediaNames(under("mymod:pages/top")).build();
             View two = second.createView().html(page()).size(400, 100).videos(true).mediaNames(under("folder:deep/er")).build()) {
            until(one, t, () -> {
                two.frame(t[0], true);
                return a.opened.size() >= 12 && b.opened.size() >= 12;
            }, "動画と音 6 つずつ");
            assertEquals(names("mymod:pages/top", "mymod:pages"), new TreeSet<>(a.opened));
            assertEquals(names("folder:deep/er", "folder:deep"), new TreeSet<>(b.opened));
            assertEquals(12, a.opened.size(), "要素ごとに 1 度だけ開く: " + a.opened);
        }
    }

    /** 渡さなければ今までと同じ: 相対の名前は開かず {@code error}、ほかは書いたまま開く。 */
    @Test
    void withoutTheHookNamesAreUsedAsWritten() {
        Decoder dec = new Decoder();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html("<video id=v src='intro.mp4'></video><video src='mymod:media/d.mp4'></video>").size(700, 200).videos(true).build()) {
            until(v, t, () -> read(v, w -> failed(w.getDocument().getElementById("v"))), "error");
            until(v, t, () -> !dec.opened.isEmpty(), "ホストの名前");
            assertEquals(List.of("mymod:media/d.mp4"), dec.opened);
        }
    }

    /** 聞くのは再生 1 つに 1 度（組み直し・描き直しでは聞かない）。中身を替えたとき・失敗した再生を書き直したとき・頁を替えたときに、また聞く。 */
    @Test
    void theHookIsAskedOncePerPlaybackOnTheLogicSide() {
        Decoder dec = new Decoder();
        List<String> asked = new CopyOnWriteArrayList<>();
        Set<Thread> threads = java.util.concurrent.ConcurrentHashMap.newKeySet();
        String[] dir = {"mymod:one"};
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html("<video id=v src='a.mp4' style='display:block'></video>").size(400, 300).videos(true).workerThread().mediaNames(src -> {
                 asked.add(src);
                 threads.add(Thread.currentThread());
                 return dir[0] + "/" + src;
             }).build()) {
            until(v, t, () -> dec.opened.size() == 1, "最初の動画");
            for (int i = 0; i < 5; i++) {
                int width = 100 + i;
                v.post(w -> {
                    var el = w.getDocument().getElementById("v");
                    el.setAttribute("style", "display:block;width:" + width + "px");
                    el.setAttribute("title", "t" + width);
                }).join();
                v.frame(t[0] += 16, true);
            }
            assertEquals(List.of("a.mp4"), asked, "描き直しでは聞かない");
            v.post(w -> w.getDocument().getElementById("v").setAttribute("src", "missing.mp4")).join();
            until(v, t, () -> read(v, w -> failed(w.getDocument().getElementById("v"))), "開けない動画");
            v.post(w -> w.getDocument().getElementById("v").setAttribute("src", "missing.mp4")).join();
            until(v, t, () -> dec.opened.size() == 3, "開き直し");
            dir[0] = "mymod:two";
            v.load("<video src='a.mp4'></video>");
            until(v, t, () -> dec.opened.size() == 4, "次の頁の動画");
            assertEquals(List.of("a.mp4", "missing.mp4", "missing.mp4", "a.mp4"), asked);
            assertEquals(List.of("mymod:one/a.mp4", "mymod:one/missing.mp4", "mymod:one/missing.mp4", "mymod:two/a.mp4"), dec.opened);
            Thread logic = read(v, w -> Thread.currentThread());
            assertEquals(Set.of(logic), threads, "論理の側で聞く");
        }
    }

    /** 口が投げても頁は壊れない: 1 度報告し、その名前は書いたまま開く。 */
    @Test
    void aFailingHookIsReportedAndTheNameStaysAsWritten() {
        Decoder dec = new Decoder();
        List<ErrorReport> reports = new CopyOnWriteArrayList<>();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html("<video src='mymod:a.mp4'></video><video src='b.mp4'></video>").size(700, 200).videos(true).onError(reports::add)
                     .mediaNames(src -> {
                         if (src.startsWith("mymod:")) throw new IllegalStateException("読めない");
                         return "ok:" + src;
                     }).build()) {
            until(v, t, () -> dec.opened.size() == 2, "2 つの動画");
            assertEquals(Set.of("mymod:a.mp4", "ok:b.mp4"), new TreeSet<>(dec.opened));
            assertEquals(1, reports.size());
            assertEquals("mymod:a.mp4", reports.get(0).detail());
        }
    }

    /** 返した名前も、書いた名前と同じ線引き: ローカルのファイルは許したディレクトリの下だけ。 */
    @Test
    void theReturnedNameGetsNoExtraPermission(@TempDir Path dir) throws IOException {
        Path in = Files.createDirectories(dir.resolve("in"));
        Files.write(in.resolve("a.mp4"), new byte[8]);
        Path secret = Files.write(dir.resolve("secret.mp4"), new byte[8]);
        for (boolean local : new boolean[] {false, true}) {
            Decoder dec = new Decoder();
            long[] t = {0};
            List<String> back = new ArrayList<>(List.of(secret.toUri().toString(), "../secret.mp4", "javascript:x.mp4"));
            if (local) back.add(in.resolve("a.mp4").toUri().toString());
            try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build()) {
                StringBuilder html = new StringBuilder();
                for (int i = 0; i < back.size(); i++) html.append("<video src='").append(i).append("' style='width:20px;height:20px'></video>");
                View.Builder b = engine.createView().html(html.toString()).size(400, 100).videos(true).mediaNames(src -> back.get(Integer.parseInt(src)));
                if (local) b.localImages(in);
                try (View v = b.build()) {
                    until(v, t, () -> read(v, w -> {
                        var all = w.getDocument().querySelectorAll("video");
                        return failed(all.item(0)) && failed(all.item(1)) && failed(all.item(2));
                    }), "許していない名前の失敗");
                    if (local) until(v, t, () -> !dec.opened.isEmpty(), "許したディレクトリの動画");
                    assertEquals(local ? 1 : 0, dec.opened.size(), dec.opened.toString());
                    if (local) assertTrue(dec.opened.get(0).startsWith("file:") && dec.opened.get(0).endsWith("/in/a.mp4"), dec.opened.toString());
                }
            }
        }
    }

    /** 読み替えた先がエンジンの読める GIF なら、{@code <video>} でもエンジンが動かす（要素ごとに自分の位置を持つ）。 */
    @Test
    void aGifUnderTheLocalDirectoryPlaysByTheReturnedName(@TempDir Path dir) throws Exception {
        Files.write(Files.createDirectories(dir.resolve("pages")).resolve("a.gif"), GifAnimationTest.gif(4, 4, 10)); // 赤→緑→青、各 100 ms
        Decoder dec = new Decoder();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html("<body style='margin:0'><video loop src='a.gif' style='display:block;width:20px;height:20px'></video>").size(40, 40)
                     .videos(true).localImages(dir).mediaNames(src -> "pages/" + src).build()) {
            assertNotNull(v);
            Set<Integer> seen = new TreeSet<>();
            until(v, t, () -> {
                seen.add(v.pixels()[10 * v.pixelWidth() + 10]);
                return seen.containsAll(List.of(0xFFFF0000, 0xFF00FF00, 0xFF0000FF));
            }, "3 色のフレーム");
            assertEquals(List.of(), dec.opened, "復号の口は使わない");
        }
    }

    /** GIF の位置は要素のもの: 頁のほかの所が変わり続けても、最初のフレームへ戻らない。 */
    @Test
    void aGifInAVideoKeepsItsPlaceWhileThePageChanges(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("a.gif"), GifAnimationTest.gif(4, 4, 10));
        long[] t = {0};
        try (View v = BulixEngine.html("<body style='margin:0'><video loop src='a.gif' style='display:block;width:20px;height:20px'></video><p id=p>0</p>").size(40, 40)
                .videos(true).localImages(dir).build()) {
            Set<Integer> seen = new TreeSet<>();
            until(v, t, () -> {
                v.post(w -> w.getDocument().getElementById("p").setTextContent("" + t[0]));
                seen.add(v.pixels()[10 * v.pixelWidth() + 10]);
                return seen.containsAll(List.of(0xFFFF0000, 0xFF00FF00, 0xFF0000FF));
            }, "3 色のフレーム");
        }
    }
}
