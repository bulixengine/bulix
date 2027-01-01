package io.github.bulixengine.demo.showcase;

import io.github.bulixengine.api.event.KeyboardEvent;
import io.github.bulixengine.api.event.MouseEvent;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.observer.IntersectionObserver;
import io.github.bulixengine.api.observer.IntersectionObserverInit;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.UiTimers;
import io.github.bulixengine.demo.DemoLaunch;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import static io.github.bulixengine.demo.Dom.all;

/**
 * VOIDWAVE 調のギミックサイト（MOD の {@code voidwave.html} と同じ色と部品）。見た目は Web の標準の HTML と CSS だけで、仕掛けは全部 Java が
 * DOM の API で付ける: ポインタを追う光・hero の視差・吸い付くボタン・打ち込まれる見出し・スクロールの進み具合と今の節・色のテーマの切り替え・
 * 画面に入ると現れる要素と数え上げ・FPS・キーキャップと隠しコマンド（ここ）、傾くカードと CSS Lab（{@link ShowcaseLab}）、
 * 1 000 個の升のなぞり・波紋・ライフゲーム（{@link ShowcasePixels}）、神経衰弱と紙吹雪（{@link ShowcaseMemory}）。
 *
 * <pre>
 * ./gradlew :core-desktop:runShowcase                                                 窓で表示
 * ./gradlew :core-desktop:runShowcase --args="1280 6400 --png out.png --after 3000"   窓なしで縦長の PNG
 * ./gradlew :core-desktop:runShowcase --args="--bench"                                計測（ほかのモードは ShowcaseBench）
 * </pre>
 */
public final class ShowcaseApp {
    static final String PAGE = "core-demo/src/main/resources/showcase/showcase.html";

    private static final String[] WORDS = {"move", "react", "glow", "flip", "breathe"};
    /** 色のテーマ: --a・--b・--c・--a-soft・--b-soft の値。 */
    private static final String[] THEME_PROPS = {"--a", "--b", "--c", "--a-soft", "--b-soft"};
    private static final Map<String, String[]> THEMES = Map.of(
            "violet", new String[] {"#8b5cf6", "#22d3ee", "#f472b6", "rgba(139, 92, 246, 0.35)", "rgba(34, 211, 238, 0.30)"},
            "cyan", new String[] {"#22d3ee", "#34d399", "#8b5cf6", "rgba(34, 211, 238, 0.32)", "rgba(52, 211, 153, 0.30)"},
            "pink", new String[] {"#f472b6", "#fbbf24", "#8b5cf6", "rgba(244, 114, 182, 0.35)", "rgba(251, 191, 36, 0.30)"},
            "amber", new String[] {"#fbbf24", "#fb7185", "#22d3ee", "rgba(251, 191, 36, 0.32)", "rgba(251, 113, 133, 0.30)"});
    /** ナビが今の節を示す順。 */
    private static final String[] SECTIONS = {"features", "lab", "pixels", "play", "console"};
    private static final int KEY_CAPS = 10;

    private final Document doc;
    private final UiTimers timers;
    private final ShowcaseLog log;
    private final Element scroller;
    private final Element glow;
    private final Element hero;
    private final List<Element> parallax;
    // フレームごとの処理（requestAnimationFrame）が読む状態。イベントは値を置くだけで、DOM へ書くのは 1 フレームに 1 回
    private double px, py;
    private boolean pointerMoved;
    private float lastScroll = -1;
    private String activeSection = "";
    private double fpsStart = -1;
    private int fpsFrames;
    private final StringBuilder typed = new StringBuilder();

    private ShowcaseApp(Document doc, UiTimers timers) {
        this.doc = doc;
        this.timers = timers;
        this.log = new ShowcaseLog(doc);
        this.scroller = doc.getElementById("scroller");
        this.glow = doc.getElementById("cursorGlow");
        this.hero = doc.getElementById("top");
        this.parallax = all(doc, ".par");
    }

    public static void main(String[] args) throws Exception {
        if (ShowcaseBench.run(PAGE, args)) return;
        DemoLaunch.open(PAGE, 1280, 800, args, ShowcaseApp::wire);
    }

    /** 文書を読み込んだ直後に呼ばれる（窓でも {@code --png} でも）。{@code -Dshowcase.notimers=true} でタイマーを止める（計測用）。 */
    static void wire(StandaloneHost view) {
        UiTimers timers = Boolean.getBoolean("showcase.notimers") ? new UiTimers("x", new java.util.concurrent.atomic.AtomicInteger(1), () -> 0L, () -> io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG) : view.timers();
        ShowcaseApp app = new ShowcaseApp(view.document(), timers);
        Random rnd = new Random(42);
        app.wirePage();
        ShowcaseLab.wire(app.doc, app.log, rnd);
        ShowcasePixels.wire(app.doc, timers, app.log, rnd);
        ShowcaseMemory.wire(app.doc, timers, app.log, rnd);
        timers.requestAnimationFrame(app::frame);
    }

