package io.github.bulixengine.spi.element;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.spi.Extension;
import io.github.bulixengine.spi.ExtensionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 要素の振る舞いの寿命（計画書 §2.5 の BX-363A）: 接続・見張る属性の変更・切断・付け直し・文書の終わり・ビューを閉じること。
 * 知らせは論理の側のマイクロタスクの checkpoint に起きた順で届き、振る舞いは要素ごとに 1 つ（付け直しても同じもの）。
 */
class ElementBehaviorLifecycleTest {

    /** 知らせを記録する振る舞い（{@code id} 属性で要素を名指す）。 */
    private static final class Logging implements ElementBehavior {
        final List<String> log;
        final Element element;
        final String kind;

        Logging(List<String> log, Element element, String kind) {
            this.log = log;
            this.element = element;
            this.kind = kind;
        }

        private String who() {
            return kind + ":" + element.getId();
        }

        @Override public void connected() { log.add(who() + " connected"); }

        @Override public void attributeChanged(String name, String oldValue, String newValue) {
            log.add(who() + " " + name + " " + oldValue + "->" + newValue);
        }

        @Override public void disconnected() { log.add(who() + " disconnected"); }
    }

    private static final class Fixture implements Extension {
        final List<String> log = new ArrayList<>();
        final AtomicInteger made = new AtomicInteger();

        @Override
        public void install(ExtensionContext ctx) {
            ctx.elements().define("x-live").behavior(e -> {
                made.incrementAndGet();
                return new Logging(log, e, "tag");
            }, "level").register();
            ctx.behaviors().register("data-tip", e -> new Logging(log, e, "tip"));
        }
    }

    private static View view(Fixture f, String body) {
        return BulixEngine.html("<html><body>" + body + "</body></html>").size(100, 100).manualTime().extension(f).build();
    }

    @Test
    void connectsOnLoadAndReportsObservedAttributesOnly() {
        Fixture f = new Fixture();
        try (View v = view(f, "<x-live id='a' level='1'></x-live><p id='b' data-tip='hi'></p><x-other id='c' data-x='1'></x-other>")) {
            assertEquals(List.of(), f.log, "知らせは checkpoint まで届かない");
            v.frame(0, false);
            assertEquals(List.of("tag:a connected", "tip:b connected"), f.log, "文書の順に接続");
            f.log.clear();
            v.post(w -> {
                Document d = w.getDocument();
                d.getElementById("a").setAttribute("level", "2");
                d.getElementById("a").setAttribute("title", "not observed");
                d.getElementById("b").setAttribute("data-tip", "bye");
                d.getElementById("b").setAttribute("class", "k");
                assertEquals(List.of(), f.log, "DOM を変えている最中には呼ばない");
            });
            assertEquals(List.of("tag:a level 1->2", "tip:b data-tip hi->bye"), f.log, "仕事の終わりの checkpoint で起きた順に");
            assertEquals(1, f.made.get());
        }
    }

    @Test
    void reconnectingReusesTheBehaviourAndReplaysTheOrder() {
        Fixture f = new Fixture();
        try (View v = view(f, "<div id='host'><x-live id='a'></x-live></div><div id='other'></div>")) {
            v.frame(0, false);
            f.log.clear();
            v.post(w -> {
                Document d = w.getDocument();
                Element a = d.getElementById("a");
                a.remove();
                d.getElementById("other").appendChild(a); // 同じ仕事の中で外して付け直す
            });
            assertEquals(List.of("tag:a disconnected", "tag:a connected"), f.log);
            f.log.clear();
            Element[] kept = new Element[1];
            v.post(w -> {
                kept[0] = w.getDocument().getElementById("a");
                kept[0].remove();
            });
            assertEquals(List.of("tag:a disconnected"), f.log);
            v.post(w -> kept[0].setAttribute("level", "9")); // つながっていない間の変更は知らせない
            v.post(w -> w.getDocument().getBody().appendChild(kept[0]));
            assertEquals(List.of("tag:a disconnected", "tag:a connected"), f.log);
            assertEquals(1, f.made.get(), "付け直しても同じ振る舞い");
            f.log.clear();
            v.post(w -> {
                Element fresh = w.getDocument().createElement("x-live");
                fresh.setId("n");
                w.getDocument().getBody().appendChild(fresh);
                fresh.remove(); // 付けてすぐ外す: 接続と切断が続けて届く
            });
            assertEquals(List.of("tag:n connected", "tag:n disconnected"), f.log);
        }
    }

