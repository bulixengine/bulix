package io.github.bulixengine.core.l5_host.engine_context;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import io.github.bulixengine.core.l5_host.engine_context.HostServices;
import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRegistry;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l2_document.dom.html_parser.ParseLimits;
import io.github.bulixengine.core.l1_base.text.font.FontFaceRules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * BX-107 第 2〜4 段: 書体の読み手・アニメ状態の置き場・解析の上限・置換要素・ローカル環境・テンプレート構文（属性の別名・
 * Markdown タグ）・タグマクロが面ごとの文脈にあり、面同士で混ざらない。
 */
class EngineContextHostSeamsTest {
    /**
     * BX-366: 画像としての SVG の取得元（資源の読み手・HTTP）と画像の固有サイズの解決は文脈に無い（ビューの画像の読み方 {@code View.Builder#images}
     * だけが答える）。以前は MOD の起動が global の文脈へ入れ、全てのビューが同じ名前を同じ資源に解いた。
     */
    @Test
    void imageSourcesAreNotInTheContext() throws Exception {
        for (String gone : new String[] {"intrinsicSizeResolver", "svgSource", "svgResourceReader", "svgHttpSource"}) {
            assertThrows(NoSuchMethodException.class, () -> HostServices.class.getMethod(gone), "文脈に " + gone + " が戻った");
        }
        assertThrows(ClassNotFoundException.class, () -> Class.forName("io.github.bulixengine.core.l2_document.svg.SvgSources"));
    }

    /**
     * BX-263 ①: ビューを作っても、文脈（このスレッドでは global）の画像の画素数の解決を書き換えない。以前は {@code StandaloneHost} と
     * {@code SoftwareRendering} の作成が {@code pixelSizeFallback} を既定へ書き戻し、同じ JVM の別のホストの解決（WPT の木を読む
     * 計測の道具）が消えて、後から描いた {@code border-image} の結果が作った順で変わった。既定は文脈の既定の値に置く。
     */
    @Test
    void creatingAViewDoesNotRewriteTheContextsImageSizes() throws Exception {
        EngineContext ctx = new EngineContext();
        io.github.bulixengine.core.l3_layout.scroll_and_viewport.IntrinsicSizeResolver mine = src -> new int[] {7, 9};
        ctx.updateHost(h -> h.withPixelSizeFallback(mine));
        EngineContext.callWith(ctx, () -> {
            new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost("<p>x</p>", 100, 50).close();
            io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering.frame("<p>x</p>", 100, 50,
                    io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK);
            return null;
        });
        assertSame(mine, ctx.host().pixelSizeFallback(), "ビューの作成がホストの解決を書き換えた");
        assertNotNull(new EngineContext().host().pixelSizeFallback(), "既定の値を持つ（ビューを作って入れるのではない）");
    }

    @Test
    void fontReaderIsPerContext() {
        List<String> a = new ArrayList<>(), b = new ArrayList<>();
        EngineContext ca = new EngineContext(), cb = new EngineContext();
        ca.updateHost(h -> h.base(v -> v.withFontReader(s -> { a.add(s); return null; })));
        cb.updateHost(h -> h.base(v -> v.withFontReader(s -> { b.add(s); return null; })));
        String css = "@font-face{font-family:iso;src:url(x:f.ttf)}";
        EngineContext.runWith(ca, () -> FontFaceRules.extractAndRegister(css, null));
        EngineContext.runWith(cb, () -> FontFaceRules.extractAndRegister(css, null));
        assertEquals(List.of("x:f.ttf", "x:font/f.ttf"), a);
        assertEquals(List.of("x:f.ttf", "x:font/f.ttf"), b);
        List<String> before = new ArrayList<>(a);
        EngineContext.runWith(cb, () -> FontFaceRules.extractAndRegister(css, null));
        assertEquals(before, a, "別の面の読み込みで a の読み手が呼ばれた");
    }

    @Test
    void parseLimitsAreContextual() {
        EngineContext strict = new EngineContext();
        strict.updateHost(h -> h.document(d -> d.withParseLimits(new ParseLimits(5, 256, true))));
        assertSame(ParseLimits.DEFAULT, HtmlParser.defaultLimits());
        String many = "<div></div>".repeat(50);
        EngineContext.runWith(strict, () -> {
            assertEquals(5, HtmlParser.defaultLimits().maxTokens());
            assertThrows(ParseLimits.HtmlLimitExceededException.class, () -> HtmlParser.parse(many));
        });
        assertNotNull(HtmlParser.parse(many), "global は既定の上限のまま");
    }