    private void wirePage() {
        // 文書に届いたイベント: ポインタは値を置くだけ（光と視差はフレームごとに書く）、クリックとキーは記録する
        doc.addEventListener("mousemove", e -> {
            if (!(e instanceof MouseEvent m)) return;
            px = m.getClientX();
            py = m.getClientY();
            pointerMoved = true;
            log.count();
        });
        doc.addEventListener("click", e -> {
            if (e.getTarget() instanceof Element t) log.add("click", describe(t));
        });
        doc.addEventListener("keydown", e -> {
            if (e instanceof KeyboardEvent k) key(k.getKey());
        });

        // data-go を持つリンクとボタンはその節へスクロールする（.scroller の scroll-behavior: smooth）
        for (Element el : all(doc, "[data-go]")) {
            el.addEventListener("click", e -> {
                Element target = doc.getElementById(el.getDataset().get("go"));
                if (target != null) target.scrollIntoView();
            });
        }
        for (Element b : all(doc, ".magnetic")) magnetic(b);
        for (Element sw : all(doc, ".sw")) sw.addEventListener("click", e -> theme(sw));

        // 時計と、打ち込まれる見出し
        var fmt = DateTimeFormatter.ofPattern("HH:mm:ss");
        Element clock = doc.getElementById("clock");
        clock.setTextContent(LocalTime.now().format(fmt));
        timers.setInterval(() -> clock.setTextContent(LocalTime.now().format(fmt)), 1000);
        typewriter(doc.getElementById("typed"), 0, WORDS[0].length(), false);

        // 画面に入った要素を現し（.reveal に .in）、数字の欄が半分入ったら一度だけ数え上げる。最初のレイアウトで見えている要素は
        // 動かさずに出す（.now。--png は最初と --after の 2 フレームだけ描くので、そこで補間を始めると透明のまま写る）
        boolean[] first = {true, true};
        IntersectionObserver reveal = doc.getDefaultView().newIntersectionObserver((entries, observer) -> {
            for (var en : entries) {
                if (!en.isIntersecting()) continue;
                en.getTarget().getClassList().add("in");
                if (first[0]) en.getTarget().getClassList().add("now");
            }
            first[0] = false;
        });
        for (Element el : all(doc, ".reveal")) reveal.observe(el);
        boolean[] counted = {false};
        IntersectionObserver stats = doc.getDefaultView().newIntersectionObserver((entries, observer) -> {
            for (var en : entries) {
                if (en.getIntersectionRatio() < 0.5 || counted[0]) continue;
                counted[0] = true;
                countUp(first[1]);
            }
            first[1] = false;
        }, new IntersectionObserverInit().setThreshold(0.5));
        stats.observe(doc.getElementById("stats"));
    }

    // ---- フレームごと（requestAnimationFrame） ----

    private void frame(double now) {
        timers.requestAnimationFrame(this::frame);
        fps(now);
        if (pointerMoved) {
            pointerMoved = false;
            glow.getStyle().setProperty("transform", "translate(" + px(px) + ", " + px(py) + ")");
            glow.getClassList().add("on");
            doc.getElementById("pointer").setTextContent("x " + Math.round(px) + " · y " + Math.round(py));
            parallax();
        }
        float top = (float) scroller.getScrollTop();
        if (top != lastScroll) {
            lastScroll = top;
            scrolled(top);
        }
        log.flushCount();
    }

    /** 1 秒ごとに、その間のフレーム数をナビと数字の欄へ出す。 */
    private void fps(double now) {
        if (fpsStart < 0) fpsStart = now;
        fpsFrames++;
        if (now - fpsStart < 1000 || fpsFrames < 5) return;
        int fps = (int) Math.round(fpsFrames * 1000 / (now - fpsStart));
        fpsStart = now;
        fpsFrames = 0;
        doc.getElementById("fps").setTextContent(fps + " FPS");
        doc.getElementById("fpsBig").setTextContent(String.valueOf(fps));
        doc.getElementById("fpsFill").getStyle().setProperty("transform", "scaleX(" + fmt(Math.min(1, fps / 60.0)) + ")");
    }

    /** 進み具合の帯と、ナビの今の節。 */
    private void scrolled(float top) {
        float range = Math.max(1, scroller.getScrollHeight() - scroller.getClientHeight());
        doc.getElementById("progress").getStyle().setProperty("transform", "scaleX(" + fmt(Math.min(1, top / range)) + ")");
        String current = "";
        for (String id : SECTIONS) {
            if (doc.getElementById(id).getBoundingClientRect().getY() <= 160) current = id;
        }
        if (current.equals(activeSection)) return;
        activeSection = current;
        for (Element link : all(doc, ".link")) link.getClassList().toggle("active", current.equals(link.getDataset().get("go")));
    }

    /** hero の図の層を、ポインタと反対へ層ごとの深さだけずらす（ポインタが hero の上にいる間。外れると戻る）。 */
    private void parallax() {
        DOMRect h = hero.getBoundingClientRect();
        boolean over = py >= h.getTop() && py <= h.getBottom();
        double nx = over ? (px - (h.getLeft() + h.getWidth() * 0.5)) / Math.max(1, h.getWidth() * 0.5) : 0;
        double ny = over ? (py - (h.getTop() + h.getHeight() * 0.5)) / Math.max(1, h.getHeight() * 0.5) : 0;
        for (Element layer : parallax) {
            double depth = Double.parseDouble(layer.getDataset().get("depth")) * 0.45;
            layer.getStyle().setProperty("transform", "translate(" + px(-nx * depth) + ", " + px(-ny * depth) + ")");
        }
    }

