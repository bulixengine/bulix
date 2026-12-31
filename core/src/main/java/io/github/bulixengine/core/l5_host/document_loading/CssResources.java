package io.github.bulixengine.core.l5_host.document_loading;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * jar に同梱した CSS リソースの読み込み。
 *
 * UA スタイルシートの出所はリソース 1 つで、ここが唯一の読み込み口（Java の文字列に写しを持たない）。
 * 組み込みテーマと開発キットのプレビュー CSS は MOD の資源（BX-340）。
 */
public final class CssResources {

    private static final Logger LOGGER = LoggerFactory.getLogger(CssResources.class);

    /** UA スタイルシート。 */
    public static final String USER_AGENT = "/io/github/bulixengine/css/ua.css";

    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();

    private CssResources() {}

    /**
     * リソースを読み込む（結果はキャッシュされる）。
     * 見つからない場合は空文字列を返し、警告を 1 度だけ出す。
     */
    public static String load(String resourcePath) {
        return CACHE.computeIfAbsent(resourcePath, CssResources::read);
    }

    private static String read(String resourcePath) {
        try (InputStream is = CssResources.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                LOGGER.warn("CSS リソースが見つかりません: {}", resourcePath);
                return "";
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("CSS リソースの読み込みに失敗しました: {}", resourcePath, e);
            return "";
        }
    }
}
