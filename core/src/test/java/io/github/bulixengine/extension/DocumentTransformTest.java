package io.github.bulixengine.extension;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.DocumentTransform;
import io.github.bulixengine.host.View;
import io.github.bulixengine.host.ViewLifecycleListener;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 独自の構文は解析の前の変換だけが直す（計画書 PUBLIC_API_DESIGN の M6f-5B）: 通常の {@code load}・最初の文書・{@code innerHTML} は Markdown・
 * {@code <include>}・独自の空要素・属性の別名を解かず標準の HTML として解析し、{@code view.load(source, transform)} だけが変換を掛ける。変換が
 * 失敗したら今の文書を保つ。
 */
class DocumentTransformTest {

    private static Document doc(View v) {
        return v.window().getDocument();
    }

    @Test
    void normalLoadingParsesOnlyStandardHtml() {
        List<String> asked = Collections.synchronizedList(new ArrayList<>());
        String html = "<html><body><div id='md' data-markdown># Hi</div><include src='part.html'></include>"
                + "<div><x-gap id='gap'/>after</div><p id='p' mc-if='false'>shown</p></body></html>";
        try (View v = BulixEngine.html(html).size(60, 60).resources(name -> {
            asked.add(name);
            return "<b id='included'>in</b>";
        }).build()) {
            v.frame(0, true);
            Document d = doc(v);
            assertEquals("# Hi", d.getElementById("md").getTextContent(), "data-markdown を Markdown として解かない");
            assertNull(d.querySelector("h1"));
            assertNotNull(d.querySelector("include"), "<include> は取り込まず未知の要素のまま");
            assertNull(d.getElementById("included"));
            assertFalse(asked.contains("part.html"), "取り込みのために資源を読まない: " + asked);
            assertEquals("after", d.getElementById("gap").getTextContent(), "独自要素の自己終了の印は無視する（標準の解析）");
            assertEquals("false", d.getElementById("p").getAttribute("mc-if"), "属性の別名は無い（ただの属性）");

            v.post(w -> w.getDocument().getElementById("p").setInnerHTML("<div data-markdown># In</div>"));
            assertNull(doc(v).querySelector("h1"), "innerHTML も同じ");
            v.load("# Plain text\n\n- a\n- b\n");
            v.frame(1, true);
            assertNull(doc(v).querySelector("h1"), "Markdown らしい文書も通常の load では文字のまま");
            assertNull(doc(v).querySelector("li"));
        }
    }

    @Test
    void markdownTransformProducesStandardElementsAndImagesUseTheSchemeResolver() {
        List<String> asked = Collections.synchronizedList(new ArrayList<>());
        int[] red = new int[8 * 8];
        java.util.Arrays.fill(red, 0xFFFF0000);
        Extension items = ctx -> ctx.resources().register("item", src -> {
            asked.add(src);
            return SurfaceImage.of(8, 8, red);
        });
        try (View v = BulixEngine.html("<p id='old'>old</p>").size(80, 120).extension(items).build()) {
            v.load("# Title\n\nSome **bold** text\n\n![gem](item:diamond)\n\n- one\n- two\n", DocumentTransform.markdown());
            v.frame(0, true);
            Document d = doc(v);
            assertNull(d.getElementById("old"), "文書を替えた");
            Element h1 = d.querySelector("h1");
            assertNotNull(h1);
            assertEquals("Title", h1.getTextContent());
            assertEquals("bold", d.querySelector("strong").getTextContent());
            assertEquals(2, d.querySelectorAll("li").getLength());
            assertEquals("item:diamond", d.querySelector("img").getAttribute("src"));
            assertTrue(asked.contains("item:diamond"), "Markdown の画像も同じ解決の口を通る: " + asked);
        }
    }

    @Test
    void customTransformsChainAndRunOnceOnTheLogicSide() throws Exception {
        List<String> threads = Collections.synchronizedList(new ArrayList<>());
        DocumentTransform selfClosing = source -> {
            threads.add(Thread.currentThread().getName());
            return source.replaceAll("<(x-[a-z-]+)([^>]*)/>", "<$1$2></$1>");
        };
        DocumentTransform tag = source -> source + "<i id='tail'>t</i>";
        try (View v = BulixEngine.html("<p>x</p>").size(60, 60).workerThread().build()) {
            v.load("<x-gap id='gap'/><b id='after'>b</b>", selfClosing.andThen(tag));
            String[] seen = new String[3];
            v.post(w -> {
                Document d = w.getDocument();
                seen[0] = d.getElementById("gap").getTextContent();
                seen[1] = String.valueOf(d.getElementById("after") != null);
                seen[2] = String.valueOf(d.getElementById("tail") != null);
            }).get(10, TimeUnit.SECONDS);
            assertEquals("", seen[0], "変換が独自要素を開始と終了の組にした");
            assertEquals("true", seen[1]);
            assertEquals("true", seen[2], "andThen は前の変換の後に掛ける");
            assertEquals(1, threads.size(), "変換は 1 回");
            assertNotEquals(Thread.currentThread().getName(), threads.get(0), "ワーカー方式では論理の側のスレッドで呼ぶ");
        }
        DocumentTransform nothing = source -> null;
        assertThrows(IllegalStateException.class, () -> nothing.andThen(tag).toHtml("x"), "前の変換が null なら失敗");
    }

    @Test
    void aFailingTransformKeepsTheCurrentDocument() {
        List<String> events = new ArrayList<>();
        RuntimeException boom = new IllegalArgumentException("壊れた文書");
        try (View v = BulixEngine.html("<p id='old'>old</p>").size(60, 60).build()) {
            v.frame(0, true);
            v.addLifecycleListener(new ViewLifecycleListener() {
                @Override public void onLoaded() { events.add("loaded"); }
                @Override public void onLoadFailed(Throwable error) { events.add("failed " + error.getMessage()); }
            });
            v.load("# x", source -> { throw boom; });
            v.frame(1, true);
            v.load("# y", source -> null);
            v.frame(2, true);
            assertEquals(List.of("failed 壊れた文書", "failed 文書の変換が null を返した"), events);
            assertNotNull(doc(v).getElementById("old"), "今の文書を保つ");
            v.load("<p id='new'>new</p>", source -> source);
            v.frame(3, true);
            assertEquals("loaded", events.get(events.size() - 1));
            assertNotNull(doc(v).getElementById("new"));
        }
    }

    /** エンジンは独自の構文の名前を直書きしない（旧 HostSyntaxTest の番人。属性の別名・Markdown のタグ・取り込みの要素は解析の前の変換が持つ）。 */
    @Test
    void engineSourcesHoldNoHostSyntaxNames() throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("core/src/main/java"))) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String s = Files.readString(f);
                for (String t : new String[] {"\"mc-if\"", "\"mc-for\"", "\"mc-markdown\"", "\"data-markdown\"", "\"include\""}) {
                    if (s.contains(t)) found.add(f + " が " + t);
                }
            }
        }
        assertEquals(List.of(), found, "独自の構文の名前を直書きしている（変換は view.load(source, transform) に渡す）");
    }
}
