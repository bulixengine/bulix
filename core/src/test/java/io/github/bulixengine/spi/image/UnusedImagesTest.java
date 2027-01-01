package io.github.bulixengine.spi.image;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.ErrorReport;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.html.HTMLDialogElement;
import io.github.bulixengine.api.html.HTMLImageElement;
import io.github.bulixengine.spi.Extension;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** 使い終えた画像の知らせ（公開の {@link ImageSource#unused}。BX-404）: ホストが数えた「使っている画像」は、いつも、頁が使っている画像と同じ。 */
class UnusedImagesTest {

    /** 聞かれた名前を持ち続け、使い終えたと知らされたら手放すホスト。{@code late:} の名前は、{@link #arrived} に入れるまで取り寄せている途中。 */
    private static class Host implements ImageSource {
        final Set<String> held = ConcurrentHashMap.newKeySet();
        final Set<String> arrived = ConcurrentHashMap.newKeySet();
        final List<String> told = new CopyOnWriteArrayList<>();
        final List<String> wrong = new CopyOnWriteArrayList<>();
        final Set<Thread> threads = ConcurrentHashMap.newKeySet();
        final Map<String, SurfaceImage> images = new ConcurrentHashMap<>();
        volatile int loads;

        @Override
        public HostImage load(String src) {
            loads++;
            held.add(src);
            return isPending(src) ? null : images.computeIfAbsent(src, s -> solid(4, 4, 0xFF000000 | s.hashCode()));
        }

        @Override
        public boolean isPending(String src) {
            return src.startsWith("late:") && !arrived.contains(src);
        }

        @Override
        public void unused(String src) {
            threads.add(Thread.currentThread());
            told.add(src);
            if (!held.remove(src)) wrong.add(src);
            images.remove(src);
        }
    }

    private static SurfaceImage solid(int w, int h, int argb) {
        int[] px = new int[w * h];
        Arrays.fill(px, argb);
        return SurfaceImage.of(w, h, px);
    }

    private static View.Builder view(BulixEngine engine, String body, Host host) {
        return engine.createView().html(page(body)).size(120, 90).images(host);
    }

    private static String page(String body) {
        return "<html><body style='margin:0'>" + body + "</body></html>";
    }

    private static void in(View v, Consumer<Document> work) {
        v.post(w -> work.accept(w.getDocument())).join();
    }

    /** 画像を使う書き方ごとの頁。どれも要素 {@code e} が {@code pic:x} を使う。 */
    private static Map<String, String> uses() {
        String box = "width:9px;height:9px;";
        Map<String, String> m = new LinkedHashMap<>();
        m.put("img", "<img id=e src='pic:x'>");
        m.put("srcset", "<img id=e srcset='pic:x 1x, pic:y 2x'>");
        m.put("表示していない img", "<img id=e src='pic:x' style='display:none'>");
        m.put("画面の外の img", "<div style='height:4000px'></div><img id=e src='pic:x'>");
        m.put("背景", "<div id=e style='" + box + "background:url(pic:x)'></div>");
        m.put("画面の外の背景", "<div style='height:4000px'></div><div id=e style='" + box + "background:url(pic:x)'></div>");
        m.put("見えない背景", "<div id=e style='" + box + "visibility:hidden;background:url(pic:x)'></div>");
        m.put("2 層目の背景", "<div id=e style='" + box + "background-image:linear-gradient(red,blue),url(pic:x)'></div>");
        m.put("image-set", "<div id=e style='" + box + "background-image:image-set(url(pic:x) 1x)'></div>");
        m.put("マスク", "<div id=e style='" + box + "background:red;mask-image:url(pic:x)'></div>");
        m.put("一覧の印", "<ul><li id=e style='list-style-image:url(pic:x)'>a</li></ul>");
        m.put("::before の content", "<style>#e::before{content:url(pic:x)}</style><p id=e>a</p>");
        m.put("::after の背景", "<style>#e::after{content:'b';background:url(pic:x)}</style><p id=e>a</p>");
        m.put("::marker の content", "<style>#e::marker{content:url(pic:x)}</style><ul><li id=e>a</li></ul>");
        m.put("::first-line", "<style>#e::first-line{background:url(pic:x)}</style><p id=e>a</p>");
        m.put("::first-letter", "<style>#e::first-letter{background:url(pic:x)}</style><p id=e>abc</p>");
        m.put("子の中の ::first-letter", "<style>#e::first-letter{background:url(pic:x)}</style><div id=e><p>a <b>b</b></p></div>");
        m.put("svg の image", "<svg id=e width=9 height=9><image href='pic:x' width=9 height=9 /></svg>");
        m.put("参照先の mask", "<svg style='display:none'><mask id=m><image href='pic:x' width=9 height=9 /></mask></svg>"
                + "<div id=e style='" + box + "background:red;mask-image:url(#m)'></div>");
        m.put("参照先の clipPath", "<svg style='display:none'><clipPath id=c><rect width=9 height=9 mask='url(pic:x)' /></clipPath></svg>"
                + "<div id=e style='" + box + "background:red;clip-path:url(#c)'></div>");
        m.put("ポスター", "<video id=e poster='pic:x' style='" + box + "'></video>");
        m.put("匿名の表の中", "<div><span id=e style='display:table-cell;" + box + "background:url(pic:x)'>a</span></div>");
        m.put("中の要素", "<section id=e><p>a</p><div><div style='" + box + "background:url(pic:x)'></div></div></section>");
        m.put("取り寄せている途中の content", "<style>#e::before{content:'a' url(late:x)}</style><p id=e>a</p>");
        m.put("取り寄せている途中の img", "<img id=e src='late:x'>");
        m.put("取り寄せている途中の背景", "<div id=e style='" + box + "background:url(late:x)'></div>");
        return m;
    }

    @Test
    void everyWayToUseAnImageCountsAsUseUntilItIsGone() {
        List<String> failed = new ArrayList<>();
        try (BulixEngine engine = BulixEngine.builder().build()) {
            uses().forEach((what, body) -> {
                Host host = new Host();
                String name = body.contains("late:x") ? "late:x" : "pic:x";
                try (View v = view(engine, body, host).build()) {
                    int t = 0;
                    for (int i = 0; i < 3; i++) v.frame(t += 16, true);
                    String title = "t";
                    in(v, d -> d.getElementById("e").setAttribute("title", title));
                    v.frame(t += 16, true);
                    v.invalidate().images();
                    for (int i = 0; i < 2; i++) v.frame(t += 16, true);
                    assertTrue(host.held.contains(name), "使っている間は持つ: " + host.held);
                    assertFalse(host.told.contains(name), "使っている間は知らせない: " + host.told);

                    AtomicReference<Element> e = new AtomicReference<>();
                    AtomicReference<io.github.bulixengine.api.dom.Node> parent = new AtomicReference<>();
                    in(v, d -> {
                        e.set(d.getElementById("e"));
                        parent.set(e.get().getParentNode());
                        e.get().remove();
                    });
                    for (int i = 0; i < 3; i++) v.frame(t += 16, true);
                    if (what.equals("取り寄せている途中の img")) { // 文書の外でも、結果を待つ間は使っている
                        assertEquals(List.of(), host.told);
                        host.arrived.add(name);
                        v.invalidate().images();
                        for (int i = 0; i < 3; i++) v.frame(t += 16, true);
                    }
                    assertEquals(1, Collections.frequency(host.told, name), "外したら 1 度だけ: " + host.told);
                    assertEquals(Set.of(), host.held);

                    // 結果のもう分かった img は、箱を持つまで聞き直さない。参照先の写しは、エンジンが持ち続けている
                    if (what.equals("表示していない img") || what.startsWith("参照先の ")) return;
                    in(v, d -> parent.get().appendChild(e.get()));
                    for (int i = 0; i < 2; i++) v.frame(t += 16, true);
                    assertTrue(host.held.contains(name), "戻したら、また load から");
                    assertEquals(1, Collections.frequency(host.told, name), "戻した後: " + host.told);
                } catch (AssertionError | RuntimeException x) {
                    failed.add(what + ": " + x);
                    return;
                }
                if (!host.held.isEmpty() || !host.wrong.isEmpty()) failed.add(what + ": 閉じた後 " + host.held + " " + host.wrong);
            });
        }
        assertEquals(List.of(), failed);
    }

    /** この口にまだ聞かない書き方（計画書 §1.2 の不具合 78 と、背景色だけを描く {@code ::backdrop}）。聞くようにしたら、数える側（{@code ImageNames}）と {@link #uses} にも足す。 */
    @Test
    void borderImagesAndBackdropImagesAreNotAskedYet() {
        Host host = new Host();
        try (BulixEngine engine = BulixEngine.builder().build();
             View v = view(engine, "<style>#e::backdrop{background:url(pic:back)}</style><dialog id=e>a</dialog>"
                     + "<div style='width:9px;height:9px;border:3px solid red;border-image:url(pic:border) 1'></div>", host).build()) {
            in(v, d -> ((HTMLDialogElement) d.getElementById("e")).showModal());
            for (int i = 1; i < 4; i++) v.frame(16 * i, true);
            assertEquals(Set.of(), host.held);
        }
    }

    /** 使っていない書き方: 表示していない要素の背景は、引かないか、引いてもすぐに知らせる。文書の外の {@code <img>} は、結果が届いたら。 */
    @Test
    void namesThatNoBoxUsesAreToldRightAway() {
        Host host = new Host();
        List<String> events = new CopyOnWriteArrayList<>();
        try (BulixEngine engine = BulixEngine.builder().build();
             View v = view(engine, "<div style='display:none;background:url(pic:none)'></div><p id=p>a</p>", host).build()) {
            v.frame(16, true);
            in(v, d -> {
                HTMLImageElement img = (HTMLImageElement) d.createElement("img");
                img.addEventListener("load", ev -> {
                    events.add("load");
                    d.getElementById("p").setAttribute("style", "background:url(pic:pre)"); // 先に読んでおき、読めたら使う
                });
                img.setSrc("pic:pre");
                HTMLImageElement other = (HTMLImageElement) d.createElement("img");
                other.setSrc("pic:other");
            });
            for (int i = 2; i < 6; i++) v.frame(16 * i, true);
            assertEquals(List.of("load"), events);
            assertEquals(List.of("pic:other"), host.told, "読めたときに使い始めた画像は、途切れずに使っている");
            assertEquals(Set.of("pic:pre"), host.held);
        }
        assertEquals(List.of("pic:other", "pic:pre"), host.told);
    }

    /** 箱の無い {@code <img>} も、候補を替えた・属性を消した・別のビューの文書へ移したら、前の画像を使い終える。 */
    @Test
    void anImageElementWithoutABoxStopsUsingItsImageWhenItChanges() {
        Host one = new Host(), two = new Host();
        String none = "<img id=%s src='pic:%s' style='display:none'>";
        try (BulixEngine engine = BulixEngine.builder().build();
             View v = view(engine, none.formatted("a", "a") + none.formatted("b", "b") + none.formatted("c", "c"), one).build();
             View w = view(engine, "<p>b</p>", two).build()) {
            v.frame(16, true);
            assertEquals(Set.of("pic:a", "pic:b", "pic:c"), one.held);
            AtomicReference<Element> moved = new AtomicReference<>();
            in(v, d -> {
                d.getElementById("a").setAttribute("src", "pic:a2");
                d.getElementById("b").removeAttribute("src");
                moved.set(d.getElementById("c"));
            });
            in(w, d -> d.getBody().appendChild(moved.get()));
            for (int i = 2; i < 5; i++) {
                v.frame(16 * i, true);
                w.frame(16 * i, true);
            }
            assertEquals(Set.of("pic:a2"), one.held);
            assertEquals(3, one.told.size(), "1 度ずつ: " + one.told);
            assertEquals(Set.of("pic:c"), two.held, "移した先の画像になる");
            assertEquals(List.of(), two.told);
        }
    }

    /** 文書を替えると、新しい文書も使う画像は知らせず、使わないものだけを知らせる。閉じると、文書を外した知らせの後に残りの全て。 */
    @Test
    void replacingTheDocumentKeepsWhatTheNextOneUsesAndClosingReleasesTheRest() {
        List<String> order = new CopyOnWriteArrayList<>();
        Host host = new Host() {
            @Override
            public void unused(String src) {
                order.add(src);
                super.unused(src);
            }
        };
        ViewLifecycleListener log = new ViewLifecycleListener() {
            @Override public void onDocumentAttached(Document document) { order.add("attached"); }

            @Override public void onDocumentDetached(Document document) { order.add("detached"); }
        };
        try (BulixEngine engine = BulixEngine.builder().build()) {
            View v = view(engine, "<img src='pic:both'><img src='pic:first'><p style='background:url(pic:bg)'>a</p>", host).lifecycleListener(log).build();
            v.frame(16, true);
            v.load(page("<p style='background:url(pic:both)'>b</p><img src='pic:second'>"));
            v.frame(32, true);
            v.frame(48, true);
            assertEquals(List.of("attached", "detached", "attached"), order.subList(0, 3));
            assertEquals(Set.of("pic:first", "pic:bg"), Set.copyOf(order.subList(3, order.size())));
            assertEquals(Set.of("pic:both", "pic:second"), host.held);
            order.clear();
            v.close();
            assertEquals("detached", order.getFirst());
            assertEquals(new TreeSet<>(List.of("pic:both", "pic:second")), new TreeSet<>(order.subList(1, order.size())));
            assertEquals(3, order.size());
        }
        assertEquals(List.of(), host.wrong);
    }

    /** 見えないビューは描かないが、文書を替えたら前の文書の画像を知らせる。 */
    @Test
    void aHiddenViewStillReleasesTheImagesOfTheDocumentItLeft() {
        Host host = new Host();
        try (BulixEngine engine = BulixEngine.builder().build(); View v = view(engine, "<img src='pic:a'>", host).build()) {
            v.frame(16, true);
            v.setVisible(false);
            v.load(page("<img src='pic:b'>"));
            v.frame(32, false);
            assertEquals(List.of("pic:a"), host.told);
        }
    }

    @Test
    void aThrowingHostIsReportedAndTheOtherImagesAreStillTold() {
        List<ErrorReport> errors = new CopyOnWriteArrayList<>();
        Host host = new Host() {
            @Override
            public void unused(String src) {
                super.unused(src);
                if (src.equals("pic:1")) throw new IllegalStateException("わざと");
            }
        };
        try (BulixEngine engine = BulixEngine.builder().build();
             View v = view(engine, "<div id=d><img src='pic:0'><img src='pic:1'><img src='pic:2'></div>", host).onError(errors::add).build()) {
            v.frame(16, true);
            in(v, d -> d.getElementById("d").remove());
            v.frame(32, true);
            assertEquals(Set.of("pic:0", "pic:1", "pic:2"), Set.copyOf(host.told));
            assertEquals(1, errors.size());
            assertEquals("pic:1", errors.getFirst().detail());
            in(v, d -> d.getBody().appendChild(d.createElement("p")));
            assertTrue(v.frame(48, false), "次のフレームも組める");
        }
    }

    /** 拡張が登録したスキームの口にも、その口が答えた名前だけが届く。 */
    @Test
    void theSourceOfASchemeHearsAboutItsOwnImages() {
        Host scheme = new Host(), view = new Host();
        Extension items = ctx -> ctx.resources().register("item", scheme);
        try (BulixEngine engine = BulixEngine.builder().build();
             View v = view(engine, "<div id=d><img src='item:a'><img src='pic:b'></div>", view).extension(items).build()) {
            v.frame(16, true);
            in(v, d -> d.getElementById("d").remove());
            v.frame(32, true);
            assertEquals(List.of("item:a"), scheme.told);
            assertEquals(List.of("pic:b"), view.told);
        }
    }

    // ---------------------------------------------------------------- 乱数の列

    /** 試験が持つ、頁の要素の写し（どの画像を使うはずかを、エンジンと別に数える）。 */
    private static final class Item {
        final String id, kind;
        String name;
        int box = -1; // 入っている箱の番号（-1 は文書の外）
        boolean hidden;

        Item(String id, String kind, String name) {
            this.id = id;
            this.kind = kind;
            this.name = name;
        }
    }

    private static final List<String> KINDS = List.of("img", "bg", "mask", "li", "svg", "before", "line", "cell", "poster");
    private static final List<String> NAMES = List.of("pic:a", "pic:b", "pic:c", "pic:d", "late:e", "late:f", "pic:g");
    private static final int BOXES = 4;

    private static String sheet() {
        StringBuilder b = new StringBuilder("<style>.hide{display:none!important}");
        for (int i = 0; i < NAMES.size(); i++) {
            b.append(".b").append(i).append("::before{content:url(").append(NAMES.get(i)).append(")}");
            b.append(".l").append(i).append("::first-line{background:url(").append(NAMES.get(i)).append(")}");
        }
        return b.append("</style>").toString();
    }

    /** {@code BOXES} 個の入れ物（1 つおきに画面の外へ離す）と、始めから使う画像 1 つ。 */
    private static String randomPage(String always) {
        StringBuilder b = new StringBuilder(sheet());
        for (int i = 0; i < BOXES; i++) b.append("<div id=c").append(i).append("></div>").append(i == 1 ? "<div style='height:3000px'></div>" : "");
        return page(b.append("<img id=always src='").append(always).append("'>").toString());
    }

    private static void show(Element e, Item it) {
        String url = "url(" + it.name + ")", box = "width:6px;height:6px;";
        int n = NAMES.indexOf(it.name);
        String cls = it.kind.equals("before") ? "b" + n : it.kind.equals("line") ? "l" + n : "";
        e.setAttribute("class", (it.hidden ? "hide " : "") + cls);
        switch (it.kind) {
            case "img" -> e.setAttribute("src", it.name);
            case "poster" -> e.setAttribute("poster", it.name);
            case "bg" -> e.setAttribute("style", box + "background-image:" + url);
            case "mask" -> e.setAttribute("style", box + "background:red;mask-image:" + url);
            case "li" -> e.setAttribute("style", "display:list-item;list-style-image:" + url);
            case "cell" -> e.setAttribute("style", "display:table-cell;background-image:" + url);
            case "svg" -> ((Element) e.getFirstChild()).setAttribute("href", it.name);
            default -> { }
        }
    }

    private static Element create(Document d, Item it) {
        Element e = d.createElement(switch (it.kind) {
            case "img" -> "img";
            case "svg" -> "svg";
            case "poster" -> "video";
            default -> "div";
        });
        e.setAttribute("id", it.id);
        if (it.kind.equals("svg")) {
            Element image = d.createElement("image");
            for (Element sized : List.of(e, image)) {
                sized.setAttribute("width", "6");
                sized.setAttribute("height", "6");
            }
            e.appendChild(image);
        } else if (!it.kind.equals("img") && !it.kind.equals("poster")) {
            e.setTextContent("x");
        }
        show(e, it);
        return e;
    }

    private void run(long seed, boolean worker, int steps) {
        Random r = new Random(seed);
        Host host = new Host();
        List<Item> items = new ArrayList<>();
        Map<String, Element> detached = new LinkedHashMap<>();
        boolean[] gone = new boolean[BOXES], hidden = new boolean[BOXES];
        String[] always = {"pic:a"};
        int[] t = {0};
        List<String> log = new ArrayList<>();
        try (BulixEngine engine = BulixEngine.builder().build()) {
            View.Builder b = engine.createView().html(randomPage(always[0])).size(80, 60).images(host);
            View v = (worker ? b.workerThread() : b).build();
            Element[] boxes = new Element[BOXES];
            io.github.bulixengine.api.dom.Node[] body = new io.github.bulixengine.api.dom.Node[1];
            Runnable enter = () -> in(v, d -> {
                body[0] = d.getBody();
                for (int i = 0; i < BOXES; i++) boxes[i] = d.getElementById("c" + i);
            });
            enter.run();
            for (int step = 0; step < steps; step++) {
                for (int k = 1 + r.nextInt(3); k > 0; k--) {
                    int op = r.nextInt(100), c = r.nextInt(BOXES);
                    Item it = items.isEmpty() ? null : items.get(r.nextInt(items.size()));
                    String name = NAMES.get(r.nextInt(NAMES.size()));
                    if (op < 30 || it == null) {
                        Item add = new Item("i" + step + "_" + k, KINDS.get(r.nextInt(KINDS.size())), name);
                        add.box = c;
                        items.add(add);
                        log.add("add " + add.kind + " " + name + " → c" + c);
                        in(v, d -> boxes[c].insertBefore(create(d, add), r.nextBoolean() ? boxes[c].getFirstChild() : null));
                    } else if (op < 50) {
                        it.name = name;
                        log.add("name " + it.id + " " + it.kind + " " + name);
                        in(v, d -> show(element(boxes, detached, it), it));
                    } else if (op < 62) {
                        it.hidden = !it.hidden;
                        log.add("hide " + it.id + " " + it.kind + " " + it.hidden);
                        in(v, d -> show(element(boxes, detached, it), it));
                    } else if (op < 78) { // 外すか、別の入れ物へ動かす
                        boolean away = r.nextBoolean();
                        log.add((away ? "remove " : "move ") + it.id + " " + it.kind + " → c" + c);
                        in(v, d -> {
                            Element e = element(boxes, detached, it);
                            if (away) {
                                e.remove();
                                detached.put(it.id, e);
                            } else {
                                boxes[c].appendChild(e);
                                detached.remove(it.id);
                            }
                        });
                        it.box = away ? -1 : c;
                    } else if (op < 85) {
                        hidden[c] = !hidden[c];
                        log.add("box " + c + " hidden " + hidden[c]);
                        in(v, d -> boxes[c].setAttribute("class", hidden[c] ? "hide" : ""));
                    } else if (op < 92) {
                        gone[c] = !gone[c];
                        log.add("box " + c + " gone " + gone[c]);
                        in(v, d -> {
                            if (gone[c]) boxes[c].remove();
                            else body[0].appendChild(boxes[c]);
                        });
                    } else if (op < 96) {
                        log.add("arrive " + name);
                        host.arrived.add(name);
                        v.invalidate().images();
                    } else if (op < 98) {
                        log.add("resize");
                        v.resize(60 + r.nextInt(60), 60);
                    } else {
                        always[0] = name;
                        log.add("load " + name);
                        items.clear();
                        detached.clear();
                        Arrays.fill(gone, false);
                        Arrays.fill(hidden, false);
                        v.load(randomPage(name));
                        enter.run();
                    }
                }
                Set<String> must = new TreeSet<>(), may = new TreeSet<>(); // 必ず聞いて持っているもの・使っているもの
                must.add(always[0]);
                for (Item it : items) {
                    boolean in = it.box >= 0 && !gone[it.box], shown = in && !it.hidden && !hidden[it.box];
                    if (shown) must.add(it.name);
                    if (it.kind.equals("img") && in) may.add(it.name); // 箱が無くても使っている（読めた後で戻した img は、箱を持つまで聞き直さない）
                    // 結果を待つ間に外した img は、届くまで使っている。前の候補を待ち続けることは無い
                    if (it.kind.equals("img") && !in && it.name.startsWith("late:") && !host.arrived.contains(it.name)) may.add(it.name);
                }
                may.addAll(must);
                BooleanSupplier same = () -> host.held.containsAll(must) && may.containsAll(host.held);
                int before = host.told.size();
                long end = System.nanoTime() + 10_000_000_000L;
                do {
                    v.frame(t[0] += 16, true);
                } while (!same.getAsBoolean() && worker && System.nanoTime() < end);
                boolean early = !worker && !Collections.disjoint(host.told.subList(before, host.told.size()), may); // 使っているのに知らせた
                if (!same.getAsBoolean() || early) {
                    throw new AssertionError("seed " + seed + " step " + step + ": 使っている " + must + " " + may + "、ホスト " + new TreeSet<>(host.held)
                            + (early ? "、知らせた " + host.told.subList(before, host.told.size()) : "")
                            + "\n" + String.join("\n", log.subList(Math.max(0, log.size() - 12), log.size())));
                }
            }
            if (!worker) { // 何も変えなければ、知らせも引き直しも続かない
                v.frame(t[0] += 16, true);
                int told = host.told.size();
                for (int i = 0; i < 3; i++) v.frame(t[0] += 16, false);
                assertEquals(told, host.told.size(), "静止した頁で知らせが続く: seed " + seed);
            }
            v.close();
        }
        assertEquals(Set.of(), host.held, "閉じたら全て: seed " + seed);
        if (!worker) assertEquals(List.of(), host.wrong, "聞いていない名前: seed " + seed);
        assertEquals(1, host.threads.size(), "いつも論理の側から: " + host.threads);
        assertEquals(worker, host.threads.iterator().next() != Thread.currentThread());
    }

    /** 今の木から id で探す（入れ物ごと文書から外れていても）。 */
    private static Element element(Element[] boxes, Map<String, Element> detached, Item it) {
        Element e = detached.get(it.id);
        return e != null ? e : boxes[it.box].querySelector("#" + it.id);
    }

    @Test
    void theHostHoldsExactlyWhatThePageUsesWhateverHappens() {
        for (long seed = 1; seed <= 40; seed++) run(seed, false, 60);
    }

    @Test
    void theSameHoldsWhenTheLogicRunsOnItsOwnThread() {
        for (long seed = 101; seed <= 110; seed++) run(seed, true, 60);
    }
}
