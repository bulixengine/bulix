package com.nishiyu.enderframelib.core.text;

import com.nishiyu.enderframelib.core.text.model.BidiFormat;

import java.text.Bidi;

/**
 * 双方向テキスト（Unicode Standard Annex #9）の並べ替え。論理順（入力順）の文字列を、左から右へ描く順（視覚順）にする。
 *
 * 右から左へ書く文字（ヘブライ語・アラビア語など）の連なりは逆順に並び、数字や左から右の語はそのままの向きで
 * その間に入る。対になる括弧は向きを反転する（UAX #9 の L4）。
 *
 * LIMITATION: 並べ替えるだけで、アラビア文字の字形の選択（語頭・語中・語末の連結形）は行わない
 * （書体の GSUB による整形が要る）。ヘブライ語のように連結しない文字は正しく並ぶ。
 * 文書の行の並べ替えは、レイアウトが IFC 全体の段落の段（{@link #levels}）から行ごとに行う（M8-6 ①。{@code InlineBidi}・{@code BidiLine}）。
 * 描画は行の片を {@link #visualRun} で視覚順にするだけ。{@link #toVisual} は 1 つの文字列で閉じる場面（フォームの入力欄・textarea）の並べ替え。
 */
public final class BidiText {

    private BidiText() {}

