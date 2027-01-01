package io.github.bulixengine.api.ui.css;

import java.util.ArrayList;
import java.util.List;

/**
 * 宣言の並びの文字列（{@code "gap: 8px; color: red"}）を宣言ごとに分ける（{@link CssClass#of}）。引用符・括弧・{@code url(…)}・エスケープの中の
 * {@code ;} では分けず（CSS Syntax §5.4.4 の宣言の並び）、注釈は捨てる。読むのは区切りだけで、宣言の中身は文書のシートと同じパーサーが読む。
 */
final class DeclarationText {

    private final String owner;
    private final String text;
    private final List<String> out = new ArrayList<>();
    private final StringBuilder one = new StringBuilder();
    private int at;

    private DeclarationText(String owner, String text) {
        this.owner = owner;
        this.text = text;
    }

    /** @throws IllegalArgumentException 引用符・括弧・注釈が閉じていない、{@code { }} がある */
    static List<String> split(String owner, String text) {
        return new DeclarationText(owner, text).run();
    }

    private List<String> run() {
        int depth = 0;
        while (at < text.length()) {
            char c = text.charAt(at);
            switch (c) {
                case '\\' -> copy(2);
                case '"', '\'' -> string(c);
                case '{', '}' -> throw bad("宣言の文字列に { } は書けない（入れ子は Css.nested）");
                case '(', '[' -> {
                    if (c == '(' && unquotedUrl()) {
                        url();
                    } else {
                        depth++;
                        copy(1);
                    }
                }
                case ')', ']' -> {
                    if (--depth < 0) throw bad("括弧が余っている");
                    copy(1);
                }
                case ';' -> {
                    if (depth > 0) {
                        copy(1);
                    } else {
                        at++;
                        end();
                    }
                }
                case '/' -> {
                    if (text.startsWith("/*", at)) comment();
                    else copy(1);
                }
                default -> copy(1);
            }
        }
        if (depth > 0) throw bad("括弧が閉じていない");
        end();
        return out;
    }

    private void end() {
        out.add(one.toString());
        one.setLength(0);
    }

    private void copy(int n) {
        int to = Math.min(text.length(), at + n);
        one.append(text, at, to);
        at = to;
    }

    private void string(char quote) {
        copy(1);
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == '\n') break;
            copy(c == '\\' ? 2 : 1);
            if (c == quote) return;
        }
        throw bad("引用符が閉じていない");
    }

    private void comment() {
        int close = text.indexOf("*/", at + 2);
        if (close < 0) throw bad("注釈が閉じていない");
        one.append(' ');
        at = close + 2;
    }

    /** 今の {@code (} が、引用符の無い {@code url(} のものか（中の文字は {@code )} まで URL）。 */
    private boolean unquotedUrl() {
        int n = one.length();
        if (n < 3 || !one.substring(n - 3).equalsIgnoreCase("url")) return false;
        int i = at + 1;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) i++;
        return i >= text.length() || text.charAt(i) != '"' && text.charAt(i) != '\'';
    }

    private void url() {
        while (at < text.length()) {
            char c = text.charAt(at);
            copy(c == '\\' ? 2 : 1);
            if (c == ')') return;
        }
        throw bad("url( が閉じていない");
    }

    private IllegalArgumentException bad(String why) {
        return new IllegalArgumentException("'" + owner + "': " + why + ": " + text);
    }
}
