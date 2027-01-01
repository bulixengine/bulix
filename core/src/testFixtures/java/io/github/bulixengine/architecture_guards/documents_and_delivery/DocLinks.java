package io.github.bulixengine.architecture_guards.documents_and_delivery;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Markdown・HTML 文書の相対リンクの検査（実在しない・追跡対象外を指すリンク）。:core の {@code DocConsistencyTest} と MOD の
 * {@code ModDocLinksTest} がそれぞれ自分の文書に掛ける（BX-339）。コードの中（囲みと {@code `…`}）はリンクとして数えない。
 */
public final class DocLinks {
    private static final Pattern LINK = Pattern.compile("(?<!!)\\[[^\\]\\n]*\\]\\(([^)\\s]+)\\)");
    private static final Pattern HTML_LINK = Pattern.compile("(?i)<(?:a|link|img)\\b[^>]*?\\s(?:href|src)\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern FENCE = Pattern.compile("(?m)^```.*?^```[ \\t]*$", Pattern.DOTALL);
    private static final Pattern INLINE_CODE = Pattern.compile("`[^`\\n]*`");

    /** {@code .gitignore} の「core 配下の .md は README 以外追跡しない」に当たるか（clone した人の手元には無い文書）。 */
    public static boolean untrackedCoreDoc(Path root, Path target) {
        Path rel = root.relativize(target.normalize());
        return rel.startsWith("core") && rel.getFileName().toString().endsWith(".md")
                && !rel.getFileName().toString().equals("README.md");
    }

    /** 文書のリンク切れ（実在しない・追跡対象外を指す）を「文書: リンク（理由）」の一覧で返す。 */
    public static List<String> broken(Path root, Path doc, String text) {
        List<String> bad = new ArrayList<>();
        boolean html = doc.toString().endsWith(".html");
        Matcher m = html ? HTML_LINK.matcher(text)
                : LINK.matcher(INLINE_CODE.matcher(FENCE.matcher(text).replaceAll("")).replaceAll(""));
        while (m.find()) {
            String href = m.group(1);
            String lower = href.toLowerCase(Locale.ROOT);
            if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:") || href.startsWith("#")) continue;
            String file = href;
            int hash = file.indexOf('#');
            if (hash >= 0) file = file.substring(0, hash);
            if (file.isEmpty()) continue;
            Path target;
            if (lower.startsWith("file:")) {
                bad.add(root.relativize(doc) + ": " + href + "（マシン固有の絶対パス）");
                continue;
            }
            target = doc.getParent().resolve(file.replace("%20", " ")).normalize();
            if (!Files.exists(target)) {
                bad.add(root.relativize(doc) + ": " + href + "（存在しない）");
            } else if (target.startsWith(root) && untrackedCoreDoc(root, target)) {
                bad.add(root.relativize(doc) + ": " + href + "（追跡対象外の文書。clone した人の手元には無い）");
            }
        }
        return bad;
    }

    private DocLinks() { }
}
