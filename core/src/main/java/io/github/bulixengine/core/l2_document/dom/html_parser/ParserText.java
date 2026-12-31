package io.github.bulixengine.core.l2_document.dom.html_parser;

/** ツリー構築が読む字句の判定。 */
final class ParserText {

    private ParserText() {}

    static boolean isText(HtmlTokenizer.Token t) {
        return t.type == HtmlTokenizer.Token.Type.TEXT;
    }

    static boolean isStart(HtmlTokenizer.Token t, String tag) {
        return t.type == HtmlTokenizer.Token.Type.START_TAG && t.name.equals(tag);
    }

    static boolean isEnd(HtmlTokenizer.Token t, String tag) {
        return t.type == HtmlTokenizer.Token.Type.END_TAG && t.name.equals(tag);
    }

    static boolean isWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r' && c != '\f') return false;
        }
        return true;
    }
}
