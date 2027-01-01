package io.github.bulixengine.demo.showcase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.demo.Dom;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * デモ {@link ShowcaseApp} の仕掛けを窓なしで、ビューの時計を 16 ms ずつ進めて動かす（ポインタ・クリック・キーは窓と同じ入力の口から）:
 * ポインタを追う光と視差、色のテーマ、キーキャップと隠しコマンド、ナビのスクロールと今の節、ライフゲームと波紋、神経衰弱、CSS Lab、傾くカード。
 */
class ShowcaseAppTest {
    private static final int W = 1280, H = 800;
    private StandaloneHost view;
    private SoftwareRenderBackend cpu;
    private Clock.Manual clock;
    private Document doc;

    @BeforeEach
    void open() throws Exception {
        view = new StandaloneHost(Files.readString(Path.of(ShowcaseApp.PAGE)), W, H);
        cpu = new SoftwareRenderBackend(W, H, 1f);
        clock = new Clock.Manual(1_000_000_000L);
        view.clock(clock);
        view.device().keyNames(code -> code >= 65 && code <= 90 ? String.valueOf((char) (code + 32)) : null); // 窓の系が渡す英字の名前
        ShowcaseApp.wire(view);
        doc = view.document();
        run(200);
    }

    @AfterEach
    void close() {
        cpu.close();
        view.close();
    }

    @Test
    void theJavaSideBuildsThePieces() {
        assertEquals(1000, Dom.all(doc.getElementById("grid"), ".px").size(), "升は 1 000 個");
        assertEquals(12, Dom.all(doc, ".mcard.down").size(), "神経衰弱の札は 12 枚、伏せてある");
        assertTrue(doc.getElementById("labCode").getTextContent().contains("border-radius: 24%"));
        assertNotEquals("--:--:--", doc.getElementById("clock").getTextContent());
        String word = doc.getElementById("typed").getTextContent();
        run(2500);
        assertNotEquals(word, doc.getElementById("typed").getTextContent(), "見出しの語が打ち直される");
    }

    @Test
    void thePointerMovesTheGlowAndTheHeroLayers() {
        view.mouseMove(300, 300);
        run(32);
        Element glow = doc.getElementById("cursorGlow");
        assertTrue(glow.getClassList().contains("on"));
        assertTrue(glow.getStyle().getPropertyValue("transform").startsWith("translate(300"), glow.getStyle().getPropertyValue("transform"));
        assertEquals("x 300 · y 300", doc.getElementById("pointer").getTextContent());
        for (Element layer : Dom.all(doc, ".par")) assertTrue(layer.getStyle().getPropertyValue("transform").startsWith("translate("), "視差の層が動く");
    }

    @Test
    void aSwatchSwapsTheThemeVariables() {
        click(doc.querySelector(".sw-pink"));
        assertEquals("#f472b6", doc.getDocumentElement().getStyle().getPropertyValue("--a"));
        assertTrue(doc.querySelector(".sw-pink").getClassList().contains("on"));
        assertTrue(!doc.querySelector(".sw-violet").getClassList().contains("on"));
    }

    @Test
    void typingEnderOpensTheVoid() {
        for (int key : new int[] {69, 78, 68, 69, 82}) { // e n d e r
            view.keyDown(key, 0);
            view.keyUp(key, 0);
            run(32);
        }
        assertEquals(5, doc.getElementById("keys").getChildElementCount(), "キーキャップが 5 つ");
        assertTrue(doc.getElementById("vortex").getClassList().contains("on"));
        assertTrue(doc.getElementById("log").getTextContent().contains("the void opens"));
        run(3600);
        assertTrue(!doc.getElementById("vortex").getClassList().contains("on"), "渦は 3.5 秒で閉じる");
    }

