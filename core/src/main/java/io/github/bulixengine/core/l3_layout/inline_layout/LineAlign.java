package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l1_base.text.BidiText;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 行の揃え（Engine v3 BX-181。CSS Text 3 §7）。容器のスタイルから 1 回だけ作る不変の値で、行ごとに
 * 「折り返した行」か「最終行（強制改行の前の行を含む）」かで {@code text-align} / {@code text-align-last} を選ぶ。
 *
 * <ul>
 *   <li>{@code start} / {@code end} は容器の {@code direction} で左右に直す。{@code match-parent} は算出値の段階で親の値と向きから
 *       {@code left} / {@code right} に解いてあり（{@code ValueComputer}。CSS Text 3 §7.1）、ここへは来ない。</li>
 *   <li>{@code justify}: 行の余りを、揃えの機会（語の後ろの空白・CJK の字の間、{@code text-justify: inter-character} なら
 *       文字の間すべて）に等しく配る。文字片を機会ごとに割って位置をずらした新しい片の列を返す（断片は不変のまま）。</li>
 * </ul>
 */
public record LineAlign(TextAlign normal, boolean justifyNormal, TextAlign last, boolean justifyLast, Mode mode, boolean rtl) {

    enum Mode { AUTO, NONE, INTER_WORD, INTER_CHARACTER }

    static LineAlign of(Style container) {
        boolean rtl = rtl(container);
        TextAlign specified = container.inherited.textAlign;
        if (specified == null) specified = TextAlign.START;
        TextAlign physical = specified.physical(rtl);
        Mode mode = mode(container.inherited.textJustify);
        boolean justify = specified == TextAlign.JUSTIFY && mode != Mode.NONE;
        io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.TextAlignLast l = container.inherited.textAlignLast;
        TextAlign last;
        boolean justifyLast;
        if (l == null || l == io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.TextAlignLast.AUTO) {
            last = physical;
            justifyLast = false;
        } else if (l == io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.TextAlignLast.JUSTIFY) {
            last = TextAlign.START.physical(rtl);
            justifyLast = mode != Mode.NONE;
        } else {
            TextAlign k = l.align();
            last = k == null ? physical : k.physical(rtl);
            justifyLast = false;
        }
        return new LineAlign(physical, justify, last, justifyLast, mode, rtl);
    }

    public static boolean rtl(Style st) {
        return st.inherited.direction == io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.Direction.RTL;
    }

    private static Mode mode(io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.TextJustify v) {
        return switch (v == null ? io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.TextJustify.AUTO : v) {
            case NONE -> Mode.NONE;
            case INTER_WORD -> Mode.INTER_WORD;
            case INTER_CHARACTER -> Mode.INTER_CHARACTER;
            case AUTO, RUBY -> Mode.AUTO;
        };
    }

    /**
     * 行の左端からのずれ（{@code soft} は折り返した行）。両端揃えの行は 0。入らない行（{@code width > lineW}）は揃えに依らず始めに揃え、
     * 終わりの側へはみ出す（CSS Text 3 §7.1。rtl なら左へはみ出すので負。BX-345 ⑦。以前は揃えを 0 で止め、rtl の行も右へはみ出した）。
     */
    float offset(boolean soft, float lineW, float width) {
        if (width > lineW) return rtl ? lineW - width : 0;
        TextAlign a = soft ? normal : last;
        if (a == TextAlign.CENTER) return LayoutUnit.share(lineW - width, 2);
        if (a == TextAlign.RIGHT) return lineW - width;
        return 0;
    }

    boolean justifies(boolean soft) {
        return soft ? justifyNormal : justifyLast;
    }

    /**
     * 両端揃え: {@code pieces}（左から順、{@code gapAt[i]} は片 {@code i} の前の畳まれた空白の始まりの x。無ければ NaN）を揃えの機会
     * ごとに割り、余り {@code extra} を機会の数で等分してずらした片の列を返す。機会の位置は前に空白があればその始まり、無ければ前の片の
     * 終わり。{@code xs}（原子の左端・インライン要素の箱の端）は、その位置以前の機会の数だけずらす（書き換える）。{@code rightEdge[i]} の
     * 端（箱の終了端）は、その位置より厳密に前の機会だけ（{@code </span> }の後ろの空白は箱の外）。機会が無ければ null（揃えない）。
     * 行の終わりの端（右から左の段落なら左）に続く空白だけの小片の前は機会に数えない（ぶら下がる字は揃えに加わらず、{@code break-spaces} の
     * 行末の空白も伸ばさない。CSS Text 3 §4.1.3。BX-345 ⑫⑲）。
     */
    Justified justify(LinePiece[] pieces, boolean[] rtl, float[] gapAt, float extra, float[] xs, boolean[] rightEdge, LayoutSession s) {
        if (extra <= 0.01f || pieces.length == 0) return null;
        List<LinePiece> segs = new ArrayList<>(pieces.length * 2);
        List<Float> gap = new ArrayList<>(pieces.length * 2);
        boolean[] segRtl = null; // 小片の印（片の印を写す。右から左の片が無ければ null）
        for (int i = 0; i < pieces.length; i++) {
            int from = segs.size();
            boolean r = rtl != null && rtl[i];
            split(pieces[i], r, gapAt[i], segs, gap, s);
            if (r) {
                if (segRtl == null) segRtl = new boolean[pieces.length * 4];
                if (segRtl.length < segs.size()) segRtl = Arrays.copyOf(segRtl, segs.size() * 2);
                Arrays.fill(segRtl, from, segs.size(), true);
            }
        }
        int n = segs.size();
        if (segRtl != null) segRtl = Arrays.copyOf(segRtl, n);
        boolean[] opp = new boolean[n]; // opp[i]: 片 i と i+1 の間が機会か
        int count = 0;
        for (int i = 0; i + 1 < n; i++) {
            if (opportunity(segs.get(i), segs.get(i + 1), segRtl != null && segRtl[i], segRtl != null && segRtl[i + 1],
                    !Float.isNaN(gap.get(i + 1)))) {
                opp[i] = true;
                count++;
            }
        }
        for (int i = 0; i + 1 < n && blank(segs.get(this.rtl ? i : n - 1 - i)); i++) {
            int o = this.rtl ? i : n - 2 - i;
            if (opp[o]) count--;
            opp[o] = false;
        }
        if (count == 0) return null;
        float each = extra / count;
        LinePiece[] out = new LinePiece[n];
        float acc = 0;
        float[] oppEnd = new float[count];
        int k = 0;
        for (int i = 0; i < n; i++) {
            LinePiece p = segs.get(i);
            out[i] = p.at(p.start(), p.end(), LayoutUnit.snap(p.x() + acc), p.width());
            if (opp[i]) {
                acc += each;
                float g = gap.get(i + 1);
                oppEnd[k++] = Float.isNaN(g) ? p.x() + p.width() : g;
            }
        }
        for (int a = 0; a < xs.length; a++) {
            float shift = 0;
            for (float e : oppEnd) if (rightEdge[a] ? e < xs[a] - 0.01f : e <= xs[a] + 0.01f) shift += each;
            xs[a] = LayoutUnit.snap(xs[a] + shift);
        }
        return new Justified(out, segRtl);
    }