    // ---- 仕掛け ----

    /** ボタンがポインタへ吸い付き、離れると戻る（戻りは CSS の transition）。 */
    private static void magnetic(Element b) {
        b.addEventListener("mousemove", e -> {
            if (!(e instanceof MouseEvent m)) return;
            DOMRect r = b.getBoundingClientRect();
            double dx = (m.getClientX() - (r.getLeft() + r.getWidth() / 2)) * 0.3;
            double dy = (m.getClientY() - (r.getTop() + r.getHeight() / 2)) * 0.45;
            b.getStyle().setProperty("transform", "translate(" + px(dx) + ", " + px(dy) + ")");
        });
        b.addEventListener("mouseleave", e -> b.getStyle().removeProperty("transform"));
    }

    /** 色のテーマを文書の根のカスタムプロパティで差し替える（頁の全体が var() で追う）。 */
    private void theme(Element sw) {
        String name = sw.getDataset().get("accent");
        String[] values = THEMES.get(name);
        var root = doc.getDocumentElement().getStyle();
        for (int i = 0; i < THEME_PROPS.length; i++) root.setProperty(THEME_PROPS[i], values[i]);
        for (Element other : all(doc, ".sw")) other.getClassList().toggle("on", other == sw);
        log.add("theme", name);
    }

    /** 見出しの語を 1 字ずつ打ち、少し置いて消し、次の語へ。 */
    private void typewriter(Element el, int word, int len, boolean deleting) {
        String w = WORDS[word];
        el.setTextContent(w.substring(0, len));
        if (!deleting && len == w.length()) timers.setTimeout(() -> typewriter(el, word, len, true), 1700);
        else if (deleting && len == 0) timers.setTimeout(() -> typewriter(el, (word + 1) % WORDS.length, 0, false), 250);
        else timers.setTimeout(() -> typewriter(el, word, len + (deleting ? -1 : 1), deleting), deleting ? 45 : 90);
    }

    /** 数字の欄を 0 から目標まで数え上げ（ease-out）、帯を伸ばす（{@code instant} なら一度に目標へ）。 */
    private void countUp(boolean instant) {
        List<Element> counts = all(doc, ".count");
        int[] to = counts.stream().mapToInt(c -> Integer.parseInt(c.getDataset().get("to"))).toArray();
        int steps = instant ? 1 : 40;
        int[] step = {0}, id = {0};
        id[0] = timers.setInterval(() -> {
            step[0]++;
            double t = 1 - Math.pow(1 - step[0] / (double) steps, 3);
            for (int i = 0; i < counts.size(); i++) {
                counts.get(i).setTextContent(String.format(Locale.ROOT, "%,d", Math.round(to[i] * t)).replace(',', ' '));
            }
            if (step[0] >= steps) timers.clearInterval(id[0]);
        }, 35);
        for (Element f : all(doc, ".stat-fill[data-fill]")) f.getStyle().setProperty("transform", "scaleX(" + f.getDataset().get("fill") + ")");
        log.add("observe", "#stats entered the viewport");
    }

    /** キーキャップを足して記録し、「ender」と打たれたら渦を出す。 */
    private void key(String key) {
        String label = switch (key) {
            case " " -> "Space";
            case "ArrowUp" -> "↑";
            case "ArrowDown" -> "↓";
            case "ArrowLeft" -> "←";
            case "ArrowRight" -> "→";
            case "Escape" -> "Esc";
            default -> key.length() == 1 ? key.toUpperCase(Locale.ROOT) : key;
        };
        Element keys = doc.getElementById("keys");
        keys.appendChild(io.github.bulixengine.demo.Dom.element(doc, "div", "cap", label));
        while (keys.getChildElementCount() > KEY_CAPS) keys.removeChild(keys.getFirstElementChild());
        log.add("keydown", "'" + key + "'");
        if (key.length() != 1) return;
        typed.append(Character.toLowerCase(key.charAt(0)));
        if (typed.length() > 5) typed.delete(0, typed.length() - 5);
        if (typed.toString().equals("ender")) {
            Element vortex = doc.getElementById("vortex");
            vortex.getClassList().add("on");
            timers.setTimeout(() -> vortex.getClassList().remove("on"), 3500);
            log.add("secret", "the void opens", true);
        }
    }

    /** 記録に出す要素の名前（tag#id.class）。 */
    static String describe(Element t) {
        StringBuilder sb = new StringBuilder(t.getTagName().toLowerCase(Locale.ROOT));
        String id = t.getId();
        if (id != null && !id.isEmpty()) sb.append('#').append(id);
        String cls = t.getClassName();
        if (cls != null && !cls.isBlank()) sb.append('.').append(cls.trim().split("\\s+")[0]);
        return sb.toString();
    }

    static String px(double v) {
        return fmt(v) + "px";
    }

    static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