    @Test
    void theNavScrollsToASectionAndMarksIt() {
        Element link = doc.querySelector(".link[data-go=pixels]");
        click(link);
        run(1500);
        assertTrue(doc.getElementById("scroller").getScrollTop() > 1000, "Pixels の節へスクロールした: " + doc.getElementById("scroller").getScrollTop());
        assertTrue(link.getClassList().contains("active"), "ナビが今の節を示す");
        assertTrue(doc.getElementById("progress").getStyle().getPropertyValue("transform").startsWith("scaleX("));

        // 盤が見えるとライフゲームが進む。クリックした升から波紋が広がる
        int gen = Integer.parseInt(doc.getElementById("gen").getTextContent());
        run(600);
        assertTrue(Integer.parseInt(doc.getElementById("gen").getTextContent()) > gen, "世代が進む");
        click(doc.getElementById("lifeToggle"));
        assertEquals("▶ Life", doc.getElementById("lifeToggle").getTextContent(), "止められる");
        DOMRect g = doc.getElementById("grid").getBoundingClientRect();
        clickAt(g.getLeft() + 25 * 21 + 5, g.getTop() + 10 * 21 + 5);
        run(120);
        assertTrue(!Dom.all(doc, ".px.ring").isEmpty(), "波紋が広がっている");
        run(3000);
        assertTrue(Dom.all(doc, ".px.ring").isEmpty(), "波紋は消える");
    }

    @Test
    void solvingTheMemoryGameShowsTheBannerAndConfetti() {
        doc.getElementById("play").scrollIntoView();
        run(1500);
        Map<String, List<Element>> pairs = new HashMap<>();
        for (Element card : Dom.all(doc, ".mcard")) {
            pairs.computeIfAbsent(card.getFirstElementChild().getClassName(), k -> new ArrayList<>()).add(card);
        }
        assertEquals(6, pairs.size());
        List<Element> first = pairs.values().iterator().next();
        List<Element> other = pairs.values().stream().filter(p -> p != first).findFirst().orElseThrow();
        click(first.get(0)); // 外れ: 少し見せてから伏せ直す
        run(400);
        click(other.get(0));
        run(400);
        assertTrue(!first.get(0).getClassList().contains("down"), "めくった札は表");
        run(1200);
        assertTrue(first.get(0).getClassList().contains("down"), "外れは伏せ直す");
        for (List<Element> pair : pairs.values()) {
            click(pair.get(0));
            run(400);
            click(pair.get(1));
            run(500);
        }
        assertEquals(12, Dom.all(doc, ".mcard.matched").size());
        assertEquals("7", doc.getElementById("moves").getTextContent());
        assertTrue(doc.getElementById("mwin").getClassList().contains("on"));
        assertTrue(doc.getElementById("confetti").getChildElementCount() > 0, "紙吹雪");
        run(1600);
        assertEquals(0, doc.getElementById("confetti").getChildElementCount(), "紙吹雪は消える");
        assertEquals("7", doc.getElementById("mbest").getTextContent());
    }

    @Test
    void theLabRestylesThePreviewAndTheCardsTilt() {
        doc.getElementById("lab").scrollIntoView();
        run(1500);
        click(doc.querySelector("[data-anim=labSpin]"));
        assertTrue(doc.getElementById("labAnim").getStyle().getPropertyValue("animation").contains("labSpin"));
        String before = doc.getElementById("labObj").getStyle().getPropertyValue("transform");
        click(doc.getElementById("labRandom"));
        assertNotEquals(before, doc.getElementById("labObj").getStyle().getPropertyValue("transform"));
        assertTrue(doc.getElementById("labCode").getTextContent().contains("labSpin 3s linear infinite"));

        doc.getElementById("features").scrollIntoView();
        run(1500);
        Element card = doc.querySelector(".tilt");
        DOMRect r = card.getBoundingClientRect();
        view.mouseMove(r.getLeft() + 20, r.getTop() + 20);
        run(32);
        assertTrue(card.getStyle().getPropertyValue("transform").startsWith("perspective(900px) rotateX("), "カードが傾く");
    }

    // ---- 補助 ----

    private void run(long ms) {
        for (long t = 0; t < ms; t += 16) {
            clock.advanceMillis(16);
            view.frame(clock.millis(), cpu, false);
        }
    }

    private void click(Element el) {
        DOMRect r = el.getBoundingClientRect();
        clickAt(r.getLeft() + r.getWidth() / 2, r.getTop() + r.getHeight() / 2);
    }

    private void clickAt(double x, double y) {
        view.mouseMove(x, y);
        view.mouseButton(true, 0);
        view.mouseButton(false, 0);
        run(32);
    }
}
