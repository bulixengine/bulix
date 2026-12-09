package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords.UnicodeBidi;
import com.nishiyu.enderframelib.core.text.BidiText;
import com.nishiyu.enderframelib.core.text.model.BidiFormat;

import java.util.IdentityHashMap;
import java.util.List;

/**
 * インライン整形の文脈（IFC）全体の双方向の段（UAX #9 の段落。CSS Writing Modes 3 §2.4。M8-6 ①）。1 回の整形の間だけの不変の値で、
 * 行を組む側（{@link InlineLineBuilder}）が行の片・原子・空白に段を付け、行を閉じるときに {@link BidiLine} が並べ替える。
 *
 * <p>段落の文字列は、組む区間の外も含めた内容を文書の順に並べたもの: 文字の節はその文字、インライン水準の原子は U+FFFC（中立）、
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
    private final IdentityHashMap<BoxNode, Integer> offsets;
    /** 段落の基底の段（容器の {@code direction}。{@code plaintext} は最初の段落の向き）。 */
    final byte base;

    private InlineBidi(String text, byte[] levels, IdentityHashMap<BoxNode, Integer> offsets, byte base) {
        this.text = text;
        this.levels = levels;
        this.offsets = offsets;
        this.base = base;
    }

    /** {@code kids} を内容に持つ容器 {@code container} の段。並べ替えの要らない内容は null。 */
    static InlineBidi of(List<BoxNode> kids, Style container) {
        boolean rtl = LineAlign.rtl(container);
        if (!rtl && !needed(kids)) return null;
        StringBuilder sb = new StringBuilder();
        IdentityHashMap<BoxNode, Integer> offsets = new IdentityHashMap<>();
        UnicodeBidi ub = container.rare.unicodeBidi;
        // ブロックの上書きは内容全体を包む匿名のインラインに効く（埋め込み・分離はブロックが段落を作るので効かない。CSS Writing Modes 3 §2.2）
        String wrap = ub == UnicodeBidi.BIDI_OVERRIDE || ub == UnicodeBidi.ISOLATE_OVERRIDE ? "bidi-override" : "normal";
        sb.append(BidiText.opening(wrap, rtl));
        for (BoxNode k : kids) walk(k, sb, offsets);
        sb.append(BidiText.closing(wrap));
        String text = sb.toString();
        byte[] levels = BidiText.levels(text, ub == UnicodeBidi.PLAINTEXT ? null : Boolean.valueOf(rtl));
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

    /** 右から左の文字・書式文字、または右から左の埋め込みを作るインライン要素があるか。 */
    private static boolean needed(List<BoxNode> kids) {
        for (int i = 0, n = kids.size(); i < n; i++) if (needed(kids.get(i))) return true;
        return false;
    }

    private static boolean needed(BoxNode k) {
        if (k.kind == BoxKind.TEXT) return BidiText.hasRtl(k.text) || BidiFormat.has(k.text);
        if (!InlineSegment.descends(k)) return false;
        if (LineAlign.rtl(k.style) && k.style.rare.unicodeBidi != null && k.style.rare.unicodeBidi != UnicodeBidi.NORMAL) return true;
        for (int i = 0, c = k.flow.size(); i < c; i++) if (needed(k.flow.get(i))) return true;
        return false;
    }

    /** {@link InlineLineBuilder#add} と同じ規則で内容を辿り、段落の文字列を作る。 */
    private static void walk(BoxNode n, StringBuilder sb, IdentityHashMap<BoxNode, Integer> offsets) {
        switch (n.kind) {
            case NONE -> { }
            case TEXT -> {
                offsets.put(n, sb.length());
                sb.append(n.text);
            }
            case CONTENTS -> {
                for (int i = 0, c = n.flow.size(); i < c; i++) walk(n.flow.get(i), sb, offsets);
            }
            default -> {
                if (OutOfFlow.is(n) || InlineFlow.isWordBreakOpportunity(n)) return;
                if (InlineSegment.splits(n)) {
                    sb.append(' ');
                } else if (InlineFlow.isBreak(n)) {
                    sb.append('\n');
                } else if (n.kind.atomicInline()) {
                    offsets.put(n, sb.length());
                    sb.append(InlineFlow.ATOM_CHAR);
                } else {
                    UnicodeBidi ub = n.style.rare.unicodeBidi;
                    String mode = ub == null ? "normal" : ub.cssName();
                    sb.append(BidiText.opening(mode, LineAlign.rtl(n.style)));
                    offsets.put(n, sb.length());
                    for (int i = 0, c = n.flow.size(); i < c; i++) walk(n.flow.get(i), sb, offsets);
                    sb.append(BidiText.closing(mode));
                }
            }
        }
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

    /** 文字の節（または原子・インライン要素の内容の始まり）の段落での位置。段落に無ければ -1。 */
    int offset(BoxNode n) {
        Integer o = offsets.get(n);
        return o == null ? -1 : o;
    }

    /** 段落の位置 {@code at} の段（範囲の外は基底の段）。 */
    byte at(int at) {
        return at < 0 || at >= levels.length ? base : levels[at];
    }

    /** 文字の節 {@code text} の {@code i} 番目の字の段。 */
    byte text(BoxNode text, int i) {
        int o = offset(text);
        return o < 0 ? base : at(o + i);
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
     * 文字の節 {@code text} の {@code from} から始まる段の続く範囲の終わり（{@code to} まで）。書式文字は前後の範囲に含める（行を組む側の
     * 片の割り方と {@link TextRun.Metrics#advance} の測り方が同じ範囲を使う）。
     */
    int runEnd(BoxNode text, int from, int to) {
        String t = text.text;
        int i = firstStrong(t, from, to); // 先頭の書式文字の連なりは範囲に含める
        byte lv = text(text, i);
        int b = i + 1;
        while (b < to && (text(text, b) == lv || BidiFormat.is(t.charAt(b)))) b++;
        return b;
    }

    /** {@code [from, to)} の範囲の段（最初の書式文字でない字の段。全て書式文字なら最初の字の段）。 */
    byte runLevel(BoxNode text, int from, int to) {
        return text(text, firstStrong(text.text, from, to));
    }

    private static int firstStrong(String t, int from, int to) {
        int i = from;
        while (i < to - 1 && BidiFormat.is(t.charAt(i))) i++;
        return i;
    }

    /** 文字の節 {@code text} の {@code [from, to)} の字が全て段 {@code level} か（書式文字は数えない）。 */
    boolean uniform(BoxNode text, int from, int to, byte level) {
        int o = offset(text);
        if (o < 0) return level == base;
        for (int i = from; i < to; i++) {
            if (levels[o + i] != level && !BidiFormat.is(this.text.charAt(o + i))) return false;
        }
        return true;
    }
}
