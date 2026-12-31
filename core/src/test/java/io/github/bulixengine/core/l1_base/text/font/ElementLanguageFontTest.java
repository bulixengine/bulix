package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l5_host.document.DocumentLoader;
import io.github.bulixengine.core.l5_host.view.FrameRender;
import io.github.bulixengine.core.l5_host.document.Document;
import io.github.bulixengine.core.l5_host.view.ScrollState;
import io.github.bulixengine.core.l5_host.host.surface.StandaloneHost;
import io.github.bulixengine.core.l2_document.box.BoxNode;
import io.github.bulixengine.core.l2_document.box.StyleSource;
import io.github.bulixengine.core.l2_document.css.ElementLanguage;
import io.github.bulixengine.core.l2_document.css.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.Style;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.node.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node.HtmlNode;
import io.github.bulixengine.core.l3_layout.fragment.FragmentLayout;
import io.github.bulixengine.core.l3_layout.fragment.LayoutSession;
import io.github.bulixengine.core.l4_paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.model.FontFace;
import io.github.bulixengine.core.l1_base.text.model.FontFeatures;
import io.github.bulixengine.core.l1_base.text.model.FontResolver;
import io.github.bulixengine.core.l1_base.text.model.FontStyle;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLElement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-361H: 要素の言語（{@code lang} / {@code xml:lang} / 文書の既定）の継承・書体解決の鍵・OpenType {@code locl}・
 * 採寸と描画の一致・増分更新を OS に依らず検証する。
 */
class ElementLanguageFontTest {

    private static final Path LOCL_TTF = Path.of("core/src/test/resources/fonts/shaping/lang-locl-test.ttf");
    private static final Path GOLDEN_FILE = Path.of("core/src/test/resources/golden/lang-locl-pixels.txt");
    private static final String GOLDEN_RESOURCE = "/golden/lang-locl-pixels.txt";
    private static final int CANVAS_W = 120, CANVAS_H = 100;

    private static byte[] loclBytes() {
        try {
            return Files.readAllBytes(LOCL_TTF);
        } catch (IOException e) {
            throw new IllegalStateException("試験書体が読めない: " + LOCL_TTF, e);
        }
    }

    private static SystemFonts loclCatalog(Locale defaultLocale) {
        return new SystemFonts(List.of(new SystemFonts.Face(
                LOCL_TTF.toAbsolutePath(), 0, Set.of("langlocl test"), "LangLocl Test", 400, false, 5)), defaultLocale);
    }

    /** 言語別総称ファミリ・代替書体の OS 非依存試験用カタログ（各書体で「漢」の幅と形、「0」の幅を変える）。 */
    private static SystemFonts cjkFamilyCatalog(Locale defaultLocale) {
        List<SystemFonts.Face> faces = List.of(
                cjkFace("Noto Sans JP", "NotoSansJP", 680, 460, 40, 220, true),
                cjkFace("Noto Sans SC", "NotoSansSC", 820, 520, 40, 780, false),
                cjkFace("Noto Sans TC", "NotoSansTC", 740, 490, 200, 700, true),
                cjkFace("Noto Sans KR", "NotoSansKR", 560, 430, 100, 460, false),
                latinOnlyFace("Arial", "ArialTest", 500));
        return new SystemFonts(faces, defaultLocale);
    }

    private static SystemFonts.Face cjkFace(String family, String ps, int hanWidth, int zeroWidth, int x0, int x1, boolean tall) {
        byte[] bytes = buildMinimalTtf(family, ps, hanWidth, zeroWidth, true, x0, x1, tall);
        return new SystemFonts.Face(null, 0, Set.of(family.toLowerCase(Locale.ROOT)), family, 400, false, 5,
                new SystemFonts.MemoryFont(bytes));
    }

    private static SystemFonts.Face latinOnlyFace(String family, String ps, int zeroWidth) {
        byte[] bytes = buildMinimalTtf(family, ps, 500, zeroWidth, false, 40, 300, true);
        return new SystemFonts.Face(null, 0, Set.of(family.toLowerCase(Locale.ROOT)), family, 400, false, 5,
                new SystemFonts.MemoryFont(bytes));
    }

    private static String renderLangSpan(String attr, Locale locale, SystemFonts catalog) {
        String html = "<!doctype html><html><body style='margin:0;padding:0;background:#ffffff'>"
                + "<div " + attr + " style=\"font-family:'LangLocl Test';font-size:60px;line-height:80px;color:#000000\">漢</div>"
                + "</body></html>";
        int[] px = renderHost(html, catalog);
        return sha256(px);
    }

