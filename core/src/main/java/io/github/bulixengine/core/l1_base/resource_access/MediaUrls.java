package io.github.bulixengine.core.l1_base.resource_access;

import java.net.URI;
import java.nio.charset.StandardCharsets;

/** 画像・動画の URL の判定と正規化（Minecraft に依存しないブラウザ共通の規則）。 */
public final class MediaUrls {

    private MediaUrls() {}

    /**
     * 動画として受け付けるのは HTTP(S) だけ。{@code file:} や {@code mod:} を
     * そのままネイティブへ渡すと、HTML 側からローカルファイルを読む経路になる。
     */
    public static boolean isSupportedExternalVideoUrl(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            return scheme != null
                    && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    && uri.getHost() != null;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 名前から GIF と見込めるか（{@code <video>} の GIF は復号の口を通らず、エンジンが純 Java で動かす。動画を丸ごと取得して
     * GIF か調べないため、{@code data:image/gif} か、問い合わせと断片を除いた道が {@code .gif} で終わるかで決める）。
     */
    public static boolean mayBeGif(String src) {
        if (src.startsWith("data:")) return src.regionMatches(true, 0, "data:image/gif", 0, 14);
        int end = src.length();
        int cut = src.indexOf('?');
        if (cut >= 0) end = cut;
        cut = src.indexOf('#');
        if (cut >= 0 && cut < end) end = cut;
        return src.substring(0, end).toLowerCase(java.util.Locale.ROOT).endsWith(".gif");
    }

    /** エンジンが自分で扱う形のスキーム（ホストの名前として口へ渡さない）。 */
    private static final java.util.Set<String> ENGINE_SCHEMES = java.util.Set.of(
            "http", "https", "file", "data", "blob", "javascript", "about", "mailto", "ws", "wss", "ftp");
    private static final java.util.regex.Pattern HOST_NAME = java.util.regex.Pattern.compile("([a-zA-Z][a-zA-Z0-9+.-]+):(?!//)\\S+");

    /**
     * ホストの資源の名前か（{@code 名前空間:パス}。例 {@code mymod:media/intro.mp4}）: 2 字以上のスキームの後に {@code //} の無い道が続き、
     * スキームがエンジンの扱う形（{@code http}・{@code file}・{@code data}・{@code javascript} ほか）でないもの。エンジンは解かず、ホストの
     * 復号の口へそのまま渡す（ホストが開くかを決める。BX-368）。1 字のスキーム（Windows の {@code C:}）は名前にしない。
     */
    public static boolean isHostName(String src) {
        if (src == null) return false;
        java.util.regex.Matcher m = HOST_NAME.matcher(src);
        return m.matches() && !ENGINE_SCHEMES.contains(m.group(1).toLowerCase(java.util.Locale.ROOT));
    }

    /** Google Drive の共有リンクを直接ダウンロードの URL にする。それ以外はそのまま。 */
    public static String convertToDirectLink(String urlString) {
        if (urlString.contains("drive.google.com/file/d/")) {
            try {
                String[] parts = urlString.split("/file/d/");
                if (parts.length > 1) {
                    String fileId = parts[1].split("/")[0];
                    return "https://drive.google.com/uc?export=download&id=" + fileId;
                }
            } catch (Exception ignored) {
                // 解けなければ元の URL のまま
            }
        }
        return urlString;
    }

    /** URL の SHA-256 の先頭 16 バイトを 16 進にしたもの（テクスチャ名などの安定した識別子）。 */
    public static String urlHash(String url) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toUnsignedString(url.hashCode(), 16);
        }
    }
}
