package io.github.bulixengine.core.l2_document.css.css_syntax;

/**
 * CSSOM §2.1 の「識別子を直列化する」「文字列を直列化する」（{@code selectorText} などの正準の文字列を作るのに使う）。
 */
public final class CssSerialization {

    private CssSerialization() {}

    /** 識別子として読み戻せる形にエスケープする（{@code CSS.escape} と同じ規則）。 */
    public static String identifier(String name) {
        if (isPlainIdentifier(name)) return name;
        StringBuilder sb = new StringBuilder(name.length() + 4);
        appendIdentifier(sb, name);
        return sb.toString();
    }

    /** エスケープの要らない識別子（英字・{@code _}・非 ASCII で始まり、続きは英数字・{@code -}・{@code _}・非 ASCII）。 */
    private static boolean isPlainIdentifier(String name) {
        int n = name.length();
        if (n == 0) return false;
        char c0 = name.charAt(0);
        if (!(c0 == '_' || c0 >= 0x80 || (c0 >= 'A' && c0 <= 'Z') || (c0 >= 'a' && c0 <= 'z'))) return false;
        for (int i = 1; i < n; i++) {
            char c = name.charAt(i);
            if (!(c >= 0x80 || c == '-' || c == '_' || (c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z'))) {
                return false;
            }
        }
        return true;
    }

    public static void appendIdentifier(StringBuilder sb, String name) {
        int n = name.length();
        if (n == 1 && name.charAt(0) == '-') {
            sb.append("\\-");
            return;
        }
        for (int i = 0; i < n; i++) {
            char c = name.charAt(i);
            if (c == 0) {
                sb.append('�');
            } else if ((c >= 0x1 && c <= 0x1F) || c == 0x7F
                    || (i == 0 && c >= '0' && c <= '9')
                    || (i == 1 && c >= '0' && c <= '9' && name.charAt(0) == '-')) {
                sb.append('\\').append(Integer.toHexString(c)).append(' ');
            } else if (c >= 0x80 || c == '-' || c == '_' || (c >= '0' && c <= '9')
                    || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                sb.append(c);
            } else {
                sb.append('\\').append(c);
            }
        }
    }

    /** 二重引用符で囲んだ文字列にする（{@code "} と {@code \} と制御文字をエスケープ）。 */
    public static void appendString(StringBuilder sb, String value) {
        sb.append('"');
        for (int i = 0, n = value.length(); i < n; i++) {
            char c = value.charAt(i);
            if (c == 0) sb.append('�');
            else if ((c >= 0x1 && c <= 0x1F) || c == 0x7F) sb.append('\\').append(Integer.toHexString(c)).append(' ');
            else if (c == '"' || c == '\\') sb.append('\\').append(c);
            else sb.append(c);
        }
        sb.append('"');
    }
}
