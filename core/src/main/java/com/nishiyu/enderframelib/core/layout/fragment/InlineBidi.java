package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords.UnicodeBidi;
import com.nishiyu.enderframelib.core.text.BidiText;
import com.nishiyu.enderframelib.core.text.model.BidiFormat;

/**
 * インライン整形の文脈（IFC）全体の双方向の段（UAX #9 の段落。CSS Writing Modes 3 §2.4。M8-6 ①）。1 回の整形の間だけの不変の値で、
 * 行を組む側（{@link InlineLineBuilder}）が行の片・原子・空白に段を付け、行を閉じるときに {@link BidiLine} が並べ替える。
 *
 * <p>段落の文字列は、組む区間の外も含めた内容を項目の列（{@link InlineItems}）の順に並べたもの: 文字の節はその文字、インライン水準の原子は U+FFFC（中立）、
 * {@code <br>} は改行（段落の区切り）、行を割るブロックは U+2029。インライン要素の {@code unicode-bidi} は内容の前後の書式文字
 * （{@link BidiText#opening}）にし、ブロックコンテナ自身の {@code bidi-override}/{@code isolate-override} は内容全体を包む匿名のインラインとして
 * 上書きの書式文字で包む。{@code plaintext} のブロックは段落ごとに最初の強い文字で基底の向きを決める。</p>
 *
 * <p>右から左の文字も書式文字も無く、容器が {@code direction: ltr} で、右から左の埋め込みを作る要素も無い内容（ほとんどの文書）は
 * 段を求めず null（行は論理の順のまま。費用は文字の走査 1 回）。</p>
 */
final class InlineBidi {
    private final String text;
    private final byte[] levels;
    /** 項目ごとの段落での位置（文字の節・原子はその字、インライン要素の開始は内容の始まり。他は -1）。 */
    private final int[] offsets;
    /** 段落の基底の段（容器の {@code direction}。{@code plaintext} は最初の段落の向き）。 */
    final byte base;

    private InlineBidi(String text, byte[] levels, int[] offsets, byte base) {
        this.text = text;
        this.levels = levels;
        this.offsets = offsets;
        this.base = base;
    }

    /** 項目の列 {@code items} を内容に持つ容器 {@code container} の段。並べ替えの要らない内容は null。 */
    static InlineBidi of(InlineItems items, Style container) {
        boolean rtl = LineAlign.rtl(container);
        if (!rtl && !needed(items)) return null;
        StringBuilder sb = new StringBuilder();
        int[] offsets = new int[items.size];
        UnicodeBidi ub = container.rare.unicodeBidi;
        // ブロックの上書きは内容全体を包む匿名のインラインに効く（埋め込み・分離はブロックが段落を作るので効かない。CSS Writing Modes 3 §2.2）
        String wrap = ub == UnicodeBidi.BIDI_OVERRIDE || ub == UnicodeBidi.ISOLATE_OVERRIDE ? "bidi-override" : "normal";
        sb.append(BidiText.opening(wrap, rtl));
        Reopen reopen = new Reopen();
        reopen.push(BidiText.opening(wrap, rtl), BidiText.closing(wrap));
        for (int i = 0; i < items.size; i++) {
            BoxNode n = items.box(i);
            offsets[i] = -1;
            switch (items.kind(i)) {
                case InlineItems.TEXT -> {
                    offsets[i] = sb.length();
                    for (int nl = n.text.indexOf('\n'); nl >= 0; nl = n.text.indexOf('\n', nl + 1)) reopen.at(sb.length() + nl);
                    sb.append(n.text);
                }
                case InlineItems.SPLIT -> sb.append(' ');
                case InlineItems.BREAK -> {
                    reopen.at(sb.length());
                    sb.append('\n');
                }
                case InlineItems.ATOM -> {
                    offsets[i] = sb.length();
                    sb.append(InlineFlow.ATOM_CHAR);
                }
                case InlineItems.OPEN -> {
                    String open = BidiText.opening(mode(n), LineAlign.rtl(n.style));
                    sb.append(open);
                    reopen.push(open, BidiText.closing(mode(n)));
                    offsets[i] = sb.length();
                }
                case InlineItems.CLOSE -> {
                    sb.append(BidiText.closing(mode(n)));
                    reopen.pop();
                }
                default -> { } // 流れの外の箱・<wbr> は段落に字を置かない
            }
        }
        sb.append(BidiText.closing(wrap));
        String text = sb.toString();
        byte[] levels = reopen.levels(text, ub == UnicodeBidi.PLAINTEXT ? null : Boolean.valueOf(rtl));
        if (levels == null) {
            if (!rtl || ub == UnicodeBidi.PLAINTEXT) return null;
            // 右から左の段落の中が全て左から右（段 2）: 字の順は変わらないが、字下げ・箱の縁は行の右（始め）から置く
            levels = new byte[text.length()];
            java.util.Arrays.fill(levels, (byte) 2);
        }
        byte base = rtl ? (byte) 1 : 0;
        if (ub == UnicodeBidi.PLAINTEXT) base = firstStrongRtl(text) ? (byte) 1 : 0;
        return new InlineBidi(text, levels, offsets, base);
    }

