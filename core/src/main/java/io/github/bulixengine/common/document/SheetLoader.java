package io.github.bulixengine.common.document;

import io.github.bulixengine.core.css.CssParser;
import io.github.bulixengine.core.css.StyleSheet;
import io.github.bulixengine.core.net.ClasspathResources;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.jetbrains.annotations.ApiStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * スタイルシートの構築（UA・利用者・作者の層を重ねる）と、シートが読む資源の解決。文書（{@link Document}）が自分のシートを作り直すときも、
 * 読み込み（{@link DocumentLoader}）が最初のシートを作るときもここを使う。
 */
@ApiStatus.Internal
public final class SheetLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(SheetLoader.class);

    private SheetLoader() {}

    /**
     * 既定の資源の解決: {@code ns:path} を {@code classpath} の範囲（エンジン自身 → ビューの資源のクラスローダー。M6f-7H-6）の
     * {@code /assets/<ns>/<path>} から引く。ホストの資源（Minecraft のデータパック・資源パックほか）はビューの資源の解決口
     * （{@code View.Builder#resources}）で渡す（M6f-7E。以前は文脈の代わりの読み口を先に引いた）。
     */
    public static Function<String, String> defaultResourceTextResolver(ClasspathResources classpath) {
        return path -> {
            if (path == null) return "";
            String clean = path.trim();
            if (clean.contains(":")) {
                String[] sp = clean.split(":", 2);
                String namespace = sanitizeNamespace(sp[0]);
                String resourcePath = sanitizeResourcePath(sp[1]);
                if (namespace == null || resourcePath == null) {
                    LOGGER.warn("不正なリソースパスを拒否しました: {}", clean);
                    return "";
                }
                String fromClasspath = readClasspath(classpath, "/assets/" + namespace + "/" + resourcePath);
                if (fromClasspath != null) return fromClasspath;
            }
            return "";
        };
    }

    /** エンジン自身の資源だけを探す既定（内部の文脈。同じ参照を返し、シートの雛形の鍵〈メディアの環境の読み口〉を揺らさない）。 */
    private static final Function<String, String> ENGINE_ONLY_RESOLVER = defaultResourceTextResolver(ClasspathResources.ENGINE_ONLY);

    /**
     * 有効な解決関数。文脈に差し込まれていればそれ（ビューは組み立てたときに自分の資源の範囲の既定を差し込む）、無ければエンジン自身の
     * 資源だけを探す既定。
     */
    public static Function<String, String> effectiveResourceTextResolver() {
        Function<String, String> r = io.github.bulixengine.core.EngineContext.current().host().resourceTextResolver();
        return r != null ? r : ENGINE_ONLY_RESOLVER;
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

    static String readClasspath(ClasspathResources classpath, String absolutePath) {
        try (InputStream is = classpath.open(absolutePath)) {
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
     * 利用者の層の CSS: 文脈の語彙の利用者の層（ホストと拡張の既定のスタイル。{@code ExtensionStyles#addUserSheet}・計画書 M6a-3）の
     * 後ろに、呼び手が渡した利用者の CSS を重ねる。
     */
    static String userCss(String extra) {
        String host = io.github.bulixengine.core.EngineContext.current().host().vocabulary().userSheet();
        if (extra == null || extra.isEmpty()) return host;
        return host.isEmpty() ? extra : host + extra;
    }

    public static StyleSheet buildStyleSheet(String authorCss, int rootW) {
        return buildStyleSheet(authorCss, rootW, 0);
    }

    public static StyleSheet buildStyleSheet(String authorCss, int rootW, int rootH) {
        return buildStyleSheet(null, authorCss, rootW, rootH);
    }


    private static final int SHEET_TEMPLATE_MAX = 16;

    /**
     * 雛形の鍵。UA の層は jar に同梱した 1 つの文字列（{@link CssResources}）でプロセスの間変わらないので入れない（M9-9E）。大きさは、解析が
     * {@code @media} の有効・無効を決めるので要る。比べ方を手で書くのは、最初の頁で必ず呼ばれるから（record の自動の物は、初めて呼ぶと JVM が
     * クラスを作り、起動が遅くなる）。
     */
    private record SheetKey(String user, String author, int rootW, int rootH) {
        @Override
        public boolean equals(Object o) {
            return this == o || o instanceof SheetKey k && rootW == k.rootW && rootH == k.rootH && user.equals(k.user) && author.equals(k.author);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * (31 * user.hashCode() + author.hashCode()) + rootW) + rootH;
        }
    }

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

    /** {@code userCss} は文脈の語彙の利用者の層の後ろに重ねる利用者の層の CSS（無ければ null）。 */
    public static StyleSheet buildStyleSheet(String userCss, String authorCss, int rootW, int rootH) {
        userCss = userCss(userCss);
        if (uncacheableCss(userAgentCss()) || uncacheableCss(userCss) || uncacheableCss(authorCss)) {
            return parseStyleSheet(userCss, authorCss, rootW, rootH);
        }
        SheetKey key = new SheetKey(userCss == null ? "" : userCss, authorCss == null ? "" : authorCss, rootW, rootH);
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
}
