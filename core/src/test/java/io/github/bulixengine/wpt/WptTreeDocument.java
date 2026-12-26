package io.github.bulixengine.wpt;

import io.github.bulixengine.core.dom.parser.HtmlParser;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M6g ①: WPT の木（チェックアウト）の文書を、エンジンが読める 1 つの HTML にする道具。WPT のサーバーは文書の URL を基準に
 * 相対の URL を解くが、エンジンは文書の基準の URL を持たず、ローカルの資源は 1 つの基準のディレクトリ（木の根）からの相対で読む
 * （{@code ImageProvider.standard(Path)}・{@code FontSources#setBase}）。そこで次を書き換える:
 * <ul>
 *   <li>{@code <link rel=stylesheet href>} と {@code @import} はその CSS を {@code <style>} に埋め込む（CSS の中の {@code url()} は
 *       CSS の場所を基準に解く）</li>
 *   <li>{@code url()}・{@code src}・{@code href}・{@code xlink:href}・{@code poster} は、木の根からの相対のパス（先頭の {@code /} なし）へ</li>
 * </ul>
 * 名前に {@code .sub.} を含むファイルは、WPT のサーバーと同じくホスト名とポートの差し込み（{@link #substitute}）を先に置き換える。文書と同じ
 * 出所の URL は木の相対のパスになり、別の出所（別のポート・別のホスト名）は {@code http:} の URL のまま残って、{@link #pathOfOtherOrigin} が
 * 木のファイルへ引く（M9-3B の 3）。{@code data:}・他の {@code http(s):}・{@code #} で始まるもの・{@code about:} は変えない。XHTML（{@code .xht}・{@code .xhtml}）は
 * ブラウザと同じく XHTML として読む。
 */
final class WptTreeDocument {
    private WptTreeDocument() {}

    private static final Pattern LINK = Pattern.compile("(?is)<link\\b[^>]*>");
    private static final Pattern REL_SHEET = Pattern.compile("(?i)\\brel\\s*=\\s*[\"']?[^\"'>]*\\bstylesheet\\b");
    private static final Pattern ALTERNATE = Pattern.compile("(?i)\\brel\\s*=\\s*[\"'][^\"']*\\balternate\\b");
    private static final Pattern HREF = Pattern.compile("(?i)\\bhref\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Pattern MEDIA = Pattern.compile("(?i)\\bmedia\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Pattern STYLE_BLOCK = Pattern.compile("(?is)(<style\\b[^>]*>)(.*?)(</style\\s*>)");
    private static final Pattern ATTR = Pattern.compile(
            "(?i)(\\s(?:src|href|xlink:href|poster|data)\\s*=\\s*)(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern SRCSET = Pattern.compile("(?i)(\\s(?:srcset|imagesrcset)\\s*=\\s*)(?:\"([^\"]*)\"|'([^']*)')");
    /** {@code srcset} の 1 つの候補: 前の区切り・URL（空白まで。末尾のコンマは区切り）・記述子（次のコンマまで）。 */
    private static final Pattern CANDIDATE = Pattern.compile("([\\s,]*)(\\S*[^\\s,])([^,]*)");
    private static final Pattern STYLE_ATTR = Pattern.compile("(?i)(\\sstyle\\s*=\\s*)(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern URL = Pattern.compile("(?i)url\\(\\s*(?:\"([^\"]*)\"|'([^']*)'|([^)\\s]*))\\s*\\)");
    private static final Pattern IMPORT = Pattern.compile(
            "(?i)@import\\s+(?:url\\(\\s*[\"']?([^\"')]*)[\"']?\\s*\\)|\"([^\"]*)\"|'([^']*)')\\s*([^;]*);");
    /** {@code <link>} から埋め込んだ CSS の開きタグ（後の {@code <style>} の書き換えで 2 度解かないための印）。 */
    private static final String INLINED = "<style data-wpt-inlined>";
    /** {@code @import} の入れ子の上限（自分を読む CSS で止まらないように）。 */
    private static final int MAX_IMPORT_DEPTH = 8;

    /** 木の根からの相対のパス {@code rel}（{@code css/css-flexbox/x.html}）の文書を、資源の参照を書き換えた HTML で返す。 */
    static String load(Path root, String rel) throws IOException {
        String s = substitute(rel, Files.readString(root.resolve(rel), StandardCharsets.UTF_8));
        if (rel.endsWith(".xht") || rel.endsWith(".xhtml") || rel.endsWith(".xml")) s = HtmlParser.xhtmlToHtml(s);
        return rewriteHtml(root, "/" + rel, s);
    }

    /** WPT のサーバーの既定のホスト名とポート（{@code wptserve} の設定の既定。文書は http の 1 つめのポートから届く）。 */
    static final String HOST = "web-platform.test", ALT_HOST = "not-web-platform.test", PORT = "8000", OTHER_PORT = "8001";
    private static final String ORIGIN = "http://" + HOST + ":" + PORT + "/";
    private static final Pattern OTHER_ORIGIN = Pattern.compile("http://(?:" + ALT_HOST + ":(?:" + PORT + "|" + OTHER_PORT + ")|" + HOST + ":"
            + OTHER_PORT + ")/([^?#]*)");

    /** 名前に {@code .sub.} を含むファイル {@code name} の、ホスト名とポートの差し込みを置き換える（他の差し込みはそのまま）。 */
    static String substitute(String name, String text) {
        if (!name.contains(".sub.")) return text;
        return text.replace("{{host}}", HOST).replace("{{hosts[][]}}", HOST).replace("{{hosts[alt][]}}", ALT_HOST)
                .replace("{{ports[http][0]}}", PORT).replace("{{ports[http][1]}}", OTHER_PORT);
    }

    /** 別の出所の WPT のサーバーの URL {@code url} が指す、木の根からの相対のパス（他の URL は null。CORS の応答のヘッダーを頼む問い合わせは見ない）。 */
    static String pathOfOtherOrigin(String url) {
        Matcher m = OTHER_ORIGIN.matcher(url == null ? "" : url);
        return m.lookingAt() ? m.group(1) : null;
    }

    static String rewriteHtml(Path root, String docUrl, String html) {
        StringBuilder out = new StringBuilder(html.length() + 256);
        Matcher m = LINK.matcher(html);
        int last = 0;
        while (m.find()) {
            String tag = m.group();
            out.append(rewriteOutsideLinks(docUrl, html.substring(last, m.start())));
            last = m.end();
            if (REL_SHEET.matcher(tag).find() && !ALTERNATE.matcher(tag).find()) {
                String href = attr(HREF, tag);
                String target = href == null ? null : resolve(docUrl, href);
                String css = target == null ? null : readCss(root, target, 0);
                String media = attr(MEDIA, tag);
                if (css != null) {
                    boolean wrap = media != null && !media.isBlank() && !media.trim().equalsIgnoreCase("all");
                    out.append(INLINED).append(wrap ? "@media " + media + "{" + css + "}" : css).append("</style>");
                }
                continue;
            }
            out.append(rewriteAttrs(docUrl, tag));
        }
        out.append(rewriteOutsideLinks(docUrl, html.substring(last)));
        // <style> の中は CSS として解く（@import の埋め込み・url() を文書の場所から）
        Matcher sm = STYLE_BLOCK.matcher(out);
        StringBuilder done = new StringBuilder(out.length());
        int at = 0;
        while (sm.find()) {
            // 埋め込んだ CSS は CSS の場所を基準に書き換え済み
            String body = sm.group(1).equals(INLINED) ? sm.group(2) : rewriteCss(root, docUrl, sm.group(2), 0);
            done.append(out, at, sm.start()).append(sm.group(1)).append(body).append(sm.group(3));
            at = sm.end();
        }
        return done.append(out, at, out.length()).toString();
    }

    private static String rewriteOutsideLinks(String docUrl, String part) {
        return rewriteAttrs(docUrl, part);
    }

    /** 属性の URL と {@code style} 属性の {@code url()} を書き換える（{@code <style>} の中身は後で CSS として扱う）。 */
    private static String rewriteAttrs(String docUrl, String part) {
        String a = replace(ATTR, part, m -> {
            String v = m.group(2) != null ? m.group(2) : m.group(3);
            String r = resolve(docUrl, v);
            return m.group(1) + "\"" + (r == null ? v : r).replace("\"", "&quot;") + "\"";
        });
        a = replace(SRCSET, a, m -> m.group(1) + "\"" + replace(CANDIDATE, m.group(2) != null ? m.group(2) : m.group(3), c -> {
            String r = resolve(docUrl, c.group(2));
            return c.group(1) + (r == null ? c.group(2) : r).replace(" ", "%20") + c.group(3);
        }) + "\"");
        return replace(STYLE_ATTR, a, m -> {
            String v = m.group(2) != null ? m.group(2) : m.group(3);
            char q = m.group(2) != null ? '"' : '\'';
            return m.group(1) + q + rewriteUrls(docUrl, v, q == '"' ? '\'' : '"') + q;
        });
    }

    /** CSS の {@code @import} を埋め込み、{@code url()} を {@code baseUrl} から解いた木の根からの相対へ。 */
    static String rewriteCss(Path root, String baseUrl, String css, int depth) {
        // 埋め込む CSS は自分の場所で書き換え済みなので、印に置いてから残りの url() を書き換え、最後に戻す
        java.util.List<String> bodies = new java.util.ArrayList<>();
        String marked = replace(IMPORT, css, m -> {
            String href = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
            String target = resolve(baseUrl, href);
            String body = target == null || depth >= MAX_IMPORT_DEPTH ? null : readCss(root, target, depth + 1);
            if (body == null) return "";
            String media = m.group(4).trim();
            bodies.add(media.isEmpty() || media.equalsIgnoreCase("all") ? body : "@media " + media + "{" + body + "}");
            return "\u0000" + (bodies.size() - 1) + "\u0000";
        });
        String done = rewriteUrls(baseUrl, marked, '"');
        for (int i = 0; i < bodies.size(); i++) done = done.replace("\u0000" + i + "\u0000", bodies.get(i));
        return done;
    }

    /** {@code url()} を書き換える。{@code quote} は書き出す引用符（属性の中では属性と違う方）。 */
    private static String rewriteUrls(String baseUrl, String css, char quote) {
        return replace(URL, css, m -> {
            String v = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
            String r = resolve(baseUrl, v);
            String u = (r == null ? v : r).replace(String.valueOf(quote), quote == '"' ? "%22" : "%27");
            return "url(" + quote + u + quote + ")";
        });
    }

    /** 木の根からの相対のパス {@code target} の CSS を読み、中を書き換えた文字列（無ければ null）。 */
    private static String readCss(Path root, String target, int depth) {
        Path p = root.resolve(stripFragment(target));
        try {
            if (!p.normalize().startsWith(root.normalize()) || !Files.isRegularFile(p)) return null;
            return rewriteCss(root, "/" + target, substitute(target, Files.readString(p, StandardCharsets.UTF_8)), depth);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * 文書（か CSS）の URL {@code baseUrl}（{@code /css/x/y.html}）を基準に {@code ref} を解き、木の根からの相対のパスで返す。
     * 書き換えないもの（{@code data:}・他のスキーム・{@code #} で始まるもの・空）は null。
     */
    static String resolve(String baseUrl, String ref) {
        if (ref == null) return null;
        String r = ref.trim();
        if (r.startsWith(ORIGIN)) r = r.substring(ORIGIN.length() - 1); // 同じ出所の絶対の URL
        if (r.isEmpty() || r.startsWith("#") || r.startsWith("//")) return null;
        int colon = r.indexOf(':');
        int slash = r.indexOf('/');
        if (colon > 0 && (slash < 0 || colon < slash)) return null; // data: / http: / about: ほか
        try {
            URI u = URI.create("http://wpt" + baseUrl).resolve(new URI(null, null, pathPart(r), null).getRawPath()
                    + (fragmentPart(r).isEmpty() ? "" : "#" + fragmentPart(r)));
            String path = URI.create(u.toString()).getPath();
            if (path == null || !path.startsWith("/")) return null;
            return path.substring(1) + (u.getRawFragment() == null ? "" : "#" + u.getRawFragment());
        } catch (Exception e) {
            return null;
        }
    }

    private static String pathPart(String r) {
        int q = r.indexOf('?');
        int h = r.indexOf('#');
        int end = q >= 0 ? q : h >= 0 ? h : r.length();
        return r.substring(0, end);
    }

    private static String fragmentPart(String r) {
        int h = r.indexOf('#');
        return h < 0 ? "" : r.substring(h + 1);
    }

    private static String stripFragment(String p) {
        int h = p.indexOf('#');
        return h < 0 ? p : p.substring(0, h);
    }

    private static String attr(Pattern p, String tag) {
        Matcher m = p.matcher(tag);
        if (!m.find()) return null;
        return m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
    }

    private static String replace(Pattern p, CharSequence s, java.util.function.Function<Matcher, String> f) {
        Matcher m = p.matcher(s);
        StringBuilder sb = new StringBuilder(s.length());
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(f.apply(m)));
        m.appendTail(sb);
        return sb.toString();
    }
}
