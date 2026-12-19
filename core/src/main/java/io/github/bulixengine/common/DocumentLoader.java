package io.github.bulixengine.common;

import io.github.bulixengine.core.css.CssParser;
import io.github.bulixengine.core.css.StyleSheet;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.parser.HtmlParser;
import io.github.bulixengine.core.dom.parser.MarkdownParser;
import io.github.bulixengine.core.dom.node.NodeType;
import org.jetbrains.annotations.ApiStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文書の読み込み（HTML/Markdown のパース・スタイルシート構築・外部CSS収集）。
 */
@ApiStatus.Internal
public class DocumentLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(DocumentLoader.class);

    private static final Pattern INCLUDE_PATTERN = Pattern.compile("(?is)<include\\b[^>]*\\bsrc=[\"']([^\"']+)[\"'][^>]*(?:/>|>\\s*</include>)");

    /**
     * innerHTML 相当のフラグメント解析（引数は HTML と文脈の要素のタグ）。
     * Markdown は文字列段階、カスタムタグはパース後の DOM 段階で展開する。
     */
    public static final BiFunction<String, String, HtmlNode> INNER_HTML_PARSER = (html, contextTag) -> {
        HtmlNode root = HtmlParser.parseFragment(MarkdownParser.processDocumentOrBlocks(html), contextTag);
        CustomTagExpander.expand(root);
        return root;
    };

    /**
     * 既定の資源の解決: ホストの代替の読み口（データパック → クライアント）の後に、{@code ns:path} をクラスパスの
     * {@code /assets/<ns>/<path>} から引く。テーマとホストの名前空間の解決はホストが代替の読み口で持つ（計画書 M6a-3）。
     */
    public static final Function<String, String> DEFAULT_RESOURCE_TEXT_RESOLVER = path -> {
        if (path == null) return "";
        String clean = path.trim();
        Function<String, String> dpFallback = io.github.bulixengine.core.EngineContext.current().host().datapackResourceFallback();
        if (dpFallback != null) {
            String fromDatapack = dpFallback.apply(clean);
            if (fromDatapack != null && !fromDatapack.isEmpty()) return fromDatapack;
        }

        Function<String, String> clFallback = io.github.bulixengine.core.EngineContext.current().host().clientResourceFallback();
        if (clFallback != null) {
            String fromClient = clFallback.apply(clean);
            if (fromClient != null && !fromClient.isEmpty()) return fromClient;
        }

        if (clean.contains(":")) {
            String[] sp = clean.split(":", 2);
            String namespace = sanitizeNamespace(sp[0]);
            String resourcePath = sanitizeResourcePath(sp[1]);
            if (namespace == null || resourcePath == null) {
                LOGGER.warn("不正なリソースパスを拒否しました: {}", clean);
                return "";
            }
            String fromClasspath = readClasspath("/assets/" + namespace + "/" + resourcePath);
            if (fromClasspath != null) return fromClasspath;
        }
        return "";
    };

    /** 有効な解決関数。文脈に差し込まれていればそれ、無ければ既定（{@link #DEFAULT_RESOURCE_TEXT_RESOLVER}）。 */
    public static Function<String, String> effectiveResourceTextResolver() {
        Function<String, String> r = io.github.bulixengine.core.EngineContext.current().host().resourceTextResolver();
        return r != null ? r : DEFAULT_RESOURCE_TEXT_RESOLVER;
    }

    private static final Pattern SAFE_NAMESPACE = Pattern.compile("[a-z0-9_.-]{1,64}");
    private static final Pattern SAFE_RESOURCE_PATH = Pattern.compile("[a-zA-Z0-9_./-]{1,256}");

    public static String sanitizeNamespace(String raw) {
        if (raw == null) return null;
        String value = raw.trim().toLowerCase();
        return SAFE_NAMESPACE.matcher(value).matches() ? value : null;
    }

    public static String sanitizeResourcePath(String raw) {
        if (raw == null) return null;
        String value = raw.trim().replace('\\', '/');
        while (value.startsWith("/")) value = value.substring(1);
        if (value.isEmpty() || !SAFE_RESOURCE_PATH.matcher(value).matches()) return null;
        for (String segment : value.split("/")) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) return null;
        }
        return value;
    }

    public static String readClasspath(String absolutePath) {
        try (InputStream is = DocumentLoader.class.getResourceAsStream(absolutePath)) {
            if (is != null) return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("リソースの読み込みに失敗しました: {} ({})", absolutePath, e.getMessage());
        }
        return null;
    }

    public static String userAgentCss() {
        return CssResources.load(CssResources.USER_AGENT);
    }

    /**
     * SPI（{@link io.github.bulixengine.core.dom.node.HostElementProvider#styleSheet}）が宣言したホストの要素の既定のスタイル。
     * 起動後は変わらない。カスケードの利用者の層に置く（計画書 M6a-3）。
     */
    private static final String HOST_CSS = loadHostCss();

    private static String loadHostCss() {
        StringBuilder css = new StringBuilder();
        for (var p : java.util.ServiceLoader.load(io.github.bulixengine.core.dom.node.HostElementProvider.class,
                io.github.bulixengine.core.dom.node.HostElementProvider.class.getClassLoader())) {
            String sheet = p.styleSheet();
            if (sheet != null && !sheet.isBlank()) css.append(sheet).append('\n');
        }
        return css.toString();
    }

    /** 利用者の層の CSS: ホストの要素の既定のスタイル（SPI）の後ろに、呼び手が渡した利用者の CSS を重ねる。 */
    static String userCss(String extra) {
        if (extra == null || extra.isEmpty()) return HOST_CSS;
        return HOST_CSS.isEmpty() ? extra : HOST_CSS + extra;
    }

    public static StyleSheet buildStyleSheet(String authorCss, int rootW) {
        return buildStyleSheet(authorCss, rootW, 0);
    }

    public static StyleSheet buildStyleSheet(String authorCss, int rootW, int rootH) {
        return buildStyleSheet(null, authorCss, rootW, rootH);
    }


    private static final int SHEET_TEMPLATE_MAX = 16;

    private record SheetKey(String userAgent, String user, String author, int rootW, int rootH) {}

    private static final java.util.LinkedHashMap<SheetKey, StyleSheet> SHEET_TEMPLATES =
            new java.util.LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<SheetKey, StyleSheet> eldest) {
                    return size() > SHEET_TEMPLATE_MAX;
                }
            };

    /**
     * 解析に副作用や外部の読み込みがあり、解析を飛ばせない CSS か。{@code @font-face} は解析がフォントの登録フックを呼び、
     * {@code @import} は資源の読み込み（内容が変わり得る）を伴う。
     */
    private static boolean uncacheableCss(String css) {
        if (css == null || css.isEmpty()) return false;
        for (int i = css.indexOf('@'); i >= 0; i = css.indexOf('@', i + 1)) {
            if (css.regionMatches(true, i, "@font-face", 0, 10) || css.regionMatches(true, i, "@import", 0, 7)) return true;
        }
        return false;
    }

    /** {@code userCss} はホストの要素の既定のスタイル（SPI）の後ろに重ねる利用者の層の CSS（無ければ null）。 */
    public static StyleSheet buildStyleSheet(String userCss, String authorCss, int rootW, int rootH) {
        userCss = userCss(userCss);
        String ua = userAgentCss();
        if (uncacheableCss(ua) || uncacheableCss(userCss) || uncacheableCss(authorCss)) {
            return parseStyleSheet(userCss, authorCss, rootW, rootH);
        }
        SheetKey key = new SheetKey(ua, userCss == null ? "" : userCss, authorCss == null ? "" : authorCss, rootW, rootH);
        StyleSheet template;
        synchronized (SHEET_TEMPLATES) {
            template = SHEET_TEMPLATES.get(key);
        }
        if (template == null) {
            StyleSheet built = parseStyleSheet(userCss, authorCss, rootW, rootH);
            // 呼び出し側が書き換えても雛形が変わらないよう、雛形は別の写しにする
            template = built.copy();
            synchronized (SHEET_TEMPLATES) {
                SHEET_TEMPLATES.put(key, template);
            }
            return built;
        }
        return template.copy();
    }

    /** 雛形を捨てる（テストの比較の基準用: 次の {@link #buildStyleSheet} は解析し直した結果そのものを返す）。 */
    static void clearSheetTemplates() {
        synchronized (SHEET_TEMPLATES) {
            SHEET_TEMPLATES.clear();
        }
    }

    /** 雛形を使わずに解析する（{@link #buildStyleSheet} の比較の基準。{@code userCss} はホストの既定を重ねた後の利用者の層）。 */
    static StyleSheet parseStyleSheet(String userCss, String authorCss, int rootW, int rootH) {
        CssParser.MediaEnvironment media =
                CssParser.MediaEnvironment.of(rootW, rootH)
                        .withImportResolver(effectiveResourceTextResolver());
        StyleSheet.CascadeOrigin userAgent =
                StyleSheet.CascadeOrigin.USER_AGENT;
        StyleSheet sheet = CssParser.parse(userAgentCss(), media, userAgent);

        if (userCss != null && !userCss.isEmpty()) {
            sheet.merge(CssParser.parse(userCss, media, StyleSheet.CascadeOrigin.USER));
        }
        if (authorCss != null && !authorCss.isEmpty()) {
            sheet.merge(CssParser.parse(authorCss, media, StyleSheet.CascadeOrigin.AUTHOR));
        }

        sheet.updateMediaEnvironment(media);
        sheet.sortCascade();
        return sheet;
    }

    public static String resolveIncludes(String html, int depth) {
        if (html == null || depth > 5 || !html.contains("<include")) return html;
        Matcher incM = INCLUDE_PATTERN.matcher(html);
        StringBuilder sb = new StringBuilder();
        boolean found = false;
        while (incM.find()) {
            found = true;
            String src = incM.group(1);
            Function<String, String> res = effectiveResourceTextResolver();
            String loaded = res != null ? res.apply(src) : "";
            if (loaded != null && src.toLowerCase().endsWith(".md")) {
                loaded = MarkdownParser.toHtml(loaded);
            }
            incM.appendReplacement(sb, Matcher.quoteReplacement(loaded != null ? loaded : ""));
        }
        incM.appendTail(sb);
        return found ? resolveIncludes(sb.toString(), depth + 1) : html;
    }

    public static Document parseDocument(String html, String externalCss, int rootW, int rootH) {
        HtmlParser.DocumentParse parse = startDocument(html);
        while (parse.nextScript() != null) { } // スクリプトを動かさない解析
        return finishDocument(parse.root(), externalCss, rootW, rootH);
    }

    /**
     * 文書の解析を始める（取り込みと Markdown の前処理の後。{@code script} の終わりごとに止めながら進める。M6f-3C）。組み終えた木（または
     * スクリプトの前までの木）は {@link #finishDocument} でシートと組みにする。
     */
    public static HtmlParser.DocumentParse startDocument(String html) {
        if (html != null) {
            html = resolveIncludes(html, 0);
            html = MarkdownParser.processDocumentOrBlocks(html);
            // 長さでの黙った切り捨ては行わない（タグ途中で切れて欠落する）。上限は ParseLimits（トークン数・深さ）に一本化する。
        }
        return HtmlParser.startDocument(html == null ? "" : html);
    }

    /**
     * 組んだ木（スクリプトで止めた途中の木でもよい）の独自タグを展開し、節の番号を確定し、その時点の {@code <style>}・{@code <link>} から
     * シートを作る。
     */
    public static Document finishDocument(HtmlNode htmlRoot, String externalCss, int rootW, int rootH) {
        CustomTagExpander.expand(htmlRoot);
        if (htmlRoot instanceof io.github.bulixengine.core.dom.node.HtmlDocument) htmlRoot.sealNodeIds(); // 展開後の木で番号を確定する

        StringBuilder combinedCss = new StringBuilder();
        if (externalCss != null && !externalCss.isEmpty()) {
            combinedCss.append(externalCss).append("\n");
        }
        collectStyleSheets(htmlRoot, combinedCss);

        String authorCss = combinedCss.toString();
        StyleSheet sheet = buildStyleSheet(authorCss, rootW, rootH);
        return new Document(htmlRoot, sheet, authorCss);
    }

    public static void collectStyleSheets(HtmlNode node, StringBuilder css) {
        for (HtmlNode child : node.children()) {
            if (child.nodeType != NodeType.ELEMENT || "template".equals(child.tag)) continue;
            if ("style".equals(child.tag)) {
                css.append(child.getTextContent().trim()).append("\n");
            } else if ("link".equals(child.tag)) {
                String href = child.getAttribute("href");
                String rel = child.getAttributeOr("rel", "").toLowerCase(Locale.ROOT);
                if (href != null && (rel.contains("stylesheet") || href.endsWith(".css"))) {
                    Function<String, String> res = effectiveResourceTextResolver();
                    String loadedCss = res != null ? res.apply(href) : "";
                    if (loadedCss != null && !loadedCss.isEmpty()) css.append(loadedCss).append("\n");
                }
            }
            collectStyleSheets(child, css);
        }
    }
}
