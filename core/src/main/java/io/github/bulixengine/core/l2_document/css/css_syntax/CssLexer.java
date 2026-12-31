package io.github.bulixengine.core.l2_document.css.css_syntax;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;

/**
 * CSS Syntax 3 §4 の字句の読み手（文字列を {@link Token} の列にする）。{@link CssSyntax#tokenize} だけが使う（BX-325 ①で
 * {@link CssSyntax} から分けた。入れ子の深さの上限を足して 600 行の天井を越えたため）。
 */
final class CssLexer {
    private CssLexer() {}

    /**
     * 入力の前処理（仕様 §3.3）のうち、文字数を変えないもの: NULL と対の無いサロゲートを U+FFFD にする。
     * 改行の正規化（CR / CRLF / FF → LF）は、トークンが元の文字列の位置を持つので行わず、
     * トークナイザが 5 つの改行文字をそのまま同じ扱いで読む。
     */
    static String preprocess(String source) {
        StringBuilder sb = null;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            boolean broken = c == 0
                    || (Character.isHighSurrogate(c) && !(i + 1 < source.length() && Character.isLowSurrogate(source.charAt(i + 1))))
                    || (Character.isLowSurrogate(c) && !(i > 0 && Character.isHighSurrogate(source.charAt(i - 1))));
            if (!broken) {
                if (sb != null) sb.append(c);
                continue;
            }
            if (sb == null) sb = new StringBuilder(source.length()).append(source, 0, i);
            sb.append('�');
        }
        return sb == null ? source : sb.toString();
    }

    static final class Tokenizer {
        private final String s;
        private final int len;
        private int pos;
        private final List<Token> out = new ArrayList<>();

        Tokenizer(String s) {
            this.s = s;
            this.len = s.length();
        }

        List<Token> run() {
            while (true) {
                skipComments();
                if (pos >= len) return out;
                consumeToken();
            }
        }

        private void skipComments() {
            while (pos + 1 < len && s.charAt(pos) == '/' && s.charAt(pos + 1) == '*') {
                int end = s.indexOf("*/", pos + 2);
                pos = end < 0 ? len : end + 2;
            }
        }

        private int peek(int offset) {
            int i = pos + offset;
            return i < len ? s.charAt(i) : -1;
        }

        private void emit(Type type, String value, double number, String unit, boolean flag, int start) {
            // エスケープの無い語は、値と元の字句が同じ文字列
            String raw = value.length() == pos - start && s.startsWith(value, start) ? value : rawText(type, start);
            out.add(new Token(type, value, number, unit, flag, raw, start, pos));
        }

        /**
         * トークンのソース上の文字列。EOF で終わった名前の末尾のバックスラッシュ（エスケープの対象が無い）は
         * 名前の値と同じく U+FFFD に置き換え（§4.3.7）、閉じていない {@code url()} は {@code )} を補う。
         * 閉じていない文字列は、対象の無い末尾のバックスラッシュを捨てるだけ。
         */
        private String rawText(Type type, int start) {
            String raw = s.substring(start, pos);
            if (pos < len) return raw;
            if (raw.endsWith("\\") && endsWithUnpairedBackslash(raw)) {
                String withoutBackslash = raw.substring(0, raw.length() - 1);
                raw = type == Type.STRING ? withoutBackslash : withoutBackslash + '\uFFFD';
            }
            if (type == Type.URL && !raw.endsWith(")")) return raw + ")";
            return type == Type.STRING && !isClosedString(raw) ? raw + raw.charAt(0) : raw;
        }

        /** 文字列トークンのソースが、開きと同じ引用符で（エスケープされずに）閉じているか。 */
        private static boolean isClosedString(String raw) {
            if (raw.length() < 2 || raw.charAt(raw.length() - 1) != raw.charAt(0)) return false;
            return !endsWithUnpairedBackslash(raw.substring(0, raw.length() - 1));
        }

        private static boolean endsWithUnpairedBackslash(String raw) {
            int trailing = 0;
            while (trailing < raw.length() && raw.charAt(raw.length() - 1 - trailing) == '\\') trailing++;
            return trailing % 2 == 1;
        }

        private void emit(Type type, int start) {
            emit(type, "", 0, "", false, start);
        }

        private void consumeToken() {
            int start = pos;
            char c = s.charAt(pos);

            if (isWhitespace(c)) {
                while (pos < len && isWhitespace(s.charAt(pos))) pos++;
                emit(Type.WHITESPACE, start);
                return;
            }
            switch (c) {
                case '"', '\'' -> {
                    consumeString(c, start);
                    return;
                }
                case '#' -> {
                    pos++;
                    if (pos < len && (isNameChar(s.charAt(pos)) || startsEscape(pos))) {
                        boolean isId = startsIdentifier(pos);
                        String name = consumeName();
                        emit(Type.HASH, name, 0, "", isId, start);
                    } else {
                        emit(Type.DELIM, "#", 0, "", false, start);
                    }
                    return;
                }
                case '(' -> single(Type.LEFT_PAREN);
                case ')' -> single(Type.RIGHT_PAREN);
                case '[' -> single(Type.LEFT_BRACKET);
                case ']' -> single(Type.RIGHT_BRACKET);
                case '{' -> single(Type.LEFT_BRACE);
                case '}' -> single(Type.RIGHT_BRACE);
                case ',' -> single(Type.COMMA);
                case ':' -> single(Type.COLON);
                case ';' -> single(Type.SEMICOLON);
                case '+', '.' -> {
                    if (startsNumber(pos)) consumeNumeric(start);
                    else delim(c, start);
                }
                case '-' -> {
                    if (startsNumber(pos)) {
                        consumeNumeric(start);
                    } else if (peek(1) == '-' && peek(2) == '>') {
                        pos += 3;
                        emit(Type.CDC, start);
                    } else if (startsIdentifier(pos)) {
                        consumeIdentLike(start);
                    } else {
                        delim(c, start);
                    }
                }
                case '<' -> {
                    if (s.startsWith("<!--", pos)) {
                        pos += 4;
                        emit(Type.CDO, start);
                    } else {
                        delim(c, start);
                    }
                }
                case '@' -> {
                    pos++;
                    if (startsIdentifier(pos)) {
                        String name = consumeName();
                        emit(Type.AT_KEYWORD, name, 0, "", false, start);
                    } else {
                        emit(Type.DELIM, "@", 0, "", false, start);
                    }
                }
                case '\\' -> {
                    if (startsEscape(pos)) consumeIdentLike(start);
                    else delim(c, start);
                }
                default -> {
                    if (c >= '0' && c <= '9') consumeNumeric(start);
                    else if (isNameStart(c)) consumeIdentLike(start);
                    else delim(c, start);
                }
            }
        }

        private void single(Type type) {
            int start = pos++;
            emit(type, start);
        }

        private void delim(char c, int start) {
            pos++;
            emit(Type.DELIM, String.valueOf(c), 0, "", false, start);
        }

        // ---- 文字列

        private void consumeString(char quote, int start) {
            pos++;
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (pos >= len) {
                    emit(Type.STRING, sb.toString(), 0, "", false, start);
                    return;
                }
                char c = s.charAt(pos);
                if (c == quote) {
                    pos++;
                    emit(Type.STRING, sb.toString(), 0, "", false, start);
                    return;
                }
                if (isNewline(c)) {
                    // 閉じていない文字列（改行は含めない）
                    emit(Type.BAD_STRING, sb.toString(), 0, "", false, start);
                    return;
                }
                if (c == '\\') {
                    if (pos + 1 >= len) {
                        pos++;
                    } else if (isNewline(s.charAt(pos + 1))) {
                        pos += 2; // 行継続
                        if (s.charAt(pos - 1) == '\r' && pos < len && s.charAt(pos) == '\n') pos++;
                    } else {
                        pos++;
                        sb.appendCodePoint(consumeEscape());
                    }
                    continue;
                }
                sb.append(c);
                pos++;
            }
        }

        // ---- 数

        private void consumeNumeric(int start) {
            boolean[] integer = {true};
            double number = consumeNumber(integer);
            if (startsIdentifier(pos)) {
                String unit = consumeName();
                emit(Type.DIMENSION, "", number, unit, integer[0], start);
            } else if (pos < len && s.charAt(pos) == '%') {
                pos++;
                emit(Type.PERCENTAGE, "", number, "", integer[0], start);
            } else {
                emit(Type.NUMBER, "", number, "", integer[0], start);
            }
        }

        private double consumeNumber(boolean[] integer) {
            int numStart = pos;
            if (pos < len && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
            while (pos < len && isDigit(s.charAt(pos))) pos++;
            if (pos + 1 < len && s.charAt(pos) == '.' && isDigit(s.charAt(pos + 1))) {
                integer[0] = false;
                pos++;
                while (pos < len && isDigit(s.charAt(pos))) pos++;
            }
            if (pos < len && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                int sign = peek(1) == '+' || peek(1) == '-' ? 1 : 0;
                int digit = peek(1 + sign);
                if (digit >= '0' && digit <= '9') {
                    integer[0] = false;
                    pos += 1 + sign;
                    while (pos < len && isDigit(s.charAt(pos))) pos++;
                }
            }
            try {
                return Double.parseDouble(s.substring(numStart, pos));
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        // ---- 識別子・関数・url()

        private void consumeIdentLike(int start) {
            String name = consumeName();
            if (name.equalsIgnoreCase("url") && pos < len && s.charAt(pos) == '(') {
                pos++;
                int lookahead = pos;
                while (lookahead < len && isWhitespace(s.charAt(lookahead))) lookahead++;
                // url( の後が引用符なら通常の関数。そうでなければ引用符なしの url トークン
                if (lookahead < len && (s.charAt(lookahead) == '"' || s.charAt(lookahead) == '\'')) {
                    emit(Type.FUNCTION, name, 0, "", false, start);
                } else {
                    pos = lookahead;
                    consumeUrl(start);
                }
                return;
            }
            if (pos < len && s.charAt(pos) == '(') {
                pos++;
                emit(Type.FUNCTION, name, 0, "", false, start);
                return;
            }
            emit(Type.IDENT, name, 0, "", false, start);
        }

        private void consumeUrl(int start) {
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (pos >= len) {
                    emit(Type.URL, sb.toString(), 0, "", false, start);
                    return;
                }
                char c = s.charAt(pos);
                if (c == ')') {
                    pos++;
                    emit(Type.URL, sb.toString(), 0, "", false, start);
                    return;
                }
                if (isWhitespace(c)) {
                    while (pos < len && isWhitespace(s.charAt(pos))) pos++;
                    if (pos >= len || s.charAt(pos) == ')') {
                        if (pos < len) pos++;
                        emit(Type.URL, sb.toString(), 0, "", false, start);
                    } else {
                        consumeBadUrlRemnants();
                        emit(Type.BAD_URL, "", 0, "", false, start);
                    }
                    return;
                }
                if (c == '"' || c == '\'' || c == '(' || isNonPrintable(c)) {
                    consumeBadUrlRemnants();
                    emit(Type.BAD_URL, "", 0, "", false, start);
                    return;
                }
                if (c == '\\') {
                    if (startsEscape(pos)) {
                        pos++;
                        sb.appendCodePoint(consumeEscape());
                        continue;
                    }
                    consumeBadUrlRemnants();
                    emit(Type.BAD_URL, "", 0, "", false, start);
                    return;
                }
                sb.append(c);
                pos++;
            }
        }

        private void consumeBadUrlRemnants() {
            while (pos < len) {
                char c = s.charAt(pos);
                if (c == ')') {
                    pos++;
                    return;
                }
                if (startsEscape(pos)) {
                    pos++;
                    consumeEscape();
                } else {
                    pos++;
                }
            }
        }

        // ---- 名前とエスケープ

        private String consumeName() {
            int start = pos;
            while (pos < len && isNameChar(s.charAt(pos))) pos++;
            if (pos >= len || !startsEscape(pos)) return s.substring(start, pos); // エスケープの無い名前（ほとんど）は切り出すだけ
            StringBuilder sb = new StringBuilder().append(s, start, pos);
            while (pos < len) {
                char c = s.charAt(pos);
                if (isNameChar(c)) {
                    sb.append(c);
                    pos++;
                } else if (startsEscape(pos)) {
                    pos++;
                    sb.appendCodePoint(consumeEscape());
                } else {
                    break;
                }
            }
            return sb.toString();
        }

        /** バックスラッシュの次から読んでコードポイントを返す。 */
        private int consumeEscape() {
            if (pos >= len) return 0xFFFD;
            char c = s.charAt(pos);
            if (Character.digit(c, 16) >= 0) {
                int value = 0;
                int digits = 0;
                while (pos < len && digits < 6 && Character.digit(s.charAt(pos), 16) >= 0) {
                    value = value * 16 + Character.digit(s.charAt(pos), 16);
                    pos++;
                    digits++;
                }
                if (pos < len && isWhitespace(s.charAt(pos))) {
                    if (s.charAt(pos) == '\r' && pos + 1 < len && s.charAt(pos + 1) == '\n') pos++;
                    pos++;
                }
                if (value == 0 || value > Character.MAX_CODE_POINT
                        || (value >= 0xD800 && value <= 0xDFFF)) {
                    return 0xFFFD;
                }
                return value;
            }
            int cp = s.codePointAt(pos);
            pos += Character.charCount(cp);
            return cp;
        }

        // ---- 先読み（仕様 §4.3.8〜§4.3.10）

        private boolean startsEscape(int at) {
            // バックスラッシュの次が EOF のエスケープも有効（U+FFFD になる）
            return at < len && s.charAt(at) == '\\' && (at + 1 >= len || !isNewline(s.charAt(at + 1)));
        }

        boolean startsIdentifier(int at) {
            if (at >= len) return false;
            char c = s.charAt(at);
            if (c == '-') {
                if (at + 1 >= len) return false;
                char d = s.charAt(at + 1);
                return isNameStart(d) || d == '-' || startsEscape(at + 1);
            }
            return isNameStart(c) || startsEscape(at);
        }

        private boolean startsNumber(int at) {
            if (at >= len) return false;
            char c = s.charAt(at);
            if (c == '+' || c == '-') {
                if (at + 1 >= len) return false;
                char d = s.charAt(at + 1);
                if (isDigit(d)) return true;
                return d == '.' && at + 2 < len && isDigit(s.charAt(at + 2));
            }
            if (c == '.') return at + 1 < len && isDigit(s.charAt(at + 1));
            return isDigit(c);
        }
    }

    private static boolean isWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f';
    }

    private static boolean isNewline(char c) {
        return c == '\n' || c == '\r' || c == '\f';
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isNameStart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_' || c >= 0x80;
    }

    private static boolean isNameChar(char c) {
        return isNameStart(c) || isDigit(c) || c == '-';
    }

    private static boolean isNonPrintable(char c) {
        return (c >= 0 && c <= 8) || c == 0x0B || (c >= 0x0E && c <= 0x1F) || c == 0x7F;
    }
}
