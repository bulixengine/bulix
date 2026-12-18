package com.nishiyu.enderframelib.core.dom.parser;

import static com.nishiyu.enderframelib.core.dom.parser.TagSets.PRESERVE_WHITESPACE_TAGS;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

/** ツリー構築が読む字句の判定と、テキストの節に入れる文字の整え方。 */
final class ParserText {

    private ParserText() {}

    static String normalizeText(HtmlTokenizer.Token token, HtmlNode parent) {
        boolean preserveWs = token.isRawText || PRESERVE_WHITESPACE_TAGS.contains(parent.tag);
        if (preserveWs) {
            String text = token.text.replace("\r\n", "\n");
            if (text.startsWith("\n")) text = text.substring(1);
            if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
            return text;
        }
        // 改行・タブも連続する空白も無い文字列は、正規表現（Matcher の生成・置換結果の確保）を通さない
        String raw = needsCollapse(token.text) ? token.text.replaceAll("[\\r\\n\\t]+", " ").replaceAll(" +", " ") : token.text;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            // 空白だけのテキスト（改行を含む）も原文で残す（WHATWG HTML §13.2.6.4.7 in body: 空白の文字も挿入する）。畳まれる空白なら
            // 1 つの空白（inline-block の隙間）、white-space: pre 系なら空白・改行のまま。ブロックの間の空白はボックスツリーが捨てる。
            // 要素の先頭の空白も作る（以前は捨てていて、white-space: pre の空白 1 つの行が高さ 0 になり、:empty も空白の要素に当たった。M6g-1）
            String t = token.text;
            return t.indexOf('\r') >= 0 ? t.replace("\r\n", "\n").replace('\r', '\n') : t;
        }
        // 文字を含むテキストは原文のまま持つ（DOM の値は原文。空白の畳み方は white-space で決まり、レイアウトの
        // WhiteSpaceProcessing.normalize が畳む）。以前はここで畳んでいて、CSS で white-space: pre / pre-wrap を指定しても
        // 空白の並びや tab が残らず、要素の後の改行（<b>a</b>⏎b）も空白にならなかった
        String t = token.text;
        return t.indexOf('\r') >= 0 ? t.replace("\r\n", "\n").replace('\r', '\n') : t;
    }

    /** 改行・タブがある、または空白が 2 つ以上続く（畳む必要がある）か。 */
    private static boolean needsCollapse(String s) {
        boolean prevSpace = false;
        for (int i = 0, n = s.length(); i < n; i++) {
            char c = s.charAt(i);
            if (c == '\r' || c == '\n' || c == '\t') return true;
            if (c == ' ') {
                if (prevSpace) return true;
                prevSpace = true;
            } else {
                prevSpace = false;
            }
        }
        return false;
    }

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
