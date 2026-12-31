package io.github.bulixengine.core.l1_base.resource_access;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BX-323B ②: 資源の URL の種類は 1 か所で判定する（画像・SVG・書体・3D・箱の組み立てが同じ答えを読む）。 */
class ResourceUrlsTest {
    @Test
    void httpSchemesIgnoreAsciiCase() {
        assertTrue(ResourceUrls.isHttp("http://example.com/a.png"));
        assertTrue(ResourceUrls.isHttp("HTTPS://example.com/a.png"), "URL の scheme は大文字・小文字を区別しない");
        assertFalse(ResourceUrls.isHttp("httpx://example.com"));
        assertFalse(ResourceUrls.isHttp("data:image/png;base64,"));
        assertFalse(ResourceUrls.isHttp("/http://x"));
        assertFalse(ResourceUrls.isHttp(null));
    }

    @Test
    void classpathResourcesAreNamedFromTheRoot() {
        assertEquals("/a/b.png", ResourceUrls.classpathResource("classpath:a/b.png"));
        assertEquals("/a/b.png", ResourceUrls.classpathResource("classpath:/a/b.png"));
        assertEquals("/a/b.png", ResourceUrls.classpathResource("/a/b.png"), "先頭が / の URL もクラスパスから引く（無ければ読み手がファイルとして読む）");
        assertTrue(ResourceUrls.isClasspath("CLASSPATH:a.png"));
        assertFalse(ResourceUrls.isClasspath("/a.png"));
        assertNull(ResourceUrls.classpathResource("a/b.png"));
        assertNull(ResourceUrls.classpathResource("https://example.com/a.png"));
        assertNull(ResourceUrls.classpathResource(null));
    }
}
