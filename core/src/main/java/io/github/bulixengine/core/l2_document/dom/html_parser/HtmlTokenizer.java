package io.github.bulixengine.core.l2_document.dom.html_parser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** HTML の字句解析（タグ・文字・コメント・RCDATA / RAWTEXT の中身）。木の組み立ては {@link HtmlParser}。BX-102 で {@code HtmlParser} から分けた。 */
public class HtmlTokenizer {

    /** 中身をタグとして読まない要素。RCDATA（textarea / title）は文字参照を解き、RAWTEXT は解かない。 */
    private static final Set<String> RCDATA_TAGS = Set.of("textarea", "title");
    private static final Set<String> RAWTEXT_TAGS = Set.of("script", "style", "xmp", "iframe", "noembed", "noframes");
    /** 開始タグのすぐ後の改行 1 つを、文書の文字に数えない要素（§13.2.6.4.7。ほかの改行は、どの要素の中でも全て残る）。 */
    private static final Set<String> LEADING_NEWLINE_TAGS = Set.of("pre", "listing", "textarea");

    public static List<Token> tokenize(String html) {
        List<Token> tokens = new ArrayList<>();
        if (html == null || html.isEmpty()) return tokens;
        if (html.indexOf('\r') >= 0) html = html.replace("\r\n", "\n").replace('\r', '\n'); // 入力の改行は LF にそろえてから読む（§13.2.3.5）

        // 先頭の BOM（U+FEFF）は符号化の印で、文書の文字ではない（Encoding §6 "decode"）
        int i = html.charAt(0) == '﻿' ? 1 : 0;
        int len = html.length();
        StringBuilder textBuffer = new StringBuilder();
        boolean leading = false; // 直前の字句が LEADING_NEWLINE_TAGS の開始タグか（間にコメントも無い）

        while (i < len) {
            // コメントのスキップ <!-- ... -->
            if (html.startsWith("<!--", i)) {
                flushText(tokens, textBuffer, leading);
                leading = false;
                // "<!-->" と "<!--->" は空のコメント（§13.2.5.43）。それ以外は "-->" か "--!>" まで
                if (html.startsWith(">", i + 4)) { i += 5; continue; }
                if (html.startsWith("->", i + 4)) { i += 6; continue; }
                int end = html.indexOf("-->", i + 4);
                int bang = html.indexOf("--!>", i + 4);
                if (bang >= 0 && (end < 0 || bang < end)) { i = bang + 4; continue; }
                // 閉じていないコメントは入力の終わりまで続く（残りは文書に入らない）
                if (end == -1) break;
                i = end + 3;
                continue;
            }

            // DOCTYPE等のスキップ <! ... >
            if (html.startsWith("<!", i) || html.startsWith("<?", i)) {
                flushText(tokens, textBuffer, leading);
                leading = false;
                int end = html.indexOf(">", i + 2);
                if (end == -1) break;
                i = end + 1;
                continue;
            }

            // タグ名は ASCII の英字で始まる。"<3" や "< b" は文字のまま
            boolean isEndTag = html.startsWith("</", i);
            int nameStart = i + (isEndTag ? 2 : 1);
            if (html.charAt(i) != '<' || nameStart >= len || !isAsciiAlpha(html.charAt(nameStart))) {
                if (isEndTag && nameStart < len && html.charAt(nameStart) == '>') {
                    // "</>" は捨てる
                    i = nameStart + 1;
                    continue;
                }
                textBuffer.append(html.charAt(i));
                i++;
                continue;
            }

            flushText(tokens, textBuffer, leading);
            i = nameStart;
            while (i < len && isValidTagNameChar(html.charAt(i))) i++;
            // 要素ごとに同じ "li" や "id" の String が残らないよう、名前は 1 つに共有する（語彙は文書の大きさに依らず少ない）
            String tagName = html.substring(nameStart, i).toLowerCase().intern();

            Token t = new Token();
            t.type = isEndTag ? Token.Type.END_TAG : Token.Type.START_TAG;
            t.name = tagName;

            while (i < len) {
                char c = html.charAt(i);
                if (Character.isWhitespace(c)) {
                    i++;
                    continue;
                }
                if (c == '>') {
                    i++;
                    break;
                }
                if (c == '/' && i + 1 < len && html.charAt(i + 1) == '>') {
                    t.isSelfClosing = true;
                    i += 2;
                    break;
                }

                int attrNameStart = i;
                while (i < len && isValidAttrNameChar(html.charAt(i))) i++;
                if (attrNameStart == i) {
                    i++;
                    continue;
                }
                String attrName = html.substring(attrNameStart, i).toLowerCase().intern();

                while (i < len && Character.isWhitespace(html.charAt(i))) i++;

                String attrValue = "";
                if (i < len && html.charAt(i) == '=') {
                    i++;
                    while (i < len && Character.isWhitespace(html.charAt(i))) i++;
                    if (i < len) {
                        char q = html.charAt(i);
                        if (q == '"' || q == '\'') {
                            i++;
                            int attrValStart = i;
                            while (i < len && html.charAt(i) != q) i++;
                            attrValue = html.substring(attrValStart, i);
                            if (i < len) i++;
                        } else {
                            int attrValStart = i;
                            while (i < len && html.charAt(i) != '>' && !Character.isWhitespace(html.charAt(i))) i++;
                            attrValue = html.substring(attrValStart, i);
                        }
                    }
                }
                // 同じ名前の属性は最初のものが勝つ（§13.2.5.33）
                t.attrs.putIfAbsent(attrName, CharacterReferences.decode(attrValue, true));
            }
            tokens.add(t);
            leading = !isEndTag && LEADING_NEWLINE_TAGS.contains(tagName);

            boolean rcdata = RCDATA_TAGS.contains(tagName);
            if (!isEndTag && (rcdata || RAWTEXT_TAGS.contains(tagName))) {
                int closePos = findClosingTagIgnoreCase(html, i, tagName);
                int contentEnd = closePos != -1 ? closePos : len;
                String rawContent = html.substring(i, contentEnd);
                // script / style の中の "&amp;" は文字参照ではない
                addText(tokens, rcdata ? CharacterReferences.decode(rawContent, false) : rawContent, leading, true);
                leading = false;
                i = contentEnd;
            }
        }
        flushText(tokens, textBuffer, leading);
        return tokens;
    }

