package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.css.model.TextAlign;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;
import com.nishiyu.enderframelib.core.text.model.FontFace;
import com.nishiyu.enderframelib.core.text.model.FontStyle;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 行の揃え（Engine v3 M2b-1。CSS Text 3 §7）。容器のスタイルから 1 回だけ作る不変の値で、行ごとに
 * 「折り返した行」か「最終行（強制改行の前の行を含む）」かで {@code text-align} / {@code text-align-last} を選ぶ。
 *
 * <ul>
 *   <li>{@code start} / {@code end} は容器の {@code direction} で左右に直す。{@code match-parent} は算出値の段階で親の値と向きから
 *       {@code left} / {@code right} に解いてあり（{@code ValueComputer}。CSS Text 3 §7.1）、ここへは来ない。</li>
 *   <li>{@code justify}: 行の余りを、揃えの機会（語の後ろの空白・CJK の字の間、{@code text-justify: inter-character} なら
 *       文字の間すべて）に等しく配る。文字片を機会ごとに割って位置をずらした新しい片の列を返す（断片は不変のまま）。</li>
 * </ul>
 */
record LineAlign(TextAlign normal, boolean justifyNormal, TextAlign last, boolean justifyLast, Mode mode) {

    enum Mode { AUTO, NONE, INTER_WORD, INTER_CHARACTER }

    static LineAlign of(Style container) {
        boolean rtl = rtl(container);
        TextAlign specified = container.inherited.textAlign;
        if (specified == null) specified = TextAlign.START;
        TextAlign physical = specified.physical(rtl);
        Mode mode = mode(container.inherited.textJustify);
        boolean justify = specified == TextAlign.JUSTIFY && mode != Mode.NONE;
        com.nishiyu.enderframelib.core.css.model.PropertyKeywords.TextAlignLast l = container.inherited.textAlignLast;
        TextAlign last;
        boolean justifyLast;
        if (l == null || l == com.nishiyu.enderframelib.core.css.model.PropertyKeywords.TextAlignLast.AUTO) {
            last = physical;
            justifyLast = false;
        } else if (l == com.nishiyu.enderframelib.core.css.model.PropertyKeywords.TextAlignLast.JUSTIFY) {
            last = TextAlign.START.physical(rtl);
            justifyLast = mode != Mode.NONE;
        } else {
            TextAlign k = CssKeywords.parse(TextAlign.class, l.cssName());
            last = k == null ? physical : k.physical(rtl);
            justifyLast = false;
        }
        return new LineAlign(physical, justify, last, justifyLast, mode);
    }

    static boolean rtl(Style st) {
        return st.inherited.direction == com.nishiyu.enderframelib.core.css.model.PropertyKeywords.Direction.RTL;
    }

    private static Mode mode(com.nishiyu.enderframelib.core.css.model.PropertyKeywords.TextJustify v) {
        return switch (v == null ? com.nishiyu.enderframelib.core.css.model.PropertyKeywords.TextJustify.AUTO : v) {
            case NONE -> Mode.NONE;
            case INTER_WORD -> Mode.INTER_WORD;
            case INTER_CHARACTER -> Mode.INTER_CHARACTER;
            case AUTO, RUBY -> Mode.AUTO;
        };
    }

    /** 行の左端からのずれ（{@code soft} は折り返した行）。両端揃えの行は 0。 */
    float offset(boolean soft, float lineW, float width) {
        TextAlign a = soft ? normal : last;
        if (a == TextAlign.CENTER) return Math.max(0, (lineW - width) / 2f);
        if (a == TextAlign.RIGHT) return Math.max(0, lineW - width);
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
     */
    LineFragment.Piece[] justify(LineFragment.Piece[] pieces, float[] gapAt, float extra, float[] xs, boolean[] rightEdge, LayoutSession s) {
        if (extra <= 0.01f || pieces.length == 0) return null;
        List<LineFragment.Piece> segs = new ArrayList<>(pieces.length * 2);
        List<Float> gap = new ArrayList<>(pieces.length * 2);
        for (int i = 0; i < pieces.length; i++) split(pieces[i], gapAt[i], segs, gap, s);
        int n = segs.size();
        boolean[] opp = new boolean[n]; // opp[i]: 片 i と i+1 の間が機会か
        int count = 0;
        for (int i = 0; i + 1 < n; i++) {
            if (opportunity(segs.get(i), segs.get(i + 1), !Float.isNaN(gap.get(i + 1)))) {
                opp[i] = true;
                count++;
            }
        }
        if (count == 0) return null;
        float each = extra / count;
        LineFragment.Piece[] out = new LineFragment.Piece[n];
        float acc = 0;
        float[] oppEnd = new float[count];
        int k = 0;
        for (int i = 0; i < n; i++) {
            LineFragment.Piece p = segs.get(i);
            out[i] = new LineFragment.Piece(p.text(), p.start(), p.end(), LayoutUnit.snap(p.x() + acc), p.width(), p.dy());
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
        return out;
    }

    /** 片を折り返しの機会（UAX #14）ごとに割る。最後の小片は片の幅の残りで終える（{@code letter-spacing} の差し引きを保つ）。 */
    private static void split(LineFragment.Piece p, float gapAt, List<LineFragment.Piece> out, List<Float> gap, LayoutSession s) {
        BoxNode box = p.text();
        String t = box.text;
        Style st = box.style;
        FontFace face = s.face(st);
        FontStyle fs = st.facts.fontStyle;
        float x = p.x(), end = p.x() + p.width();
        boolean first = true;
        for (int i = p.start(); i < p.end(); ) {
            int b = InlineFlow.nextBreak(t, i, p.end(), st.facts.wordBreak);
            float w = b == p.end() ? end - x : face.advance(t.substring(i, b), fs);
            out.add(new LineFragment.Piece(box, i, b, x, w, p.dy()));
            gap.add(first ? gapAt : Float.NaN);
            first = false;
            x += w;
            i = b;
        }
    }

    private boolean opportunity(LineFragment.Piece a, LineFragment.Piece b, boolean spaceBetween) {
        if (mode == Mode.NONE) return false;
        String at = a.text().text, bt = b.text().text;
        char last = at.charAt(a.end() - 1);
        if (spaceBetween || last == ' ' || last == ' ') return true;
        if (mode == Mode.INTER_WORD) return false;
        if (mode == Mode.INTER_CHARACTER) return true;
        return cjk(last) || cjk(bt.charAt(b.start()));
    }

    private static boolean cjk(char c) {
        return (c >= 0x2E80 && c <= 0x9FFF) || (c >= 0xAC00 && c <= 0xD7AF) || (c >= 0xF900 && c <= 0xFAFF) || (c >= 0xFF00 && c <= 0xFFEF);
    }
}
