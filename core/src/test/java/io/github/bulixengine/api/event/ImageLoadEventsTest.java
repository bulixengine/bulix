package io.github.bulixengine.api.event;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.html.HTMLImageElement;
import io.github.bulixengine.api.html.HTMLMediaElement;
import io.github.bulixengine.api.html.MediaError;
import io.github.bulixengine.core.l1_base.raster.image_decoding.PngEncoder;
import io.github.bulixengine.spi.image.EncodedImage;
import io.github.bulixengine.spi.image.HostImage;
import io.github.bulixengine.spi.image.ImageSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code <img>} の {@code load}・{@code error} の、ホストとの間の約束（BX-397。届き方は {@code MediaLoadsChromeParityTest}）: 取り寄せている途中の画像・後から届いた
 * 画像・画面の細かさで選び直す画像・見えないビュー・作業スレッドの論理・静止した頁。
 */
class ImageLoadEventsTest {

    /** 中身を後から渡せるホストの出所。{@code pending} に名前があれば取り寄せの途中。 */
    private static final class Shelf implements ImageSource {
        final Map<String, HostImage> images = new ConcurrentHashMap<>();
        final java.util.Set<String> pending = ConcurrentHashMap.newKeySet();

        @Override public HostImage load(String src) { return images.get(src); }

        @Override public boolean isPending(String src) { return pending.contains(src); }
    }

    private static HostImage image(int w, int h) {
        return new EncodedImage(png(w, h));
    }

    private static String data(int w, int h) {
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(png(w, h));
    }