    private static int[] renderHost(String html, SystemFonts fonts) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(CANVAS_W, CANVAS_H, 1f).clearColor(0xFFFFFFFF).fonts(fonts);
             StandaloneHost host = new StandaloneHost(html, CANVAS_W, CANVAS_H, fonts)) {
            host.frame(0L, sw, true);
            return sw.pixmap().toStraightArgb();
        }
    }

    private static int inkWidth(int[] argb, int w, int h) {
        int minX = w, maxX = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = argb[y * w + x];
                if ((c & 0x00FFFFFF) != 0x00FFFFFF) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                }
            }
        }
        return maxX < minX ? 0 : maxX - minX + 1;
    }

    private static String sha256(int[] pixels) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[pixels.length * 4];
            for (int i = 0; i < pixels.length; i++) {
                int p = pixels[i];
                buf[i * 4] = (byte) (p >>> 24);
                buf[i * 4 + 1] = (byte) (p >>> 16);
                buf[i * 4 + 2] = (byte) (p >>> 8);
                buf[i * 4 + 3] = (byte) p;
            }
            return HexFormat.of().formatHex(md.digest(buf)).substring(0, 16);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static BoxNode findBox(BoxNode root, HtmlNode target) {
        if (root == null) return null;
        if (root.node == target) return root;
        for (int i = 0; i < root.children.size(); i++) {
            BoxNode found = findBox(root.children.get(i), target);
            if (found != null) return found;
        }
        return null;
    }

    private static HtmlNode byId(HtmlNode node, String id) {
        if (node == null) return null;
        if (id.equals(node.getId())) return node;
        for (HtmlNode c : node.children()) {
            HtmlNode found = byId(c, id);
            if (found != null) return found;
        }
        return null;
    }

    private static Map<String, String> readGolden() throws IOException {
        try (InputStream in = ElementLanguageFontTest.class.getResourceAsStream(GOLDEN_RESOURCE)) {
            if (in == null) return null;
            Map<String, String> m = new LinkedHashMap<>();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.isBlank() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                m.put(line.substring(0, tab), line.substring(tab + 1).trim());
            }
            return m;
        }
    }

    // ---- 1. 画素のゴールデン（locl） ----

    @Test
    @DisplayName("locl 画素ゴールデン: lang=ja / zh-Hans / zh-Hant / ko / 空で同じ漢字が別字形になる")
    void loclGlyphPixelsMatchGoldenAcrossLanguages() throws IOException {
        SystemFonts cat = loclCatalog(Locale.ENGLISH);
        Map<String, String> actual = new LinkedHashMap<>();
        actual.put("ja", renderLangSpan("lang='ja'", Locale.ENGLISH, cat));
        actual.put("zh-Hans", renderLangSpan("lang='zh-Hans'", Locale.ENGLISH, cat));
        actual.put("zh-Hant", renderLangSpan("lang='zh-Hant'", Locale.ENGLISH, cat));
        actual.put("ko", renderLangSpan("lang='ko'", Locale.ENGLISH, cat));
        actual.put("empty", renderLangSpan("lang=''", Locale.ENGLISH, cat));

        assertEquals(5, new HashSet<>(actual.values()).size(), "5 言語の字形画素は互いに異なる: " + actual);

        if (Boolean.getBoolean("golden.update")) {
            StringBuilder sb = new StringBuilder("# ElementLanguageFontTest (BX-361H): lang-locl-test.ttf による OS 非依存の画素ハッシュ\n");
            actual.forEach((k, v) -> sb.append(k).append('\t').append(v).append('\n'));
            Files.createDirectories(GOLDEN_FILE.getParent());
            Files.writeString(GOLDEN_FILE, sb.toString(), StandardCharsets.UTF_8);
            return;
        }
        Map<String, String> golden = readGolden();
        assertNotNull(golden, "ゴールデンが無い。-Dgolden.update=true で作成する");
        assertEquals(golden, actual, "locl 画素ゴールデン不一致");
    }

    // ---- 1b. 総称ファミリと代替書体の言語切替 ----

    @Test
    @DisplayName("総称ファミリ sans-serif と代替書体が ja / zh-Hans / zh-Hant / ko で別書体を選ぶ")
    void genericAndFallbackFamiliesSwitchByLanguage() {
        SystemFonts cat = cjkFamilyCatalog(Locale.ENGLISH);
        Map<String, String> expected = Map.of(
                "ja", "Noto Sans JP",
                "zh-Hans", "Noto Sans SC",
                "zh-Hant", "Noto Sans TC",
                "ko", "Noto Sans KR");
        Set<String> hashes = new HashSet<>();
        for (var e : expected.entrySet()) {
            OutlineFontFace sans = (OutlineFontFace) cat.resolve("sans-serif", e.getKey());
            assertEquals(List.of(e.getValue()), sans.families(), "sans-serif lang=" + e.getKey());
            String html = "<!doctype html><html><body style='margin:0;padding:0;background:#fff'>"
                    + "<div lang='" + e.getKey() + "' style='font-family:Arial;font-size:60px;line-height:80px;color:#000'>漢</div>"
                    + "</body></html>";
            int[] px = renderHost(html, cat);
            hashes.add(sha256(px));
        }
        assertEquals(4, hashes.size(), "代替書体でも ja / zh-Hans / zh-Hant / ko の画素が異なる");

        SystemFonts jpHost = cjkFamilyCatalog(Locale.JAPAN);
        assertEquals(List.of("Noto Sans SC"), ((OutlineFontFace) jpHost.resolve("sans-serif", "zh-Hans")).families(),
                "日本語ホスト上でも lang=\"zh-Hans\" は Noto Sans SC へ切り替える");
        assertEquals(List.of("Noto Sans JP"), ((OutlineFontFace) jpHost.resolve("sans-serif", "en")).families(),
                "非 CJK（en）はホスト既定の書字圏（Chrome の Zyyy）を保つ");
        assertEquals(List.of("Noto Sans JP"), ((OutlineFontFace) jpHost.resolve("sans-serif", "")).families(),
                "lang=\"\" の総称ファミリはホスト既定の書字圏（Chrome の Zyyy）を保つ");
        assertEquals(60f, loclCatalog(Locale.JAPAN).resolve("LangLocl Test", "").advance("漢", new FontStyle(100f, false, false, 0f)), 1e-3,
                "lang=\"\" は OpenType locl のホスト既定（JAN）を打ち消して dflt になる");

        OutlineFontFace unknown = (OutlineFontFace) cjkFamilyCatalog(Locale.ENGLISH).resolve("sans-serif", "");
        assertEquals(List.of("Arial"), unknown.families(), "英語ホスト上で lang=\"\" は Arial を使う");
    }

    @Test
    @DisplayName("言語つきの解決は答えを覚え、同じ言語区分の言語は同じ書体を分け合う（描くたびに札を解かない）")
    void languageAnswersAreRememberedAndShareFacesAcrossTagsOfOneScript() {
        SystemFonts cat = cjkFamilyCatalog(Locale.ENGLISH);
        FontFace ja = cat.resolve("sans-serif", "ja");
        assertSame(ja, cat.resolve("sans-serif", "ja"), "同じ (ファミリ, 言語) は同じ答え");
        assertSame(ja, cat.resolve("sans-serif", "ja-JP"), "同じ言語区分と OpenType の札の言語は同じ書体を分け合う");
        assertSame(cat.resolve("sans-serif"), cat.resolve("sans-serif", "en"), "既定の地域設定と同じ区分の言語は言語なしと同じ書体");
        assertNotSame(ja, cat.resolve("sans-serif", "ko"), "違う言語区分は別の書体");
    }

    // ---- 2. 継承・xml:lang・空・既定・:lang()・HTMLElement#getLang・font-language-override ----

    @Test
    @DisplayName("lang と xml:lang の継承・打ち消し・優先順位・ホスト既定・:lang()・非 CSS 露出")
    void languageInheritancePrecedenceAndNonCssExposure() {
        assertNull(PropertyRegistry.get("lang"), "lang は CSS プロパティにしない（決定 CH）");

        String html = "<!doctype html><html><head><style>"
                + ":lang(ja) { color: #111111; }"
                + ":lang(zh-Hans) { color: #222222; }"
                + ":lang(ko) { color: #333333; }"
                + ":lang(en) { color: #444444; }"
                + "li::marker { color: #555555; }"
                + ".fl::first-line { color: #666666; }"
                + ".flet::first-letter { color: #777777; }"
                + ".bf::before { content: '漢'; }"
                + "</style></head><body style='margin:0'>"
                + "<div id='ja' lang='ja'>"
                + "  <span id='child'>漢</span>"
                + "  <span id='bf' class='bf'></span>"
                + "  <span id='empty' lang=''><span id='emptyChild'>漢</span></span>"
                + "  <span id='ws' lang='   '>漢</span>"
                + "  <span id='both' lang='ko' xml:lang='zh-Hans'>漢</span>"
                + "  <span id='emptyOverridesXml' lang='' xml:lang='ja'>漢</span>"
                + "  <span id='xmlOnly' xml:lang='zh-Hans'><span id='xmlChild'>漢</span></span>"
                + "  <ul><li id='li'>漢</li></ul>"
                + "  <p id='fl' class='fl'>漢</p>"
                + "  <p id='flet' class='flet'>漢</p>"
                + "</div>"
                + "<div id='inheritHost'>漢</div>"
                + "</body></html>";

        try (View view = BulixEngine.html(html).size(300, 300).systemFonts(false).font("LangLocl Test", loclBytes()).build()) {
            view.frame(0, true);
            var win = view.window();
            var doc = win.getDocument();
            assertEquals("ja", ((HTMLElement) doc.getElementById("ja")).getLang());
            assertEquals("", ((HTMLElement) doc.getElementById("child")).getLang(), "getLang は自身の属性を映す");
            assertEquals("", win.getComputedStyle(doc.getElementById("ja")).getPropertyValue("lang"), "getComputedStyle に lang は無い");

            assertTrue(doc.getElementById("child").matches(":lang(ja)"));
            assertFalse(doc.getElementById("empty").matches(":lang(ja)"));
            assertFalse(doc.getElementById("emptyChild").matches(":lang(ja)"));
            assertTrue(doc.getElementById("both").matches(":lang(ko)"));
            assertFalse(doc.getElementById("emptyOverridesXml").matches(":lang(ja)"));
            assertTrue(doc.getElementById("xmlChild").matches(":lang(zh-Hans)"));
        }

        // 内部スタイル inherited.language の継承確認
        Document doc = DocumentLoader.parseDocument(html, "", 300, 300);
        InteractionState state = new InteractionState();
        FrameRender.document(doc, 300, 300, Map.of(), new ScrollState(), loclCatalog(Locale.JAPAN), state).scene();
        assertEquals("ja", state.computedStyleOf(byId(doc.root, "child")).typed().inherited.language);
        assertEquals("", state.computedStyleOf(byId(doc.root, "empty")).typed().inherited.language);
        assertEquals("", state.computedStyleOf(byId(doc.root, "emptyChild")).typed().inherited.language);
        assertEquals("", state.computedStyleOf(byId(doc.root, "ws")).typed().inherited.language);
        assertEquals("ko", state.computedStyleOf(byId(doc.root, "both")).typed().inherited.language);
        assertEquals("", state.computedStyleOf(byId(doc.root, "emptyOverridesXml")).typed().inherited.language);
        assertEquals("zh-hans", state.computedStyleOf(byId(doc.root, "xmlOnly")).typed().inherited.language);
        assertEquals("zh-hans", state.computedStyleOf(byId(doc.root, "xmlChild")).typed().inherited.language);
        assertNull(state.computedStyleOf(byId(doc.root, "inheritHost")).typed().inherited.language,
                "未指定は null でホスト地域設定に委ねる");

        // ::before / ::marker / ::first-line / ::first-letter が親の language を継ぐ
        StyleSource src = new StyleSource(doc.sheet, state, Map.of(), 300, 300, loclCatalog(Locale.JAPAN));
        var boxRoot = new io.github.bulixengine.core.l2_document.box.BoxTreeCompiler(src).compile(doc.root, null);
        BoxNode bfBox = findBox(boxRoot, byId(doc.root, "bf"));
        assertEquals("ja", bfBox.pseudoChild(BoxNode.Pseudo.BEFORE).style.inherited.language, "::before 継承");
        BoxNode liBox = findBox(boxRoot, byId(doc.root, "li"));
        assertEquals("ja", liBox.marker().style.inherited.language, "::marker 継承");
        BoxNode flBox = findBox(boxRoot, byId(doc.root, "fl"));
        assertEquals("ja", flBox.firstLine().inherited.language, "::first-line 継承");
        BoxNode fletBox = findBox(boxRoot, byId(doc.root, "flet"));
        assertEquals("ja", fletBox.firstLetter().inherited.language, "::first-letter 継承");

        // 文書の既定 = ホストの地域設定
        assertEquals(70f, loclCatalog(Locale.JAPAN).resolve("LangLocl Test", null).advance("漢", new FontStyle(100f, false, false, 0f)), 1e-3);
        assertEquals(90f, loclCatalog(Locale.SIMPLIFIED_CHINESE).resolve("LangLocl Test", null).advance("漢", new FontStyle(100f, false, false, 0f)), 1e-3);
        assertEquals(50f, loclCatalog(Locale.KOREA).resolve("LangLocl Test", null).advance("漢", new FontStyle(100f, false, false, 0f)), 1e-3);
        assertEquals(60f, loclCatalog(Locale.ENGLISH).resolve("LangLocl Test", null).advance("漢", new FontStyle(100f, false, false, 0f)), 1e-3);

        // font-language-override が lang に勝つ
        FontFace jaFace = loclCatalog(Locale.ENGLISH).resolve("LangLocl Test", "ja");
        FontStyle overrideZhs = new FontStyle(100f, false, false, 0f, 400, true, 100f,
                FontFeatures.of(null, null, null, false, "\"ZHS\""));
        assertEquals(90f, jaFace.advance("漢", overrideZhs), 1e-3, "font-language-override が lang=ja に勝つ");
    }

    // ---- 3. 採寸と描画が同じ鍵で同じ書体を引く ----

    @Test
    @DisplayName("採寸・描画・ラスタ・縦書き・GlyphUnits(ch) が同じ (family, language) 鍵を使う")
    void layoutPaintRasterAndGlyphUnitsShareTheSameFontKey() {
        SystemFonts real = loclCatalog(Locale.ENGLISH);
        List<String> keys = new CopyOnWriteArrayList<>();
        FontResolver spy = new FontResolver() {
            @Override public FontFace resolve(String fontFamily) {
                keys.add(fontFamily + "|<no-arg>");
                return real.resolve(fontFamily);
            }
            @Override public FontFace resolve(String fontFamily, String language) {
                keys.add(fontFamily + "|" + language);
                return real.resolve(fontFamily, language);
            }
        };

        // 採寸幅と描画字形の幅が一致（lang ごとの送り幅 70 / 90 / 80 / 50 / 60）
        Map<String, Float> expectedWidth = new LinkedHashMap<>();
        expectedWidth.put("ja", 70f);
        expectedWidth.put("zh-hans", 90f);
        expectedWidth.put("zh-hant", 80f);
        expectedWidth.put("ko", 50f);
        expectedWidth.put("", 60f);

        StringBuilder body = new StringBuilder();
        for (String lang : expectedWidth.keySet()) {
            String id = lang.isEmpty() ? "empty" : lang;
            body.append("<span id='").append(id).append("' lang='").append(lang)
                    .append("' style=\"display:inline-block;font-family:'LangLocl Test';font-size:100px;line-height:100px\">漢</span>");
        }
        body.append("<span id='vert' lang='zh-Hans' style=\"writing-mode:vertical-rl;font-family:'LangLocl Test';font-size:40px\">漢</span>");
        String html = "<!doctype html><html><body style='margin:0;padding:0;background:#fff'>" + body + "</body></html>";

        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(600, 200, 1f).clearColor(0xFFFFFFFF).fonts(spy);
             StandaloneHost host = new StandaloneHost(html, 600, 200, spy)) {
            host.frame(0L, sw, true);
            var doc = host.document();
            for (var e : expectedWidth.entrySet()) {
                String id = e.getKey().isEmpty() ? "empty" : e.getKey();
                var rect = doc.getElementById(id).getBoundingClientRect();
                assertEquals(e.getValue(), rect.getWidth(), 0.01, "採寸幅 lang=" + e.getKey());
            }
        }
        assertTrue(keys.contains("'LangLocl Test'|ja"), "ja キーが使われる: " + keys);
        assertTrue(keys.contains("'LangLocl Test'|zh-hans"), "zh-hans キーが使われる: " + keys);
        assertTrue(keys.contains("'LangLocl Test'|zh-hant"), "zh-hant キーが使われる: " + keys);
        assertTrue(keys.contains("'LangLocl Test'|ko"), "ko キーが使われる: " + keys);
        assertTrue(keys.contains("'LangLocl Test'|"), "空言語キーが使われる: " + keys);
        assertFalse(keys.stream().anyMatch(k -> k.endsWith("|<no-arg>")), "引数なしの resolve へ落ちない: " + keys);

        // 個別描画の墨幅が言語ごとに異なり、採寸幅の順 (ko < empty < ja < zh-hant < zh-hans) と一致する
        int wJa = inkWidth(renderLangPixels("ja", real), CANVAS_W, CANVAS_H);
        int wZhs = inkWidth(renderLangPixels("zh-Hans", real), CANVAS_W, CANVAS_H);
        int wZht = inkWidth(renderLangPixels("zh-Hant", real), CANVAS_W, CANVAS_H);
        int wKo = inkWidth(renderLangPixels("ko", real), CANVAS_W, CANVAS_H);
        assertTrue(wJa < wZht && wZht < wZhs, "墨幅: ja=" + wJa + " zht=" + wZht + " zhs=" + wZhs);
        assertNotEquals(wJa, wKo);

        // GlyphUnits (ch 単位) が要素の言語で書体を引く
        List<String> chKeys = new ArrayList<>();
        SystemFonts cjk = cjkFamilyCatalog(Locale.ENGLISH);
        FontResolver chSpy = new FontResolver() {
            @Override public FontFace resolve(String fontFamily) { return cjk.resolve(fontFamily); }
            @Override public FontFace resolve(String fontFamily, String language) {
                chKeys.add(fontFamily + "|" + language);
                return cjk.resolve(fontFamily, language);
            }
        };
        String chHtml = "<!doctype html><html><body style='margin:0'>"
                + "<div id='ja' lang='ja' style='font-family:sans-serif;font-size:100px;width:2ch'>x</div>"
                + "<div id='sc' lang='zh-Hans' style='font-family:sans-serif;font-size:100px;width:2ch'>x</div>"
                + "</body></html>";
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(400, 100, 1f).clearColor(0xFFFFFFFF).fonts(chSpy);
             StandaloneHost host = new StandaloneHost(chHtml, 400, 100, chSpy)) {
            host.frame(0L, sw, true);
            assertEquals(92.0, host.document().getElementById("ja").getBoundingClientRect().getWidth(), 0.1, "JP 0=460 -> 2ch=92");
            assertEquals(104.0, host.document().getElementById("sc").getBoundingClientRect().getWidth(), 0.1, "SC 0=520 -> 2ch=104");
        }
        assertTrue(chKeys.contains("sans-serif|ja"), chKeys.toString());
        assertTrue(chKeys.contains("sans-serif|zh-hans"), chKeys.toString());
    }

    private static int[] renderLangPixels(String lang, SystemFonts cat) {
        String html = "<!doctype html><html><body style='margin:0;padding:0;background:#fff'>"
                + "<div lang='" + lang + "' style=\"font-family:'LangLocl Test';font-size:60px;line-height:80px;color:#000\">漢</div>"
                + "</body></html>";
        return renderHost(html, cat);
    }

    // ---- 3b. SharedStyleKey が言語を区別する ----

    @Test
    @DisplayName("同じ親・同じ規則の兄弟でも lang が違えばスタイルを誤共有しない")
    void siblingsWithDifferentLanguagesDoNotShareStyle() {
        String html = "<!doctype html><html><body style='margin:0'>"
                + "<span id='a' lang='ja' style=\"display:inline-block;font-family:'LangLocl Test';font-size:100px\">漢</span>"
                + "<span id='b' lang='zh-Hans' style=\"display:inline-block;font-family:'LangLocl Test';font-size:100px\">漢</span>"
                + "</body></html>";
        try (View view = BulixEngine.html(html).size(300, 100).systemFonts(false).font("LangLocl Test", loclBytes()).build()) {
            view.frame(0, true);
            var doc = view.window().getDocument();
            assertEquals(70.0, doc.getElementById("a").getBoundingClientRect().getWidth(), 0.01);
            assertEquals(90.0, doc.getElementById("b").getBoundingClientRect().getWidth(), 0.01);
        }
    }

    // ---- 4. 動的変更と増分＝一から組んだ結果の一致 ----

    @Test
    @DisplayName("lang / xml:lang の変更で再スタイル・再採寸され、増分結果が一から組んだ結果と一致する")
    void dynamicLanguageChangesMatchFreshBuild() {
        SystemFonts cat = loclCatalog(Locale.ENGLISH);
        String html = "<!doctype html><html><head><style>"
                + ":lang(ja) { color: #ff0000; }"
                + ":lang(zh-Hans) { color: #00aa00; }"
                + ":lang(ko) { color: #0000ff; }"
                + "</style></head><body style='margin:0;padding:0;background:#fff'>"
                + "<div id='root' xml:lang='en' style=\"font-family:'LangLocl Test';font-size:50px;line-height:60px\">"
                + "  <span id='child' style='display:inline-block'>漢</span>"
                + "  <span id='own' lang='ko' style='display:inline-block'>漢</span>"
                + "</div></body></html>";

        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(240, 100, 1f).clearColor(0xFFFFFFFF).fonts(cat);
             StandaloneHost host = new StandaloneHost(html, 240, 100, cat)) {
            host.frame(0L, sw, true);
            var doc = host.document();
            HTMLElement root = (HTMLElement) doc.getElementById("root");
            HTMLElement child = (HTMLElement) doc.getElementById("child");
            HTMLElement own = (HTMLElement) doc.getElementById("own");

            assertEquals(30.0, child.getBoundingClientRect().getWidth(), 0.01);
            assertEquals(25.0, own.getBoundingClientRect().getWidth(), 0.01);

            // 1. xml:lang を en -> ja（:lang(ja) 無効化も検証）
            root.setAttribute("xml:lang", "ja");
            host.frame(16L, sw, false);
            assertEquals("rgb(255, 0, 0)", doc.getDefaultView().getComputedStyle(child).getPropertyValue("color"));
            assertEquals(35.0, child.getBoundingClientRect().getWidth(), 0.01, "ja: 700/1000*50=35");
            assertEquals(25.0, own.getBoundingClientRect().getWidth(), 0.01, "own の lang=ko は上書きされない");
            assertMatchesFresh(doc.getDocumentElement().getOuterHTML(), sw.pixmap().toStraightArgb(), cat, child.getBoundingClientRect().getWidth(),
                    own.getBoundingClientRect().getWidth(), "rgb(255, 0, 0)");

            // 2. setLang("zh-Hans") は xml:lang="ja" に勝つ
            root.setLang("zh-Hans");
            host.frame(32L, sw, false);
            assertEquals("rgb(0, 170, 0)", doc.getDefaultView().getComputedStyle(child).getPropertyValue("color"));
            assertEquals(45.0, child.getBoundingClientRect().getWidth(), 0.01, "zh-Hans: 900/1000*50=45");
            assertEquals(25.0, own.getBoundingClientRect().getWidth(), 0.01);
            assertMatchesFresh(doc.getDocumentElement().getOuterHTML(), sw.pixmap().toStraightArgb(), cat, 45.0, 25.0, "rgb(0, 170, 0)");

            // 3. lang="" は不明（xml:lang="ja" を打ち消す）
            root.setLang("");
            host.frame(48L, sw, false);
            assertEquals(30.0, child.getBoundingClientRect().getWidth(), 0.01);
            assertMatchesFresh(doc.getDocumentElement().getOuterHTML(), sw.pixmap().toStraightArgb(), cat, 30.0, 25.0,
                    doc.getDefaultView().getComputedStyle(child).getPropertyValue("color"));

            // 4. removeAttribute("lang") で xml:lang="ja" に戻る
            root.removeAttribute("lang");
            host.frame(64L, sw, false);
            assertEquals("rgb(255, 0, 0)", doc.getDefaultView().getComputedStyle(child).getPropertyValue("color"));
            assertEquals(35.0, child.getBoundingClientRect().getWidth(), 0.01);
            assertMatchesFresh(doc.getDocumentElement().getOuterHTML(), sw.pixmap().toStraightArgb(), cat, 35.0, 25.0, "rgb(255, 0, 0)");
        }
    }

    private static void assertMatchesFresh(String outerHtml, int[] incrementalPixels, SystemFonts cat,
                                           double expectedChildW, double expectedOwnW, String expectedColor) {
        String fullHtml = "<!doctype html>" + outerHtml;
        try (SoftwareRenderBackend freshSw = new SoftwareRenderBackend(240, 100, 1f).clearColor(0xFFFFFFFF).fonts(cat);
             StandaloneHost fresh = new StandaloneHost(fullHtml, 240, 100, cat)) {
            fresh.frame(0L, freshSw, true);
            var doc = fresh.document();
            assertEquals(expectedChildW, doc.getElementById("child").getBoundingClientRect().getWidth(), 0.01);
            assertEquals(expectedOwnW, doc.getElementById("own").getBoundingClientRect().getWidth(), 0.01);
            assertEquals(expectedColor, doc.getDefaultView().getComputedStyle(doc.getElementById("child")).getPropertyValue("color"));
            assertArrayEquals(freshSw.pixmap().toStraightArgb(), incrementalPixels, "増分描画と一から組んだ描画の画素が一致");
        }
    }

    // ---- 小型 TTF 生成（言語別ファミリ試験用。Apache-2.0） ----

    private static byte[] buildMinimalTtf(String family, String ps, int hanW, int zeroW, boolean hasHan, int x0, int x1, boolean tall) {
        List<byte[]> glyphs = new ArrayList<>();
        glyphs.add(simpleRect(40, 0, 360, 700)); // 0 .notdef
        glyphs.add(new byte[0]); // 1 space
        glyphs.add(simpleRect(30, 0, Math.max(80, zeroW - 30), 700)); // 2 '0'
        int[] widths;
        int[] starts;
        int[] ends;
        int[] deltas;
        if (hasHan) {
            glyphs.add(tall ? simpleRect(x0, 0, x1, 750) : simpleRect(x0, 150, x1, 550)); // 3 '漢'
            widths = new int[]{500, 300, zeroW, hanW};
            starts = new int[]{0x0020, 0x0030, 0x6F22, 0xFFFF};
            ends = new int[]{0x0020, 0x0030, 0x6F22, 0xFFFF};
            deltas = new int[]{1 - 0x0020, 2 - 0x0030, 3 - 0x6F22, 1};
        } else {
            widths = new int[]{500, 300, zeroW};
            starts = new int[]{0x0020, 0x0030, 0xFFFF};
            ends = new int[]{0x0020, 0x0030, 0xFFFF};
            deltas = new int[]{1 - 0x0020, 2 - 0x0030, 1};
        }
        ByteArrayOutputStream glyf = new ByteArrayOutputStream();
        ByteArrayOutputStream loca = new ByteArrayOutputStream();
        for (byte[] g : glyphs) {
            u16(loca, glyf.size() / 2);
            glyf.writeBytes(g);
        }
        u16(loca, glyf.size() / 2);

        ByteArrayOutputStream hmtx = new ByteArrayOutputStream();
        for (int w : widths) { u16(hmtx, w); s16(hmtx, 20); }

        ByteArrayOutputStream head = new ByteArrayOutputStream();
        u32(head, 0x00010000); u32(head, 0x00010000); u32(head, 0); u32(head, 0x5F0F3CF5);
        u16(head, 0x000B); u16(head, 1000);
        for (int i = 0; i < 4; i++) u32(head, 0);
        s16(head, 20); s16(head, -200); s16(head, 860); s16(head, 750);
        u16(head, 0); u16(head, 8); s16(head, 2); s16(head, 0); s16(head, 0);

        ByteArrayOutputStream hhea = new ByteArrayOutputStream();
        u32(hhea, 0x00010000); s16(hhea, 800); s16(hhea, -200); s16(hhea, 0);
        u16(hhea, 900); s16(hhea, 20); s16(hhea, 20); s16(hhea, 860);
        s16(hhea, 1); s16(hhea, 0); s16(hhea, 0);
        for (int i = 0; i < 5; i++) s16(hhea, 0);
        u16(hhea, widths.length);

        ByteArrayOutputStream maxp = new ByteArrayOutputStream();
        u32(maxp, 0x00010000); u16(maxp, glyphs.size());
        u16(maxp, 8); u16(maxp, 1);
        for (int i = 0; i < 11; i++) u16(maxp, 0);

        ByteArrayOutputStream post = new ByteArrayOutputStream();
        u32(post, 0x00030000); u32(post, 0); s16(post, -100); s16(post, 50);
        for (int i = 0; i < 5; i++) u32(post, 0);

        ByteArrayOutputStream os2 = new ByteArrayOutputStream();
        u16(os2, 1); s16(os2, 600); u16(os2, 400); u16(os2, 5); u16(os2, 0);
        for (int i = 0; i < 10; i++) s16(os2, 0);
        s16(os2, 0); for (int i = 0; i < 10; i++) os2.write(0);
        u32(os2, 1); u32(os2, 0); u32(os2, 0); u32(os2, 0);
        tag(os2, "BLIX"); u16(os2, 0x0040); u16(os2, 0x0020); u16(os2, hasHan ? 0x6F22 : 0x0030);
        s16(os2, 800); s16(os2, -200); s16(os2, 0); u16(os2, 800); u16(os2, 200);
        u32(os2, 0); u32(os2, 0);

        Map<String, byte[]> tables = new TreeMap<>();
        tables.put("OS/2", os2.toByteArray());
        tables.put("cmap", buildCmap(starts, ends, deltas));
        tables.put("glyf", glyf.toByteArray());
        tables.put("head", head.toByteArray());
        tables.put("hhea", hhea.toByteArray());
        tables.put("hmtx", hmtx.toByteArray());
        tables.put("loca", loca.toByteArray());
        tables.put("maxp", maxp.toByteArray());
        tables.put("name", buildName(family, ps));
        tables.put("post", post.toByteArray());

        int n = tables.size();
        int maxPow2 = Integer.highestOneBit(n);
        int off = 12 + n * 16;
        Map<String, Integer> offs = new LinkedHashMap<>();
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (var e : tables.entrySet()) {
            offs.put(e.getKey(), off + data.size());
            data.writeBytes(e.getValue());
            while ((data.size() & 3) != 0) data.write(0);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        u32(out, 0x00010000); u16(out, n); u16(out, maxPow2 * 16);
        u16(out, Integer.numberOfTrailingZeros(maxPow2)); u16(out, n * 16 - maxPow2 * 16);
        for (var e : tables.entrySet()) {
            tag(out, e.getKey()); u32(out, checksum(e.getValue())); u32(out, offs.get(e.getKey())); u32(out, e.getValue().length);
        }
        out.writeBytes(data.toByteArray());
        byte[] bytes = out.toByteArray();
        long adj = (0xB1B0AFBAL - checksum(bytes)) & 0xFFFFFFFFL;
        int ho = offs.get("head") + 8;
        bytes[ho] = (byte) (adj >>> 24); bytes[ho + 1] = (byte) (adj >>> 16);
        bytes[ho + 2] = (byte) (adj >>> 8); bytes[ho + 3] = (byte) adj;
        return bytes;
    }

    private static byte[] simpleRect(int x0, int y0, int x1, int y1) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        s16(b, 1); s16(b, x0); s16(b, y0); s16(b, x1); s16(b, y1);
        u16(b, 3); u16(b, 0);
        for (int i = 0; i < 4; i++) b.write(1);
        int[][] pts = {{x0, y0}, {x0, y1}, {x1, y1}, {x1, y0}};
        int px = 0; for (int[] p : pts) { s16(b, p[0] - px); px = p[0]; }
        int py = 0; for (int[] p : pts) { s16(b, p[1] - py); py = p[1]; }
        if ((b.size() & 1) != 0) b.write(0);
        return b.toByteArray();
    }

    private static byte[] buildCmap(int[] starts, int[] ends, int[] deltas) {
        int seg = starts.length;
        int p2 = Integer.highestOneBit(seg);
        ByteArrayOutputStream sub = new ByteArrayOutputStream();
        u16(sub, 4); u16(sub, 16 + seg * 8); u16(sub, 0);
        u16(sub, seg * 2); u16(sub, p2 * 2); u16(sub, Integer.numberOfTrailingZeros(p2)); u16(sub, seg * 2 - p2 * 2);
        for (int e : ends) u16(sub, e);
        u16(sub, 0);
        for (int s : starts) u16(sub, s);
        for (int d : deltas) s16(sub, d);
        for (int i = 0; i < seg; i++) u16(sub, 0);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        u16(b, 0); u16(b, 1); u16(b, 3); u16(b, 1); u32(b, 12);
        b.writeBytes(sub.toByteArray());
        return b.toByteArray();
    }

    private static byte[] buildName(String family, String ps) {
        String[] strs = {family, "Regular", family, family, ps};
        int[] ids = {1, 2, 3, 4, 6};
        ByteArrayOutputStream st = new ByteArrayOutputStream();
        int[] offs = new int[ids.length], lens = new int[ids.length];
        for (int i = 0; i < ids.length; i++) {
            byte[] u = strs[i].getBytes(StandardCharsets.UTF_16BE);
            offs[i] = st.size(); lens[i] = u.length; st.writeBytes(u);
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        u16(b, 0); u16(b, ids.length); u16(b, 6 + ids.length * 12);
        for (int i = 0; i < ids.length; i++) {
            u16(b, 3); u16(b, 1); u16(b, 0x0409); u16(b, ids[i]); u16(b, lens[i]); u16(b, offs[i]);
        }
        b.writeBytes(st.toByteArray());
        return b.toByteArray();
    }

    private static void u16(ByteArrayOutputStream b, int v) { b.write((v >>> 8) & 0xFF); b.write(v & 0xFF); }
    private static void s16(ByteArrayOutputStream b, int v) { u16(b, v); }
    private static void u32(ByteArrayOutputStream b, long v) {
        b.write((int) ((v >>> 24) & 0xFF)); b.write((int) ((v >>> 16) & 0xFF));
        b.write((int) ((v >>> 8) & 0xFF)); b.write((int) (v & 0xFF));
    }
    private static void tag(ByteArrayOutputStream b, String s) { for (int i = 0; i < 4; i++) b.write(s.charAt(i)); }
    private static long checksum(byte[] b) {
        long sum = 0;
        for (int i = 0; i < ((b.length + 3) & ~3); i += 4) {
            long v = ((i < b.length ? (b[i] & 0xFFL) : 0) << 24) | ((i + 1 < b.length ? (b[i + 1] & 0xFFL) : 0) << 16)
                    | ((i + 2 < b.length ? (b[i + 2] & 0xFFL) : 0) << 8) | (i + 3 < b.length ? (b[i + 3] & 0xFFL) : 0);
            sum = (sum + v) & 0xFFFFFFFFL;
        }
        return sum;
    }
}
