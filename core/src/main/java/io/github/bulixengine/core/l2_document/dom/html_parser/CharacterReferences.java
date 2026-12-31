package io.github.bulixengine.core.l2_document.dom.html_parser;

import java.io.IOException;
import java.io.InputStream;

/**
 * 文字参照（§13.2.5.72〜80）。名前付きは WHATWG の表（{@code entities.txt}、2,231 項目）を最長一致で引く。
 *
 * <p>{@code ;} の無い古い名前（{@code &copy}）と、{@code ;} の無い数値参照も解く。1 回の走査で解くので、{@code &amp;lt;} は
 * {@code &lt;} という文字列のまま残る。</p>
 */
public final class CharacterReferences {

    private static final String TABLE_RESOURCE = "/io/github/bulixengine/core/l2_document/dom/entities.txt";

    /** 0x80〜0x9F の数値参照は Windows-1252 の文字として読む（§13.2.5.80）。0 は対応なし。 */
    private static final int[] C1_REPLACEMENTS = {
            0x20AC, 0, 0x201A, 0x0192, 0x201E, 0x2026, 0x2020, 0x2021, 0x02C6, 0x2030, 0x0160, 0x2039, 0x0152, 0, 0x017D, 0,
            0, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2013, 0x2014, 0x02DC, 0x2122, 0x0161, 0x203A, 0x0153, 0, 0x017E, 0x0178};

    private static volatile Names table;

    private CharacterReferences() {
    }

    /**
     * @param inAttribute 属性値の中か。属性値では {@code ;} の無い名前の直後が {@code =} か英数字なら解かない
     *                    （{@code href="?a=1&copy=2"} の {@code &copy} を著作権記号にしないため）
     */
    public static String decode(String s, boolean inAttribute) {
        if (s == null || s.indexOf('&') < 0) return s;

        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        int len = s.length();
        while (i < len) {
            char c = s.charAt(i);
            if (c != '&' || i + 1 >= len) {
                out.append(c);
                i++;
                continue;
            }
            int consumed = s.charAt(i + 1) == '#' ? decodeNumeric(s, i, out) : decodeNamed(s, i, out, inAttribute);
            if (consumed == 0) {
                out.append('&');
                i++;
            } else {
                i += consumed;
            }
        }
        return out.toString();
    }

    /** 数値参照を解いて消費した文字数を返す。桁が 1 つも無ければ 0（参照ではない）。 */
    private static int decodeNumeric(String s, int start, StringBuilder out) {
        int i = start + 2;
        int radix = 10;
        if (i < s.length() && (s.charAt(i) == 'x' || s.charAt(i) == 'X')) {
            radix = 16;
            i++;
        }
        int digitsStart = i;
        long value = 0;
        while (i < s.length() && Character.digit(s.charAt(i), radix) >= 0) {
            if (value <= 0x10FFFF) value = value * radix + Character.digit(s.charAt(i), radix);
            i++;
        }
        if (i == digitsStart) return 0;
        if (i < s.length() && s.charAt(i) == ';') i++;

        int codePoint;
        if (value == 0 || value > 0x10FFFF || (value >= 0xD800 && value <= 0xDFFF)) {
            codePoint = 0xFFFD;
        } else if (value >= 0x80 && value <= 0x9F && C1_REPLACEMENTS[(int) value - 0x80] != 0) {
            codePoint = C1_REPLACEMENTS[(int) value - 0x80];
        } else {
            codePoint = (int) value;
        }
        out.appendCodePoint(codePoint);
        return i - start;
    }

    private static int decodeNamed(String s, int start, StringBuilder out, boolean inAttribute) {
        Names names = table();
        int line = names.longest(s, start + 1);
        if (line < 0) return 0;
        int end = start + 1 + names.length(line);
        if (inAttribute && s.charAt(end - 1) != ';' && end < s.length()) {
            char next = s.charAt(end);
            if (next == '=' || Character.isLetterOrDigit(next)) return 0;
        }
        names.append(line, out);
        return end - start;
    }

    private static Names table() {
        Names loaded = table;
        if (loaded == null) {
            synchronized (CharacterReferences.class) {
                loaded = table;
                if (loaded == null) table = loaded = Names.read();
            }
        }
        return loaded;
    }

    /**
     * 名前の表。ファイルの字のまま持ち、項目ごとの文字列にはほどかない（最初の {@code &} が起動の道にあるので、2,231 件の表を作る費用を掛けない）。
     *
     * @param text  ファイルの中身（ASCII。1 行に「名前、空白、16 進の符号位置を , で区切ったもの」。名前の順）
     * @param lines 行の始まり
     */
    private record Names(byte[] text, int[] lines) {

        static Names read() {
            byte[] text = {};
            try (InputStream is = CharacterReferences.class.getResourceAsStream(TABLE_RESOURCE)) {
                if (is == null) HtmlParser.LOGGER.error("HTML の文字参照の表が見つかりません: {}", TABLE_RESOURCE);
                else text = is.readAllBytes();
            } catch (IOException e) {
                HtmlParser.LOGGER.error("HTML の文字参照の表を読めませんでした", e);
            }
            int n = 0;
            for (int i = 0; i < text.length; i = next(text, i)) if (isEntry(text[i])) n++;
            int[] lines = new int[n];
            n = 0;
            for (int i = 0; i < text.length; i = next(text, i)) if (isEntry(text[i])) lines[n++] = i;
            return new Names(text, lines);
        }

        private static boolean isEntry(byte first) { return first != '#' && first != '\r' && first != '\n'; }

        /** 次の行の始まり。 */
        private static int next(byte[] text, int i) {
            while (i < text.length && text[i] != '\n') i++;
            return i + 1;
        }

        /**
         * {@code s} の {@code from} から始まる、いちばん長い名前の行（無ければ -1）。同じ書き出しの名前は続いて並ぶので、1 字ごとにその範囲へ狭める。
         * 書き出しそのものが名前なら、範囲の先頭の行がそれ（名前の後の空白は、名前のどの字よりも前に並ぶ）。
         */
        int longest(String s, int from) {
            int lo = 0, hi = lines.length, found = -1;
            for (int k = 0; from + k < s.length(); k++) {
                char c = s.charAt(from + k);
                if (c <= ' ' || c > '~') break;
                lo = first(lo, hi, k, c);
                hi = first(lo, hi, k, c + 1);
                if (lo == hi) break;
                if (text[lines[lo] + k + 1] == ' ') found = lo;
            }
            return found;
        }

        /** 範囲の中で、名前の {@code k} 字目が {@code c} 以上になる最初の行（無ければ {@code hi}）。 */
        private int first(int lo, int hi, int k, int c) {
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (text[lines[mid] + k] < c) lo = mid + 1;
                else hi = mid;
            }
            return lo;
        }

        int length(int line) {
            int i = lines[line];
            while (text[i] != ' ') i++;
            return i - lines[line];
        }

        /** 行の符号位置を文字にして足す。 */
        void append(int line, StringBuilder out) {
            int value = 0;
            for (int i = lines[line] + length(line) + 1; i < text.length; i++) {
                int digit = Character.digit(text[i], 16);
                if (digit >= 0) {
                    value = value * 16 + digit;
                } else {
                    out.appendCodePoint(value);
                    value = 0;
                    if (text[i] != ',') return;
                }
            }
            out.appendCodePoint(value);
        }
    }
}