    @Test
    void concurrentThreadsKeepTheirOwnLimits() throws Exception {
        EngineContext a = new EngineContext(), b = new EngineContext();
        a.updateHost(h -> h.document(d -> d.withParseLimits(new ParseLimits(7, 256, false))));
        b.updateHost(h -> h.document(d -> d.withParseLimits(new ParseLimits(9, 256, false))));
        AtomicReference<String> fail = new AtomicReference<>();
        Thread[] ts = new Thread[2];
        for (int t = 0; t < 2; t++) {
            EngineContext mine = t == 0 ? a : b;
            int lim = t == 0 ? 7 : 9;
            ts[t] = new Thread(() -> EngineContext.runWith(mine, () -> {
                for (int i = 0; i < 5000 && fail.get() == null; i++) {
                    if (HtmlParser.defaultLimits().maxTokens() != lim) {
                        fail.compareAndSet(null, "混ざった: 反復 " + i);
                    }
                }
            }));
            ts[t].start();
        }
        for (Thread t : ts) t.join();
        assertNull(fail.get());
    }

    @Test
    void replacedElementsAreRegisteredPerContext() {
        io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter p = new io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter() {
            @Override public io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind kind() { return io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind.IMAGE_LIKE; }
        };
        EngineContext a = new EngineContext(), b = new EngineContext();
        a.updateHost(h -> h.document(d -> d.withReplacedElement("x-iso", p)));
        EngineContext.runWith(a, () -> {
            assertTrue(ElementRegistry.of("x-iso", null).replaced().host());
            assertSame(p, ElementRegistry.of("x-iso", null).host());
        });
        EngineContext.runWith(b, () -> assertFalse(ElementRegistry.of("x-iso", null).replaced().host()));
        assertFalse(ElementRegistry.of("x-iso", null).replaced().host());
        assertTrue(ElementRegistry.of("viewport-3d", null).replaced().host(), "ビルトインはどの面でも見える");
        assertThrows(IllegalArgumentException.class, () -> a.updateHost(h -> h.document(d -> d.withReplacedElement("", p))));
    }

    /** BX-107 第 4 段: タグマクロは面ごと。2 スレッドが同時に自分の面だけを見る（属性の別名・Markdown のタグは BX-363B で消した）。 */
    @Test
    void tagMacrosDoNotCrossContextsAcrossThreads() throws Exception {
        EngineContext a = new EngineContext(), b = new EngineContext();
        a.updateHost(h -> h.document(d -> d.withTagMacro("x-t", src -> List.of(io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("i")))));
        b.updateHost(h -> h.document(d -> d.withTagMacro("x-t", src -> List.of(io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("b")))));
        AtomicReference<String> fail = new AtomicReference<>();
        Thread[] ts = new Thread[2];
        for (int t = 0; t < 2; t++) {
            EngineContext mine = t == 0 ? a : b;
            String tag = t == 0 ? "i" : "b";
            ts[t] = new Thread(() -> EngineContext.runWith(mine, () -> {
                for (int i = 0; i < 3000 && fail.get() == null; i++) {
                    var root = HtmlParser.parse("<div><x-t></x-t></div>");
                    io.github.bulixengine.core.l2_document.dom.document_object.CustomTagExpander.expand(root, EngineContext.current().host().document().vocabulary().tagMacros());
                    boolean ok = root.children().get(0).children().size() == 1 && tag.equals(root.children().get(0).children().get(0).tag);
                    if (!ok) fail.compareAndSet(null, "混ざった: 反復 " + i);
                }
            }));
            ts[t].start();
        }
        for (Thread t : ts) t.join();
        assertNull(fail.get());
        var root = HtmlParser.parse("<div><x-t></x-t></div>");
        io.github.bulixengine.core.l2_document.dom.document_object.CustomTagExpander.expand(root, EngineContext.current().host().document().vocabulary().tagMacros());
        assertEquals("x-t", root.children().get(0).children().get(0).tag, "global には効かない");
    }

    /** 番人: 窓口に static の setter と、文脈以外の差し込み口が戻らない。登録表（構文・タグマクロ）にも static の登録口を戻さない。 */
    @Test
    void seamsStayStateless() throws Exception {
        Path main = Path.of("core/src/main/java/io/github/bulixengine/core");
        for (String f : new String[] {"l1_base/text/font/FontFaceRules.java", "l2_document/dom/html_parser/HtmlParser.java", "l2_document/css/computed_style/GlyphUnits.java", "l2_document/dom/element_definitions/ElementRegistry.java"}) {
            String src = Files.readString(main.resolve(f));
            assertFalse(src.contains("public static void set"), f + " に static setter が戻った");
            assertEquals(1, src.split("static volatile java\\.util\\.function\\.Supplier<", -1).length - 1, f + ": 文脈の引き口は 1 つだけ");
        }

        for (String f : new String[] {"l2_document/dom/document_object/CustomTagExpander.java"}) {
            String src = Files.readString(main.resolve(f));
            assertFalse(src.contains("static synchronized void register"), f + " に static の登録口が戻った（DocumentServices の with… を使う）");
            assertFalse(src.contains("static synchronized void resetToDefaults"), f + " に static の後始末が戻った");
        }
        assertFalse(Files.readString(RatchetSupport.source("SceneTraversal")).contains("public static void set"), "SceneTraversal に static setter が戻った");
        assertFalse(Files.readString(RatchetSupport.source("SceneEmitter")).contains("public static void set"), "SceneEmitter に static setter が戻った");
    }
}
