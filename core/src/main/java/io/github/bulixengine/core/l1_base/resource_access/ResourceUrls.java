package io.github.bulixengine.core.l1_base.resource_access;

/**
 * 資源の URL の種類（取得の経路を選ぶ所の 1 か所。BX-323B ②）。以前は画像・SVG・書体・3D の読み手と箱の組み立てが {@code "http://"}・
 * {@code "classpath:"} の前置きの照合をそれぞれ写して持ち、大文字の綴り（{@code HTTPS://}）は取得の経路に乗らなかった（URL の scheme は
 * ASCII の大文字・小文字を区別しない。URL Standard §4.4）。
 */
public final class ResourceUrls {
    private ResourceUrls() {}

    private static final String CLASSPATH = "classpath:";

    /** {@code http:} か {@code https:} の URL（scheme の大文字・小文字は問わない）。 */
    public static boolean isHttp(String url) {
        return url != null && (url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8));
    }

    /**
     * 文書と別の出所の資源か（BX-323B の 3）。文書はホストが文字列か自分の資源で渡し、URL を持たないので、網から取る資源（{@link #isHttp}）は
     * どれも別の出所、ホストが渡すもの（基準のディレクトリのファイル・クラスパス・{@code data:}・ホストの scheme）は同じ出所になる。
     * CORS の許可（{@code crossorigin} と応答のヘッダー）は見ない: 取得した資源は全て許可の無いものとして扱う（安全な側）。
     */
    public static boolean isCrossOrigin(String url) {
        return isHttp(url);
    }

    /** エンジンの資源（{@code classpath:} の前置き）。 */
    public static boolean isClasspath(String url) {
        return url != null && url.regionMatches(true, 0, CLASSPATH, 0, CLASSPATH.length());
    }

    /**
     * クラスパスで引く資源の名前（先頭が {@code /}）。{@code classpath:} の前置きか、先頭が {@code /} の URL（Linux・macOS の絶対パスでもありうる。
     * 資源が無ければ読み手がファイルとして読む）。どちらでもなければ null。
     */
    public static String classpathResource(String url) {
        if (url == null) return null;
        String path;
        if (isClasspath(url)) path = url.substring(CLASSPATH.length());
        else if (!url.isEmpty() && url.charAt(0) == '/') path = url;
        else return null;
        return path.isEmpty() || path.charAt(0) != '/' ? "/" + path : path;
    }
}