    /** 両端揃えで割った片と、その右から左の印（{@code LineFragment#rtl}。無ければ null）。 */
    record Justified(LinePiece[] pieces, boolean[] rtl) { }

    /**
     * 片を折り返しの機会（UAX #14）と語の区切りの字（{@link #wordSeparator}。割れない {@code &nbsp;} を含む）の後ろで割る。最後の小片は
     * 片の幅の残りで終える（{@code letter-spacing} の差し引きを保つ）。
     * 右から左の片（BX-308 ①）は論理の順の最初の語を右の端に置き、小片を左から順に並べ直す（片の前の空白は最も左の小片の前）。
     */
    private static void split(LinePiece p, boolean rtl, float gapAt, List<LinePiece> out, List<Float> gap,
                              LayoutSession s) {
        BoxNode box = p.text();
        String t = box.text;
        Style st = box.style;
        FontFace face = s.face(st);
        FontStyle fs = st.facts.fontStyle;
        int from = out.size();
        float used = 0;
        for (int i = p.start(); i < p.end(); ) {
            int b = InlineFlow.nextBreak(t, i, p.end(), st.facts.wordBreak, st.facts.lineBreak);
            for (int j = i; j < b - 1; j++) {
                if (wordSeparator(t.charAt(j))) { // 割れない語の区切り（&nbsp; ほか）の後ろも揃えの機会（BX-345 ⑫）
                    b = j + 1;
                    break;
                }
            }
            String sub = t.substring(i, b);
            float w = b == p.end() ? p.width() - used
                    : face.advance(rtl ? BidiText.visualRun(sub, true) : sub, fs);
            out.add(p.at(i, b, rtl ? p.x() + p.width() - used - w : p.x() + used, w));
            gap.add(Float.NaN);
            used += w;
            i = b;
        }
        if (rtl) Collections.reverse(out.subList(from, out.size()));
        if (out.size() > from) gap.set(from, gapAt);
    }

    /** 空白だけの小片か（改行しない空白は数えない）。 */
    private static boolean blank(LinePiece p) {
        String t = p.text().text;
        for (int i = p.start(); i < p.end(); i++) if (!TextRun.breakSpace(t.charAt(i))) return false;
        return true;
    }

    private boolean opportunity(LinePiece a, LinePiece b, boolean aRtl, boolean bRtl, boolean spaceBetween) {
        if (mode == Mode.NONE) return false;
        String at = a.text().text, bt = b.text().text;
        // 向き合う字（右から左の片は論理の順の最初の字が左の端・最後の字が右の端。BX-308 ①）と、論理の順で前の語の後ろの空白
        char aEdge = aRtl ? at.charAt(a.start()) : at.charAt(a.end() - 1);
        char bEdge = bRtl ? bt.charAt(b.end() - 1) : bt.charAt(b.start());
        if (spaceBetween || (aRtl ? bRtl && wordSeparator(bEdge) : wordSeparator(aEdge))) return true;
        if (mode == Mode.INTER_WORD) return false;
        if (mode == Mode.INTER_CHARACTER) return true;
        return cjk(aEdge) || cjk(bEdge);
    }

    /**
     * 両端揃えの語の区切りの字（CSS Text 3 §7.3.1 の word-separator character のうち BMP の U+0020・U+00A0・U+1361）。
     * {@code &nbsp;} は折り返しの機会ではないが揃えの機会で、以前は機会の判定だけが数えて片を割らなかったので、{@code &nbsp;} で
     * 語を繋いだ行が両端揃えで伸びなかった（BX-345 ⑫。WPT css-text/text-align の {@code *-last-*} 20 本）。
     */
    private static boolean wordSeparator(char c) {
        return c == ' ' || c == '\u00A0' || c == '\u1361';
    }

    private static boolean cjk(char c) {
        return (c >= 0x2E80 && c <= 0x9FFF) || (c >= 0xAC00 && c <= 0xD7AF) || (c >= 0xF900 && c <= 0xFAFF) || (c >= 0xFF00 && c <= 0xFFEF);
    }
}