    /**
     * 段落の区切り（保った改行・{@code <br>}）をまたいで続く埋め込み・上書き・分離。UAX #9 は段落の終わりで書式文字の効き目を切る（X8）が、
     * CSS の要素の {@code unicode-bidi} は要素の内容の全体に効く（CSS Writing Modes 3 §2.4）ので、段を求める文字列では区切りの前で開いている
     * 書式文字を閉じ、後ろで開き直す（M8-16 ⑬。以前は {@code pre-wrap} の {@code bidi-override} が 2 段落目から効かなかった）。段は元の
     * 文字列の位置へ写して返す（項目の位置・行の片の位置は元の文字列のまま）。
     */
    private static final class Reopen {
        private final java.util.ArrayList<String> opens = new java.util.ArrayList<>(), closes = new java.util.ArrayList<>();
        /** 区切りの位置と、その位置で閉じる文字列・開き直す文字列（開いている書式文字が無ければ記録しない）。 */
        private final java.util.ArrayList<Break> breaks = new java.util.ArrayList<>();

        private record Break(int at, String close, String open) { }

        void push(String open, String close) {
            opens.add(open);
            closes.add(close);
        }

        void pop() {
            if (opens.isEmpty()) return;
            opens.remove(opens.size() - 1);
            closes.remove(closes.size() - 1);
        }

        /** 段落の文字列の位置 {@code at} に段落の区切りを置く。 */
        void at(int at) {
            StringBuilder close = new StringBuilder(), open = new StringBuilder();
            for (int i = opens.size() - 1; i >= 0; i--) close.append(closes.get(i));
            for (String o : opens) open.append(o);
            if (open.length() > 0) breaks.add(new Break(at, close.toString(), open.toString()));
        }

        byte[] levels(String text, Boolean baseRtl) {
            if (breaks.isEmpty()) return BidiText.levels(text, baseRtl);
            StringBuilder sb = new StringBuilder(text.length() + breaks.size() * 8);
            int[] map = new int[text.length()];
            int from = 0;
            for (Break b : breaks) {
                int at = b.at();
                for (int i = from; i < at; i++) {
                    map[i] = sb.length();
                    sb.append(text.charAt(i));
                }
                sb.append(b.close());
                map[at] = sb.length();
                sb.append(text.charAt(at));
                sb.append(b.open());
                from = at + 1;
            }
            for (int i = from; i < text.length(); i++) {
                map[i] = sb.length();
                sb.append(text.charAt(i));
            }
            byte[] expanded = BidiText.levels(sb.toString(), baseRtl);
            if (expanded == null) return null;
            byte[] out = new byte[text.length()];
            for (int i = 0; i < out.length; i++) out[i] = expanded[map[i]];
            return out;
        }
    }

    private static String mode(BoxNode n) {
        UnicodeBidi ub = n.style.rare.unicodeBidi;
        return ub == null ? "normal" : ub.cssName();
    }

    /** 右から左の文字・書式文字、または右から左の埋め込みを作るインライン要素があるか。 */
    private static boolean needed(InlineItems items) {
        for (int i = 0; i < items.size; i++) {
            BoxNode k = items.box(i);
            switch (items.kind(i)) {
                case InlineItems.TEXT -> {
                    if (BidiText.hasRtl(k.text) || BidiFormat.has(k.text)) return true;
                }
                case InlineItems.OPEN -> {
                    if (LineAlign.rtl(k.style) && k.style.rare.unicodeBidi != null && k.style.rare.unicodeBidi != UnicodeBidi.NORMAL) return true;
                }
                default -> { }
            }
        }
        return false;
    }

    private static boolean firstStrongRtl(String text) {
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            byte d = Character.getDirectionality(cp);
            if (d == Character.DIRECTIONALITY_LEFT_TO_RIGHT) return false;
            if (d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) return true;
        }
        return false;
    }

    /** 項目 {@code item}（文字の節・原子・インライン要素の内容の始まり）の段落での位置。段落に無ければ -1。 */
    int offset(int item) {
        return offsets[item];
    }

    /** 段落の位置 {@code at} の段（範囲の外は基底の段）。 */
    byte at(int at) {
        return at < 0 || at >= levels.length ? base : levels[at];
    }

    /**
     * 段落の位置 {@code at} より前で最初の、書式文字でない字の段（要素の境目の前の畳まれた空白・原子の前の空白の段。書式文字の段は
     * 並べ替えに使わない）。前に字が無ければ基底の段。
     */
    byte before(int at) {
        for (int i = Math.min(at, text.length()) - 1; i >= 0; i--) {
            if (!BidiFormat.is(text.charAt(i))) return levels[i];
        }
        return base;
    }

    /**
     * 段落の位置 {@code o} から始まる文字の節 {@code t} の、{@code from} から始まる段の続く範囲の終わり（{@code to} まで）。書式文字は前後の
     * 範囲に含める（行を組む側の片の割り方と {@link TextRun.Metrics#advance} の測り方が同じ範囲を使う）。
     */
    int runEnd(String t, int o, int from, int to) {
        int i = firstStrong(t, from, to); // 先頭の書式文字の連なりは範囲に含める
        byte lv = at(o + i);
        int b = i + 1;
        while (b < to && (at(o + b) == lv || BidiFormat.is(t.charAt(b)))) b++;
        return b;
    }

    /** 段落の位置 {@code o} から始まる文字の節 {@code t} の {@code [from, to)} の範囲の段（最初の書式文字でない字の段）。 */
    byte runLevel(String t, int o, int from, int to) {
        return at(o + firstStrong(t, from, to));
    }

    private static int firstStrong(String t, int from, int to) {
        int i = from;
        while (i < to - 1 && BidiFormat.is(t.charAt(i))) i++;
        return i;
    }

    /** 段落の位置 {@code o} から始まる文字の節の {@code [from, to)} の字が全て段 {@code level} か（書式文字は数えない）。 */
    boolean uniform(int o, int from, int to, byte level) {
        if (o < 0) return level == base;
        for (int i = from; i < to; i++) {
            if (levels[o + i] != level && !BidiFormat.is(this.text.charAt(o + i))) return false;
        }
        return true;
    }
}
