package io.github.bulixengine.core.l5_host.document_loading;

import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.ParsedSheet;
import io.github.bulixengine.core.l2_document.css.stylesheet.SheetAssembly;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.dom.document_object.PageSheet;
import io.github.bulixengine.core.l1_base.resource_access.ClasspathResources;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.jetbrains.annotations.ApiStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 文書（{@link Document}）のシートの組み立て（UA・利用者・作者の層を 1 枚ずつ解析して重ねる）と、シートが読む資源の解決。
 */
@ApiStatus.Internal
public final class SheetLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(SheetLoader.class);

    private SheetLoader() {}

    /**
     * 既定の資源の解決: {@code ns:path} を {@code classpath} の範囲（エンジン自身 → ビューの資源のクラスローダー。BX-367F）の
     * {@code /assets/<ns>/<path>} から引く。ホストの資源（Minecraft のデータパック・資源パックほか）はビューの資源の解決口
     * （{@code View.Builder#resources}）で渡す（BX-365E。以前は文脈の代わりの読み口を先に引いた）。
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

    /** エンジン自身の資源だけを探す既定（内部の文脈）。 */
    private static final Function<String, String> ENGINE_ONLY_RESOLVER = defaultResourceTextResolver(ClasspathResources.ENGINE_ONLY);

    /**
     * 有効な解決関数。文脈に差し込まれていればそれ（ビューは組み立てたときに自分の資源の範囲の既定を差し込む）、無ければエンジン自身の
     * 資源だけを探す既定。
     */
    public static Function<String, String> effectiveResourceTextResolver() {
        Function<String, String> r = io.github.bulixengine.core.l5_host.engine_context.EngineContext.current().host().document().resourceTextResolver();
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

    /** 利用者の層の CSS: 文脈の語彙の利用者の層（ホストと拡張の既定のスタイル。{@code ExtensionStyles#addUserSheet}・計画書 BX-340）。 */
    static String userCss() {
        return io.github.bulixengine.core.l5_host.engine_context.EngineContext.current().host().document().vocabulary().userSheet();
    }

    /**
     * 文書のシートを作る: UA の層・利用者の層 {@code userCss}（{@link #userCss()}）・作者の CSS の並び {@code sheets} を重ねる。{@code @import} の
     * CSS は、作るたびに文脈の資源から読む（中身が変わり得る）。
     */
    static StyleSheet build(String userCss, List<PageSheet> sheets, CssParser.MediaEnvironment env) {
        SheetAssembly out = new SheetAssembly(env, effectiveResourceTextResolver());
        out.add(ParsedSheet.of(CascadeOrigin.USER_AGENT, null, userAgentCss()), null, -1);
        if (!userCss.isEmpty()) out.add(ParsedSheet.of(CascadeOrigin.USER, null, userCss), null, -1);
        for (int i = 0; i < sheets.size(); i++) {
            PageSheet s = sheets.get(i);
            out.add(ParsedSheet.of(CascadeOrigin.AUTHOR, s.name(), s.text()), s.media(), i);
        }
        return out.build();
    }
}
