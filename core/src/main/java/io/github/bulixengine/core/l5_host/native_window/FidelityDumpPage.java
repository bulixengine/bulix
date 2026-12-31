package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.core.l5_host.document_loading.CssResources;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * ブラウザで開いて箱の位置を採る比較の道具のページ（{@code fidelity-dump.html}。{@code WebFidelityTest} の期待値の出所）。
 * UA シート（{@code ua.css}）と比較の事例を埋め込んで 1 枚の HTML にする。BX-340 で MOD の開発キットの書き出しから分けた
 * （開発キットは MOD のもの、比較の道具はエンジンのもの）。
 */
public final class FidelityDumpPage {
    private static final Logger LOGGER = LoggerFactory.getLogger(FidelityDumpPage.class);

    private static final String FIDELITY_DUMP_HTML = "/io/github/bulixengine/preview/fidelity-dump.html";
    private static final String FIDELITY_CASE_INDEX = "/io/github/bulixengine/preview/fidelity/cases.txt";
    private static final String FIDELITY_CASE_DIR = "/io/github/bulixengine/preview/fidelity/cases/";

    private FidelityDumpPage() {}

    /**
     * ブラウザ実測を採取するページ。
     * コーパスと UA シートを<b>埋め込んで</b>出すのは、file:// で開いても
     * fetch の制約を受けずに動くようにするため。
     */
    public static String html() {
        String template = readResource(FIDELITY_DUMP_HTML);
        return template
                .replace("/*__UA_CSS__*/ \"\"", jsonString(CssResources.load(CssResources.USER_AGENT)))
                .replace("/*__CASES__*/ {}", buildFidelityCasesJson());
    }

    private static String buildFidelityCasesJson() {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (String name : fidelityCaseNames()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(jsonString(name)).append(':')
              .append(jsonString(readResource(FIDELITY_CASE_DIR + name + ".html")));
        }
        return sb.append('}').toString();
    }

    private static List<String> fidelityCaseNames() {
        List<String> names = new ArrayList<>();
        for (String line : readResource(FIDELITY_CASE_INDEX).split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) names.add(trimmed);
        }
        return names;
    }

    /** JavaScript のリテラルとして安全な形に包む。 */
    private static String jsonString(String raw) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                // "</script>" と行区切り文字はそのまま出すと HTML / JS の構文を壊す
                case '<' -> sb.append("\\u003c");
                case ' ' -> sb.append("\\u2028");
                case ' ' -> sb.append("\\u2029");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"').toString();
    }

    private static String readResource(String path) {
        try (InputStream is = FidelityDumpPage.class.getResourceAsStream(path)) {
            if (is == null) {
                LOGGER.warn("fidelity-dump の資源 not found: {}", path);
                return "";
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("fidelity-dump の資源を読めない: {}", path, e);
            return "";
        }
    }
}