    /**
     * 右から左の文字（R / AL / AN の強い向き・RLE / RLO）を含むか。含まなければ並べ替えは要らない。
     * {@link Bidi#requiresBidi} と同じ答えを、文字列を {@code char[]} へ写さずに字ごとに出す（M5-5。以前はスレッドごとの
     * 作業用の配列 {@code ThreadLocal} へ写していた）。字ごとの判定は {@code BidiTextTest} が全ての字で突き合わせる。
     */
    public static boolean hasRtl(String text) {
        if (text == null) return false;
        int len = text.length();
        for (int i = 0; i < len; ) {
            char c = text.charAt(i);
            // Fast-skip ASCII/Latin/Hiragana/Katakana/CJK/Hangul/PUA (never requires bidi)。アラビア表示形 B の末尾の
            // 未割り当て U+FEFD・U+FEFE は Bidi が右から左とみなすので飛ばさない（以前は U+FEFC より後を全て飛ばしていた）
            if (c < 0x0590 || (c >= 0x0900 && c < 0x200E)
                    || (c > 0x206F && c < 0xD800) || (c > 0xDFFF && c < 0xFB1D) || c > 0xFEFE) {
                i++;
                continue;
            }
            int cp = text.codePointAt(i);
            if (requiresBidi(cp)) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    /** 1 字が並べ替えを要するか（{@link Bidi#requiresBidi} の字ごとの規則）。 */
    static boolean requiresBidi(int cp) {
        return switch (Character.getDirectionality(cp)) {
            case Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC,
                 Character.DIRECTIONALITY_ARABIC_NUMBER, Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING,
                 Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE -> true;
            // 未割り当ての字は、Bidi が区画の既定の向き（ヘブライ・アラビアの区画なら右から左）を使う。稀なので同じ規則に聞く
            case Character.DIRECTIONALITY_UNDEFINED -> {
                char[] one = Character.toChars(cp);
                yield Bidi.requiresBidi(one, 0, one.length);
            }
            default -> false;
        };
    }

    /**
     * 論理順の文字列を視覚順にする。双方向の書式文字（LRM・RLM・ALM・LRE/RLE/PDF/LRO/RLO・LRI/RLI/FSI/PDI）は
     * 並べ替えの入力に使い、出力からは除く（描かず幅も持たない。CSS Text 3 §4.1.1、M8-6）。
     *
     * <p>{@link Bidi} は分離（isolate）を持たないので、LRI→LRE・RLI→RLE・FSI→最初の強い文字の向きの埋め込み・PDI→PDF へ
     * 1 字ずつ写して並べる（周りの文字の向きへ影響しない分離の厳密さは持たない）。</p>
     *
     * @param baseRtl 段落の向き（{@code direction: rtl}）。{@code null} は最初の強い文字で決める（HTML の {@code dir=auto} 相当）
     */
    public static String toVisual(String text, Boolean baseRtl) {
        boolean formatted = BidiFormat.has(text);
        if (!formatted && !hasRtl(text)) return text;
        String input = formatted ? embeddingsForIsolates(text) : text;
        int flags = baseRtl == null ? Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT
                : baseRtl ? Bidi.DIRECTION_RIGHT_TO_LEFT : Bidi.DIRECTION_LEFT_TO_RIGHT;
        Bidi bidi = new Bidi(input, flags);
        if (bidi.isLeftToRight()) return formatted ? BidiFormat.strip(text) : text;

        int runs = bidi.getRunCount();
        byte[] levels = new byte[runs];
        Integer[] order = new Integer[runs];
        for (int r = 0; r < runs; r++) {
            levels[r] = (byte) bidi.getRunLevel(r);
            order[r] = r;
        }
        Bidi.reorderVisually(levels, 0, order, 0, runs);

        StringBuilder out = new StringBuilder(text.length());
        for (int visual = 0; visual < runs; visual++) {
            int r = order[visual];
            int start = bidi.getRunStart(r);
            int limit = bidi.getRunLimit(r);
            if ((bidi.getRunLevel(r) & 1) == 0) {
                for (int i = start; i < limit; i++) {
                    char c = text.charAt(i);
                    if (!BidiFormat.is(c)) out.append(c);
                }
            } else {
                // 右から左の連なりはコードポイント単位で逆順にし、対の括弧は向きを反転する
                for (int i = limit; i > start; ) {
                    int cp = text.codePointBefore(i);
                    i -= Character.charCount(cp);
                    if (!BidiFormat.is(cp)) out.appendCodePoint(mirror(cp));
                }
            }
        }
        return out.toString();
    }

    /**
     * 段落の文字列 {@code text}（論理順。段落の区切り U+2029・改行を含んでよい）の字ごとの埋め込みの段（UAX #9 の X1〜I2。段落ごとに
     * 基底の段を決める）。全ての段が偶数（並べ替えも鏡像化も要らない）なら null。書式文字の段は並べ替えに使わない（呼ぶ側が飛ばす）。
     *
     * @param baseRtl 基底の向き（{@code direction: rtl}）。{@code null} は段落ごとに最初の強い文字で決める（{@code unicode-bidi: plaintext}）
     */
    public static byte[] levels(String text, Boolean baseRtl) {
        String input = BidiFormat.has(text) ? embeddingsForIsolates(text) : text;
        int flags = baseRtl == null ? Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT
                : baseRtl ? Bidi.DIRECTION_RIGHT_TO_LEFT : Bidi.DIRECTION_LEFT_TO_RIGHT;
        Bidi bidi = new Bidi(input, flags);
        if (bidi.isLeftToRight()) return null;
        int n = text.length();
        byte[] out = new byte[n];
        boolean odd = false;
        for (int r = 0, runs = bidi.getRunCount(); r < runs; r++) {
            byte lv = (byte) bidi.getRunLevel(r);
            odd |= (lv & 1) != 0;
            java.util.Arrays.fill(out, bidi.getRunStart(r), Math.min(n, bidi.getRunLimit(r)), lv);
        }
        return odd ? out : null;
    }

    /**
     * 右から左の段（奇数）に置いた行の片 {@code [start, end)} を描く順にする: コードポイント単位で逆順にし、対の括弧を反転し、書式文字を除く
     * （UAX #9 の L2・L4。字の連なりの中の並べ替えは段が同じなので要らない）。結合の字（マーク）は基の字の後ろのまま置く（L3。成形が
     * マークを前の基の字に付ける。M8-6 ③）。{@code rtl} でなければ書式文字を除くだけ。
     */
    public static String visualRun(String text, boolean rtl) {
        if (!rtl) return BidiFormat.has(text) ? BidiFormat.strip(text) : text;
        StringBuilder out = new StringBuilder(text.length());
        for (int end = text.length(); end > 0; ) {
            // 後ろから、基の字とその後ろに続くマークの組を 1 つずつ取り、組の中は元の順で書く
            int start = end;
            while (start > 0) {
                int cp = text.codePointBefore(start);
                start -= Character.charCount(cp);
                if (!isMark(cp)) break;
            }
            for (int i = start; i < end; ) {
                int cp = text.codePointAt(i);
                i += Character.charCount(cp);
                if (!BidiFormat.is(cp)) out.appendCodePoint(mirror(cp));
            }
            end = start;
        }
        return out.toString();
    }

    private static boolean isMark(int cp) {
        int t = Character.getType(cp);
        return t == Character.NON_SPACING_MARK || t == Character.ENCLOSING_MARK || t == Character.COMBINING_SPACING_MARK;
    }

    /**
     * {@code unicode-bidi} の値が内容の前に置く書式文字（CSS Writing Modes 3 §2.4.2）。{@code embed} は LRE/RLE、{@code isolate} は
     * LRI/RLI、{@code bidi-override} は LRO/RLO、{@code isolate-override} は両方、{@code plaintext} は FSI。向きは {@code direction}。
     */
    public static String opening(String unicodeBidi, boolean rtl) {
        return switch (unicodeBidi) {
            case "embed" -> rtl ? "\u202B" : "\u202A";
            case "isolate" -> rtl ? "\u2067" : "\u2066";
            case "bidi-override" -> rtl ? "\u202E" : "\u202D";
            case "isolate-override" -> rtl ? "\u2067\u202E" : "\u2066\u202D";
            case "plaintext" -> "\u2068";
            default -> "";
        };
    }

    /** {@link #opening} と対になる、内容の後に置く書式文字（PDF・PDI）。 */
    public static String closing(String unicodeBidi) {
        return switch (unicodeBidi) {
            case "embed", "bidi-override" -> "\u202C";
            case "isolate", "plaintext" -> "\u2069";
            case "isolate-override" -> "\u202C\u2069";
            default -> "";
        };
    }

    /** 分離の書式文字を、同じ長さの埋め込みの書式文字へ写す（{@link Bidi} が分離を知らないため）。 */
    private static String embeddingsForIsolates(String text) {
        StringBuilder sb = null;
        for (int i = 0, n = text.length(); i < n; i++) {
            char c = text.charAt(i);
            char m = switch (c) {
                case 0x2066 -> 0x202A;
                case 0x2067 -> 0x202B;
                case 0x2068 -> firstStrongIsRtl(text, i + 1) ? (char) 0x202B : (char) 0x202A;
                case 0x2069 -> 0x202C;
                default -> c;
            };
            if (m != c) {
                if (sb == null) sb = new StringBuilder(text);
                sb.setCharAt(i, m);
            }
        }
        return sb == null ? text : sb.toString();
    }

    /** {@code from} 以降（対の PDI まで。入れ子の分離の中は飛ばす）の最初の強い文字が右から左か。 */
    private static boolean firstStrongIsRtl(String text, int from) {
        int depth = 0;
        for (int i = from; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 0x2066 || cp == 0x2067 || cp == 0x2068) { depth++; continue; }
            if (cp == 0x2069) { if (depth == 0) return false; depth--; continue; }
            if (depth > 0) continue;
            byte d = Character.getDirectionality(cp);
            if (d == Character.DIRECTIONALITY_LEFT_TO_RIGHT) return false;
            if (d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) return true;
        }
        return false;
    }

    private static int mirror(int cp) {
        return switch (cp) {
            case '(' -> ')';
            case ')' -> '(';
            case '[' -> ']';
            case ']' -> '[';
            case '{' -> '}';
            case '}' -> '{';
            case '<' -> '>';
            case '>' -> '<';
            case '«' -> '»';
            case '»' -> '«';
            default -> cp;
        };
    }
}