    @Test
    void attributeBehavioursFollowTheirAttribute() {
        Fixture f = new Fixture();
        try (View v = view(f, "<p id='p'></p>")) {
            v.frame(0, false);
            v.post(w -> w.getDocument().getElementById("p").setAttribute("data-tip", "one"));
            v.post(w -> w.getDocument().getElementById("p").setAttribute("data-tip", "two"));
            v.post(w -> w.getDocument().getElementById("p").removeAttribute("data-tip"));
            v.post(w -> w.getDocument().getElementById("p").setAttribute("data-tip", "three"));
            v.post(w -> w.getDocument().getElementById("p").remove());
            assertEquals(List.of("tip:p connected", "tip:p data-tip one->two", "tip:p disconnected", "tip:p connected", "tip:p disconnected"),
                    f.log);
        }
    }

    @Test
    void innerHtmlContentConnects() {
        Fixture f = new Fixture();
        try (View v = view(f, "<div id='box'></div>")) {
            v.frame(0, false);
            v.post(w -> w.getDocument().getElementById("box").setInnerHTML("<x-live id='i'></x-live><span id='s' data-tip='t'></span>"));
            assertEquals(List.of("tag:i connected", "tip:s connected"), f.log);
            f.log.clear();
            v.post(w -> w.getDocument().getElementById("box").setInnerHTML(""));
            assertEquals(List.of("tag:i disconnected", "tip:s disconnected"), f.log);
        }
    }

    @Test
    void documentEndAndCloseDisconnectAndReleaseTheBehaviours() {
        Fixture f = new Fixture();
        View v = view(f, "<x-live id='a'></x-live><x-live id='b'></x-live>");
        try {
            v.frame(0, false);
            f.log.clear();
            v.load("<html><body><x-live id='c'></x-live></body></html>");
            assertEquals(List.of("tag:a disconnected", "tag:b disconnected"), f.log, "前の文書のつながっている振る舞いへ切断を知らせる");
            v.frame(1, false);
            assertEquals(List.of("tag:a disconnected", "tag:b disconnected", "tag:c connected"), f.log, "新しい文書の要素は新しい振る舞い");
            f.log.clear();
        } finally {
            v.close();
        }
        assertEquals(List.of("tag:c disconnected"), f.log, "ビューを閉じると切断する");
        v.close();
        assertEquals(List.of("tag:c disconnected"), f.log, "2 度目の close は何もしない");
    }

    @Test
    void aFailingBehaviourDoesNotStopTheOthers() {
        Extension ext = ctx -> {
            ctx.elements().define("x-bad").behavior(e -> new ElementBehavior() {
                @Override public void connected() { throw new IllegalStateException("broken behaviour"); }
            }).register();
            ctx.elements().define("x-null").behavior(e -> null).register();
        };
        Fixture f = new Fixture();
        String html = "<html><body><x-bad></x-bad><x-null></x-null><x-live id='after'></x-live></body></html>";
        try (View v = BulixEngine.html(html).size(40, 40).extension(ext).extension(f).build()) {
            v.frame(0, false);
            assertEquals(List.of("tag:after connected"), f.log, "例外は報告して次の知らせへ進む");
        }
    }

    @Test
    void workerThreadDeliversOnTheLogicSide() throws Exception {
        List<String> threads = java.util.Collections.synchronizedList(new ArrayList<>());
        Extension ext = ctx -> ctx.elements().define("x-live").behavior(e -> new ElementBehavior() {
            @Override public void connected() { threads.add(Thread.currentThread().getName()); }
        }).register();
        try (View v = BulixEngine.html("<x-live></x-live>").size(40, 40).workerThread().extension(ext).build()) {
            v.post(w -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS);
            v.stepLogic(0);
            v.post(w -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1, threads.size(), threads.toString());
            assertNotEquals(Thread.currentThread().getName(), threads.get(0), "ワーカー方式では論理の側のスレッドで届く");
        }
    }
}
