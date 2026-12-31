package io.github.bulixengine.core.l1_base.resource_access;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * メディア取得の SSRF 防御のうち、:core の取得口の形（REFACTORING_PLAN Phase 0 / 監査 2026-10-25）。以前は MOD の
 * {@code MediaRedirectTest} が :core のソースを読んで確かめていた（BX-339 で :core へ移した。MOD の側の取得は MOD の試験が見る）。
 */
class SafeFetchSourceTest {
    private static final Path SAFE_CLIENT_SOURCE = Path.of("core/src/main/java/io/github/bulixengine/core/l1_base/resource_access/SafeHttpClient.java");
    private static final Path MEDIA_URLS_SOURCE = Path.of("core/src/main/java/io/github/bulixengine/core/l1_base/resource_access/MediaUrls.java");

    @Test
    @DisplayName("動画として受け付けるのは HTTP(S) だけで、file: や mod: は受け付けない")
    void videoSourcesAreRestrictedToHttp() throws IOException {
        String source = Files.readString(MEDIA_URLS_SOURCE);
        String helper = source.substring(source.indexOf("public static boolean isSupportedExternalVideoUrl"),
                source.indexOf("public static boolean mayBeGif"));
        assertTrue(helper.contains("scheme.equalsIgnoreCase(\"http\")"));
        assertTrue(helper.contains("scheme.equalsIgnoreCase(\"https\")"));
        assertTrue(helper.contains("uri.getHost() != null"));
        assertFalse(helper.contains("file:"));
        assertFalse(helper.contains("mod:"));
    }

    @Test
    @DisplayName("リダイレクトは自動追従せず、各ホップを同じ検査経路で扱う")
    void redirectFollowingIsAlwaysInspected() throws IOException {
        String source = Files.readString(SAFE_CLIENT_SOURCE);
        assertFalse(source.contains(".openConnection()"), "HttpURLConnection の自動追従を使わないこと");
        assertTrue(source.contains("current.resolve("), "相対 Location を基準 URL に対して解決していること");
        assertTrue(source.contains("parseAndValidate(next.toString())"), "リダイレクト先を毎ホップ検証していること");
        for (int status : new int[] {301, 302, 303, 307, 308}) {
            assertTrue(source.contains(String.valueOf(status)), "リダイレクト " + status + " が扱われていること");
        }
    }

    @Test
    @DisplayName("DNS 解決結果を保持し、検証済み InetAddress へ直接接続する")
    void dnsResolutionIsPinnedToValidatedAddress() throws IOException {
        String source = Files.readString(SAFE_CLIENT_SOURCE);
        assertTrue(source.contains("InetAddress.getAllByName"), "ホスト名を明示的に解決すること");
        assertTrue(source.contains("new InetSocketAddress(address, port)"), "解決済みの InetAddress へ直接接続すること（再解決しない）");
    }
}