    private static byte[] png(int w, int h) {
        try {
            return PngEncoder.encode(w, h, new int[w * h]);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static View.Builder page(String body, Shelf shelf) {
        return BulixEngine.html("<!DOCTYPE html><body style='margin:0'>" + body).size(200, 100).images(shelf).manualTime();
    }

    /** {@code id} の要素に届くイベントの種類と、そのときの箱の幅。 */
    private static List<String> hear(View v, String id) {
        List<String> log = new CopyOnWriteArrayList<>();
        Element e = v.window().getDocument().getElementById(id);
        for (String type : List.of("load", "error")) e.addEventListener(type, ev -> log.add(type + " " + Math.round(e.getBoundingClientRect().getWidth())));
        return log;
    }

    private static HTMLImageElement img(View v, String id) {
        return (HTMLImageElement) v.window().getDocument().getElementById(id);
    }

    @Test
    void anImageTheHostIsStillFetchingWaitsWithoutAnError() {
        Shelf shelf = new Shelf();
        shelf.pending.add("a");
        shelf.pending.add("b");
        try (View v = page("<img id=a src=a><br><img id=b src=b>", shelf).build()) {
            List<String> a = hear(v, "a"), b = hear(v, "b");
            for (int t = 0; t < 5; t++) v.frame(t * 16, true);
            assertEquals(List.of(), a, "取り寄せの途中は、どちらも届かない");
            assertFalse(img(v, "a").isComplete());

            shelf.images.put("a", image(30, 20));
            shelf.pending.remove("a");
            v.invalidate().images();
            v.frame(100, true);
            assertEquals(List.of("load 30"), a, "受け手は、読んだ画像の大きさの箱を見る");
            assertEquals(30, img(v, "a").getNaturalWidth());
            assertEquals(List.of(), b, "もう 1 つは、まだ途中");

            shelf.pending.remove("b"); // 取り寄せに失敗した
            v.invalidate().images();
            v.frame(116, true);
            v.frame(132, true);
            assertEquals(List.of("load 30"), a, "もう読めた画像は、知らせ直さない");
            assertEquals(1, b.size());
            assertTrue(b.getFirst().startsWith("error"));
            assertTrue(img(v, "b").isComplete());
        }
    }

    /** {@link ImageSource#isPending} を実装しない出所: すぐに失敗し、届けば {@code load} も送る。変わらない知らせでは、二度目の {@code error} を送らない。 */
    @Test
    void anAnswerAfterAnErrorIsALoad() {
        Shelf shelf = new Shelf();
        try (View v = page("<img id=a src=a>", shelf).build()) {
            List<String> a = hear(v, "a");
            v.frame(0, true);
            v.invalidate().images();
            v.frame(16, true);
            assertEquals(1, a.size(), a.toString());
            assertTrue(a.getFirst().startsWith("error"));
        }
        shelf.images.put("late", image(8, 8));
        shelf.images.remove("late");
        try (View v = page("<img id=a src=late>", shelf).build()) {
            List<String> a = hear(v, "a");
            shelf.pending.add("late");
            v.frame(0, true);
            shelf.images.put("late", image(8, 8));
            shelf.pending.clear();
            v.invalidate().images();
            v.frame(16, true);
            assertEquals("load 8", a.getLast());
        }
    }

    /** 木の外の {@code <img>}（先読み）も、後から届いた画像の {@code load} を受ける。 */
    @Test
    void aPreloaderOutsideTheTreeHearsALateAnswer() {
        Shelf shelf = new Shelf();
        shelf.pending.add("a");
        try (View v = page("", shelf).build()) {
            HTMLImageElement pre = (HTMLImageElement) v.window().getDocument().createElement("img");
            List<String> log = new ArrayList<>();
            pre.addEventListener("load", e -> log.add("load " + pre.getNaturalWidth()));
            pre.setSrc("a");
            v.frame(0, true);
            assertEquals(List.of(), log);
            shelf.images.put("a", image(12, 5));
            shelf.pending.clear();
            v.invalidate().images();
            v.frame(16, true);
            assertEquals(List.of("load 12"), log);
        }
    }

    @Test
    void changingTheScreenDensityLoadsTheOtherCandidateOnce() {
        Shelf shelf = new Shelf();
        shelf.images.put("one", image(10, 10));
        shelf.images.put("two", image(20, 20));
        try (View v = page("<img id=a srcset='one 1x, two 2x'><img id=b src=one>", shelf).build()) {
            List<String> a = hear(v, "a"), b = hear(v, "b");
            v.frame(0, true);
            assertEquals("one", img(v, "a").getCurrentSrc());
            v.resize(200, 100, 2f);
            v.frame(16, true);
            v.frame(32, true);
            assertEquals("two", img(v, "a").getCurrentSrc());
            assertEquals(List.of("load 10", "load 10"), a);
            assertEquals(1, b.size(), "候補の変わらない画像は読み直さない");
            v.resize(150, 100, 2f);
            v.frame(400, true);
            v.frame(800, true);
            assertEquals(2, a.size(), "同じ候補のままなら、知らせない");
        }
    }

    @Test
    void aHiddenViewStillHearsTheResult() {
        try (View v = page("<img id=a src='" + data(9, 9) + "'>", new Shelf()).build()) {
            List<String> log = new ArrayList<>();
            img(v, "a").addEventListener("load", e -> log.add("load"));
            v.setVisible(false);
            for (int t = 0; t < 200 && log.isEmpty(); t++) {
                v.frame(t * 16, false);
                Thread.onSpinWait();
            }
            long until = System.nanoTime() + 5_000_000_000L; // 頭は別のスレッドで読む
            for (int t = 200; log.isEmpty() && System.nanoTime() < until; t++) v.frame(t * 16, false);
            assertEquals(List.of("load"), log);
        }
    }

    /** 作業スレッドの論理: 呼び手がフレームを進めなくても届き、受け手はその論理のスレッドで動く。 */
    @Test
    @Timeout(30)
    void aWorkerViewHearsTheResultOnItsOwnThread() throws InterruptedException {
        AtomicReference<Thread> logic = new AtomicReference<>(), heard = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        try (View v = BulixEngine.html("<p>x").size(100, 100).workerThread().build()) {
            v.post(w -> {
                logic.set(Thread.currentThread());
                HTMLImageElement pre = (HTMLImageElement) w.getDocument().createElement("img");
                pre.addEventListener("load", e -> {
                    heard.set(Thread.currentThread());
                    done.countDown();
                });
                pre.setSrc(data(7, 7));
            }).join();
            assertTrue(done.await(20, TimeUnit.SECONDS), "届かない");
            assertEquals(logic.get(), heard.get());
        }
    }

    /** 頼んだ時にはもう分かっている結果も、作業スレッドの論理では、フレームを進めずに届く（不具合 56。背景の読み手が、要素が待ち始める前に読み終えた形）。 */
    @Test
    @Timeout(30)
    void aWorkerViewHearsAResultKnownBeforeItWaits() throws InterruptedException {
        CountDownLatch first = new CountDownLatch(1), second = new CountDownLatch(1);
        try (View v = BulixEngine.html("<p>x").size(100, 100).workerThread().build()) {
            for (CountDownLatch done : List.of(first, second)) {
                v.post(w -> {
                    HTMLImageElement pre = (HTMLImageElement) w.getDocument().createElement("img");
                    pre.addEventListener("load", e -> done.countDown());
                    pre.setSrc(data(7, 7));
                }).join();
                assertTrue(done.await(5, TimeUnit.SECONDS), done == first ? "1 枚目が届かない" : "寸法の分かっている 2 枚目が届かない");
            }
        }
    }

    /** 読み終えた頁は止まる（画像の知らせが、次のフレームを求め続けない）。 */
    @Test
    void aPageWhoseImagesAreLoadedIsStill() {
        try (View v = page("<img id=a src='" + data(9, 9) + "'><img src=none>", new Shelf()).build()) {
            List<String> a = hear(v, "a");
            for (int t = 0; t < 4; t++) v.frame(t * 16, false);
            assertEquals(1, a.size());
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());
            assertFalse(v.frame(100, false));
        }
    }

    @Test
    void theAttributesAreReflected() {
        try (View v = page("<img id=a src=a.png srcset='b.png 2x' sizes=10px alt=x>", new Shelf()).build()) {
            HTMLImageElement a = img(v, "a");
            assertEquals("a.png|b.png 2x|10px|x", a.getSrc() + "|" + a.getSrcset() + "|" + a.getSizes() + "|" + a.getAlt());
            a.setSrc("c.png");
            a.setSrcset("d.png 1x");
            a.setSizes("20px");
            a.setAlt("y");
            assertEquals("c.png|d.png 1x|20px|y", a.getAttribute("src") + "|" + a.getAttribute("srcset") + "|" + a.getAttribute("sizes") + "|" + a.getAttribute("alt"));
            HTMLImageElement none = (HTMLImageElement) v.window().getDocument().createElement("img");
            assertEquals("||||", none.getSrc() + "|" + none.getSrcset() + "|" + none.getSizes() + "|" + none.getAlt() + "|" + none.getCurrentSrc());
        }
    }

    /** 動画を再生しないビュー（{@code View.Builder#videos} の既定）では、描いた動画に {@code error} が届き、理由を読める。 */
    @Test
    void aViewThatPlaysNoVideoSaysSo() {
        try (View v = page("<video id=a src='https://media.test/a.mp4' style='width:20px;height:20px'></video>", new Shelf()).build()) {
            List<String> a = hear(v, "a");
            for (int t = 0; t < 4; t++) v.frame(t * 16, true);
            assertEquals(List.of("error 20"), a);
            MediaError why = ((HTMLMediaElement) v.window().getDocument().getElementById("a")).getError();
            assertEquals(MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED, why.getCode());
            assertTrue(why.getMessage().contains("videos"), why.getMessage());
        }
    }

    /** 閉じたビュー・替えた文書へは、遅れて届いた画像が何も送らない。 */
    @Test
    void nothingReachesADocumentThatEnded() {
        Shelf shelf = new Shelf();
        shelf.pending.add("a");
        List<String> old;
        View v = page("<img id=a src=a>", shelf).build();
        try {
            old = hear(v, "a");
            v.frame(0, true);
            v.load("<p>next");
            shelf.images.put("a", image(5, 5));
            shelf.pending.clear();
            v.invalidate().images();
            v.frame(16, true);
            assertEquals(List.of(), old);
        } finally {
            v.close();
        }
        v.invalidate().images();
        assertEquals(List.of(), old);
    }
}
