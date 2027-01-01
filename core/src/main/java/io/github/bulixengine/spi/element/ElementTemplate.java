package io.github.bulixengine.spi.element;

import java.util.Map;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 独自要素を標準の HTML の断片へ展開する規則（{@link ElementSpec#expand}）。文書の読み込みで、要素 1 つがこの断片の解析結果に置き換わる。
 * 値を断片へ埋めるときは {@link #escape} を通す（属性値と文字のどちらの文脈でも安全な形にする）。
 */
@ApiStatus.AvailableSince("2.0")
@FunctionalInterface
public interface ElementTemplate {

    /**
     * @param attributes 元の要素の属性（名前は小文字。読み取りだけ）
     * @param innerHtml  元の要素の中身の HTML
     * @return 置き換える HTML の断片。展開しない（元の要素のまま残す）なら {@code null}
     */
    @Nullable
    String expand(Map<String, String> attributes, String innerHtml);

    /** 属性値・文字へ埋める文字列の HTML エスケープ（{@code & < > " '}）。null は空文字。 */
    static String escape(@Nullable String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}
