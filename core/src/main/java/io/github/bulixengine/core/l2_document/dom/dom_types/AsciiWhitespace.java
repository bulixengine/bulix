package io.github.bulixengine.core.l2_document.dom.dom_types;

/** Infra の ASCII の空白（タブ・改行・改ページ・復帰・空白）の扱い。document.title（HTML §3.1.3）と option の値（§4.10.10）が使う。 */
public final class AsciiWhitespace {
    private AsciiWhitespace() {}

    /** ASCII の空白か。 */
    public static boolean is(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\f' || c == '\r';
    }

    /** ASCII の空白（タブ・改行・改ページ・復帰・空白）を前後で除き、続く並びを 1 つの空白にまとめる。 */
    public static String stripAndCollapse(String s) {
        StringBuilder out = new StringBuilder(s.length());
        boolean pending = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (is(c)) {
                pending = out.length() > 0;
            } else {
                if (pending) out.append(' ');
                pending = false;
                out.append(c);
            }
        }
        return out.toString();
    }
}