    static int findClosingTagIgnoreCase(String html, int fromIndex, String tagName) {
        String target = "</" + tagName;
        int targetLen = target.length();
        int max = html.length() - targetLen;
        for (int idx = fromIndex; idx <= max; idx++) {
            if (html.regionMatches(true, idx, target, 0, targetLen)) {
                int after = idx + targetLen;
                if (after == html.length()) return idx;
                char nextChar = html.charAt(after);
                if (nextChar == '>' || nextChar == '/' || Character.isWhitespace(nextChar)) {
                    return idx;
                }
            }
        }
        return -1;
    }

    private static void flushText(List<Token> tokens, StringBuilder textBuffer, boolean leading) {
        if (textBuffer.isEmpty()) return;
        addText(tokens, CharacterReferences.decode(textBuffer.toString(), false), leading, false);
        textBuffer.setLength(0);
    }

    private static void addText(List<Token> tokens, String text, boolean leading, boolean raw) {
        String s = leading && text.startsWith("\n") ? text.substring(1) : text;
        if (s.isEmpty()) return;
        Token t = new Token();
        t.type = Token.Type.TEXT;
        t.text = s;
        t.isRawText = raw;
        tokens.add(t);
    }

    static boolean isAsciiAlpha(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    static boolean isValidTagNameChar(char c) {
        return c != '>' && c != '/' && !Character.isWhitespace(c);
    }

    private static boolean isValidAttrNameChar(char c) {
        return c != '=' && c != '>' && c != '/' && !Character.isWhitespace(c);
    }

    public static class Token {
        public Type type;
        public String name = "";
        public String text = "";
        public Map<String, String> attrs = new LinkedHashMap<>();
        public boolean isSelfClosing = false;
        public boolean isRawText = false;

        public enum Type {START_TAG, END_TAG, TEXT}
    }
}
