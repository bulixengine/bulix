package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;
import com.nishiyu.enderframelib.core.css.TextOrientation;
import com.nishiyu.enderframelib.core.css.WritingModes;
import com.nishiyu.enderframelib.core.text.BidiText;
import com.nishiyu.enderframelib.core.text.model.FontFace;
import com.nishiyu.enderframelib.core.text.model.FontStyle;
import com.nishiyu.enderframelib.core.text.model.WhiteSpace;
import com.nishiyu.enderframelib.core.text.model.LineBreak;
import com.nishiyu.enderframelib.core.text.model.WordBreak;

/**
 * 文字の節 1 つの走査（Engine v3 M2b-1）。行を組む側（{@link InlineLineBuilder}）と内在サイズを測る側（{@link InlineMeasure}）が
 * 同じ規則で文字を割るよう、割り方をここ 1 か所に置く。走査は状態を持たず、割った単位を {@link Sink} へ順に渡す。
 *
 * <ul>
 *   <li>改行を保つ {@code white-space}（{@code pre} 系・{@code pre-line}）は改行で区間に割り、区間の間で {@link Sink#forcedBreak}。</li>
 *   <li>空白を畳む型（{@code normal} / {@code nowrap} / {@code pre-line}）: 前後の空白は {@link Sink#space}（次の語との間の空き）、
 *       中は折り返しの機会（UAX #14）ごとの語。{@code nowrap} は区間全体で 1 語。</li>
 *   <li>空白を保つ型（{@code pre} / {@code pre-wrap} / {@code break-spaces}）: タブは {@link Sink#tab}（位置で幅が決まる）。
 *       {@code pre} はタブの間を 1 語、{@code pre-wrap} は機会ごとの語で後ろの空白は行末にぶら下がる（{@code hang}）、
 *       {@code break-spaces} は語と空白 1 つずつを別の単位にし、空白も幅を取る（CSS Text 3 §3・§4.1.3）。</li>
 * </ul>
 *
 * <p>{@code first} はその区間の最初の単位で、前の節との境目の機会は受け手が {@link InlineFlow#breaksBetween} で決める。
 * 2 つ目以降の単位の前は、その節の {@code white-space} が折り返しを許せば機会。</p>
 */
final class TextRun {
    /** {@code &shy;}（U+00AD。ハイフンの位置を示す、幅の無い字）。 */
    static final char SOFT_HYPHEN = (char) 0xAD;
    /** ハイフン（U+2010）。 */
    private static final String HYPHEN = String.valueOf((char) 0x2010);
    /** 割った単位の受け手。 */
    interface Sink {
        /** 折り返せる区間を、まず 1 語として行に収まるか試すか（行を組む側。測る側は語ごとに測るので試さない）。 */
        boolean triesWhole();

        /** 区間をまとめて 1 語として置いてよいか（行に収まる）。{@link #triesWhole} の受け手だけが呼ばれる。 */
        boolean fits(float w);

        /** 畳まれる空白（次の語との間の空き）。{@code wraps} はその空白の {@code white-space} が折り返しを許すか。 */
        void space(float w, boolean wraps);

        /** 語 {@code [start, end)}。{@code hang} は幅 {@code w} のうち行末にぶら下がる後ろの空白の幅。 */
        void word(int start, int end, float w, float hang, boolean first);

        /** 保った空白の中のタブ（次のタブ位置まで進む）。 */
        void tab(int at, boolean first);

        /** 保った改行。 */
        void forcedBreak();

        /**
         * これから測る語の書式（既定は走査した節の書式 {@code scanned}）。行を組む側は {@code ::first-line} の 1 行目の間だけ別の
         * スタイルで測り、1 行目を閉じたら節の本来の書式へ戻す（文字・{@code white-space} は同じ）。
         */
        default Metrics metrics(Metrics scanned) {
            return scanned;
        }
    }

    /**
     * 1 つの節の文字の書式（走査の間だけ使う）。{@code spaceW} は畳まれる空白 1 つの幅（{@code word-spacing} を含む）、
     * {@code wordSpacing} は語の区切りの文字（空白・改行しない空白）ごとに足す幅（CSS Text 3 §8.1。旧経路は持たない）。
     * {@code ascent}・{@code descent} は文字の並び（高さは {@code line-height}）の上端・下端から行に揃える主なベースラインまで、{@code glyphBase} は
     * 上端から字を描くベースライン（アルファベット）まで、{@code glyphDescent} は字を描くベースラインから書体の内容領域の下端まで
     * （{@link Baselines}。行の片に記録して描画とはみ出しの計算が読む）。{@code bidi} は段落の双方向の段（無ければ null）で、右から左の段の
     * 範囲は描く順の文字列（逆順・対の括弧を反転）で測る（描画が描く字の並びと同じ詰めの幅。M8-6 ①）。
     */
    record Metrics(BoxNode box, Style style, FontFace face, FontStyle fs, WhiteSpace ws, WordBreak wb, float spaceW,
                  float ascent, float descent, float glyphBase, float glyphDescent, float wordSpacing, String measured,
                  TextOrientation upright, InlineBidi bidi, int para) {
        /**
         * 節 {@code box} を、スタイル {@code st}（{@code ::first-line} を掛けたものなど）で測る書式。{@code para} は節の段落での位置
         * （{@link InlineBidi#offset}。段が無ければ -1）。
         */
        static Metrics of(BoxNode box, Style st, InlineBidi bidi, int para, LayoutSession s) {
            FontFace face = s.face(st);
            FontStyle fs = st.facts.fontStyle;
            float lh = InlineFlow.lineHeight(st, face);
            float ra = Baselines.alignBaseline(face, fs, lh, Baselines.central(st, s.writingMode())); // 行に揃える主なベースライン（縦書きは中央。M8-2b）
            float wsp = wordSpacing(st, s);
            // ::first-line の text-transform は測る文字だけに掛ける（長さは同じなので折り返しの機会と片の位置は節の中身のまま）
            String measured = st == box.style ? box.text : FirstLine.transform(box.text, box.style, st);
            // 縦書きの行で字を正立させ得るなら、正立させる字は縦の送りで測る（M8-2。描画も同じ規則で字を並べる）
            TextOrientation up = WritingModes.usesUpright(s.writingMode(), st)
                    ? WritingModes.orientationOf(st.inherited.textOrientation) : null;
            float below = lh - ra, glyphBase = Baselines.runBaseline(face, fs, lh);
            if (st.facts.lineHeightKind == ComputedStyle.LH_NORMAL && up == null && !Baselines.central(st, s.writingMode())) {
                // normal の行の高さは代替書体を含む使った書体の全てを覆う（CSS Inline 3 §5.2。Chrome と同じ。M8-6 ③）
                float[] used = face.usedFontExtents(measured, fs);
                if (used != null) {
                    float grow = Math.max(0, LayoutUnit.snap(used[0]) - ra);
                    ra += grow;
                    glyphBase += grow;
                    below = Math.max(below, LayoutUnit.snap(used[1]));
                }
            }
            return new Metrics(box, st, face, fs, st.facts.whiteSpace, st.facts.wordBreak, face.advance(" ", fs) + wsp, ra, below,
                    glyphBase, face.descent(fs), wsp,
                    measured, up, bidi, para);
        }

        /** 字 {@code [start, end)} の後ろでハイフンを描いて割れるか（{@code hyphens} が許し、{@code &shy;} で終わる。M8-6 ②）。 */
        boolean hyphenAfter(int start, int end) {
            return end > start && box.text.charAt(end - 1) == SOFT_HYPHEN && style.facts.hyphenates;
        }

        /** ハイフンで割った行の末に描く文字列（{@code hyphenate-character}。{@code auto} は書体に U+2010 があればそれ、無ければ U+002D）。 */
        String hyphen() {
            String h = style.facts.hyphenateCharacter;
            if (h != null) return h;
            return face.primaryHasGlyph(0x2010, fs) ? HYPHEN : "-";
        }

        /** {@link #hyphen()} の幅。 */
        float hyphenWidth() {
            String h = hyphen();
            return h.isEmpty() ? 0 : upright != null ? mixed(h, 0, h.length()) : face.advance(h, fs);
        }

        /**
         * {@code from} より後ろで最初の折り返しの機会（無ければ {@code to}）。{@code hyphens: none} なら {@code &shy;} の後ろは機会にしない
         * （CSS Text 3 §5.4。M8-6 ②）。
         */
        int nextBreak(int from, int to) {
            String t = box.text;
            LineBreak lb = style.facts.lineBreak;
            int b = InlineFlow.nextBreak(t, from, to, wb, lb);
            while (b < to && !style.facts.hyphenates && t.charAt(b - 1) == SOFT_HYPHEN) b = InlineFlow.nextBreak(t, b, to, wb, lb);
            return b;
        }

        private static float wordSpacing(Style st, LayoutSession s) {
            long v = st.inherited.wordSpacing;
            if (!com.nishiyu.enderframelib.core.css.CssLength.isDeclared(v) || com.nishiyu.enderframelib.core.css.CssLength.isKeyword(v)) return 0;
            // % は自分の書体の大きさ（1em）が基準で、% のまま継承する（CSS Text 4 §8.1）
            return st.px(v, st.inherited.exprs, st.facts.fontStyle.fontSizePx(), s.viewportW(), s.viewportH());
        }

        /**
         * {@code [start, end)} の幅。{@code letter-spacing} は字ごとに後ろへ足す（節の最後の字の後ろも。Chrome・Firefox と同じで、節の
         * 割り方〈{@code <br>} か保った改行か〉で幅が変わらない。M8-6 ②）。行を組む側と測る側が同じ幅を使う。
         */
        float advance(int start, int end) {
            if (bidi == null) return advance(start, end, false);
            float w = 0;
            for (int a = start; a < end; ) { // 段の続く範囲ごと（行を組む側が片を割る所と同じ。範囲の境目には詰めを掛けない）
                int b = bidi.runEnd(box.text, para, a, end);
                w += advance(a, b, (bidi.runLevel(box.text, para, a, b) & 1) != 0);
                a = b;
            }
            return w;
        }

        /** {@code [start, end)} の幅（{@code rtl} なら描く順の文字列で測る）。 */
        private float advance(int start, int end, boolean rtl) {
            String t = measured;
            float w;
            if (upright != null) w = mixed(t, start, end);
            else if (!rtl) {
                w = face.advance(t, start, end, fs); // 部分文字列を作らずに覚えた幅を引く（M8-13）
            } else {
                String sub = start == 0 && end == t.length() ? t : t.substring(start, end);
                w = face.advance(BidiText.visualRun(sub, true), fs);
            }
            if (wordSpacing != 0) { // 区間の中の語の区切りの文字（保った空白・1 語にまとめた区間の空白）
                for (int i = start; i < end; i++) {
                    char c = t.charAt(i);
                    if (c == ' ' || c == '\u00A0') w += wordSpacing;
                }
            }
            return w;
        }

        /** 縦書きの行の {@code [start, end)} の送り: 正立させる字は 1 字ずつ縦の送り、寝かせる字の並びは横の送り（M8-2）。 */
        private float mixed(String t, int start, int end) {
            float w = 0;
            int run = start;
            for (int i = start; i < end; ) {
                int cp = t.codePointAt(i);
                int next = i + Character.charCount(cp);
                if (WritingModes.isUpright(upright, cp)) {
                    if (run < i) w += face.advance(t.substring(run, i), fs);
                    w += face.verticalAdvance(t.substring(i, next), fs);
                    run = next;
                }
                i = next;
            }
            if (run < end) w += face.advance(t.substring(run, end), fs);
            return w;
        }
    }

    private TextRun() { }

    static void scan(Metrics r, Sink k) {
        String t = r.box.text;
        if (r.ws.preservesNewlines()) {
            int from = 0;
            for (int nl; (nl = t.indexOf('\n', from)) >= 0; from = nl + 1) {
                segment(r, from, nl, k);
                k.forcedBreak();
            }
            segment(r, from, t.length(), k);
        } else {
            segment(r, 0, t.length(), k);
        }
    }

    private static void segment(Metrics r, int a, int b, Sink k) {
        if (a >= b) return;
        if (r.ws.collapses()) collapsed(r, a, b, k);
        else preserved(r, a, b, k);
    }

    private static void collapsed(Metrics r, int a, int b, Sink k) {
        String t = r.box.text;
        int from = a, to = b;
        if (t.charAt(from) == ' ') {
            k.space(k.metrics(r).spaceW, r.ws.wraps());
            from++;
        }
        boolean trailing = to > from && t.charAt(to - 1) == ' ';
        if (trailing) to--;
        if (to > from) {
            if (!r.ws.wraps()) {
                Metrics m = k.metrics(r);
                float w = m.advance(from, to);
                k.word(from, to, w, otherSpaces(m, from, to, w), true);
            } else {
                // word-spacing があれば語ごとに置く（一時アダプタが片を語ごとに割って書体の幅で並べ直すので、片を語に揃える）
                Metrics m0 = k.metrics(r);
                float whole = k.triesWhole() && m0.wordSpacing == 0 ? m0.advance(from, to) : Float.NaN;
                if (!Float.isNaN(whole) && k.fits(whole)) {
                    k.word(from, to, whole, otherSpaces(m0, from, to, whole), true); // 1 行に収まる: 語ごとに測らない
                } else {
                    for (int w = from; w < to; ) {
                        int brk = r.nextBreak(w, to);
                        int core = brk;
                        while (core > w && t.charAt(core - 1) == ' ') core--;
                        if (core > w) {
                            Metrics m = k.metrics(r);
                            float ww = m.advance(w, core);
                            k.word(w, core, ww, otherSpaces(m, w, core, ww), w == from);
                        }
                        if (core < brk) k.space(k.metrics(r).spaceW, true);
                        w = brk;
                    }
                }
            }
        }
        if (trailing) k.space(k.metrics(r).spaceW, r.ws.wraps());
    }

    private static void preserved(Metrics r, int a, int b, Sink k) {
        String t = r.box.text;
        boolean wraps = r.ws.wraps(), bs = r.ws.breaksSpaces();
        int tab = t.indexOf('\t', a);
        // word-spacing があれば語ごとに置く（片の中の空白には描く側が word-spacing を足さないので、片を語の後ろの空白で終える。M8-16 ⑰）
        boolean spaced = r.wordSpacing != 0;
        if ((tab < 0 || tab >= b) && !spaced && (!wraps || k.triesWhole())) {
            Metrics m = k.metrics(r);
            float whole = m.advance(a, b);
            if (!wraps || k.fits(whole)) {
                k.word(a, b, whole, wraps && !bs ? trailingSpaces(m, a, b, whole) : 0, true);
                return;
            }
        }
        for (int i = a; i < b; ) {
            char c = t.charAt(i);
            if (c == '\t') {
                k.tab(i, i == a);
                i++;
                continue;
            }
            int j;
            if (!wraps) {
                j = nextTab(t, i, b);
                if (spaced) j = afterSpaces(t, i, j);
            } else if (bs && breakSpace(c)) {
                j = i + 1;
            } else {
                j = Math.min(r.nextBreak(i, b), nextTab(t, i, b));
                if (bs) { // break-spaces: 割れるのは空白の後ろだけ（空白の間を含む）。最初の空白の手前は割らず、語は最初の空白まで（M8-16）
                    for (int sp = i + 1; sp < j; sp++) {
                        if (breakSpace(t.charAt(sp))) {
                            j = sp + 1;
                            break;
                        }
                    }
                }
            }
            Metrics m = k.metrics(r);
            float w = m.advance(i, j);
            k.word(i, j, w, wraps && !bs ? trailingSpaces(m, i, j, w) : 0, i == a);
            i = j;
        }
    }

    /**
     * 畳む型の語の後ろの「その他の空白」（U+0020・改行しない空白を除く Zs。U+1680 など）の幅。行末にぶら下がり、行の幅と
     * 内在サイズに数えない（CSS Text 3 §4.1.3 の段階 II）。
     */
    private static float otherSpaces(Metrics r, int a, int b, float w) {
        String t = r.box.text;
        int core = b;
        while (core > a && hangingSpace(t.charAt(core - 1))) core--;
        if (core == b) return 0;
        return core == a ? w : w - r.advance(a, core);
    }

    /** 語 {@code [a, b)}（幅 {@code w}）のうち行末にぶら下がる幅（{@link Sink#word} の {@code hang} と同じ規則。測り直した語に使う）。 */
    static float hangOf(Metrics r, int a, int b, float w) {
        if (r.ws.collapses()) return otherSpaces(r, a, b, w);
        return r.ws.wraps() && !r.ws.breaksSpaces() ? trailingSpaces(r, a, b, w) : 0;
    }

    /**
     * {@code break-spaces} で後ろが割れる所になる空白: 保った空白と、その他の空白区切り（U+3000 ほか。CSS Text 3 §3。M8-16 ⑬。以前は
     * U+0020 だけで、U+3000 の並びが 1 語になって行からはみ出した）。
     */
    private static boolean breakSpace(char c) {
        return c == ' ' || hangingSpace(c);
    }

    private static boolean hangingSpace(char c) {
        return c != ' ' && c != ' ' && c != ' ' && c != ' ' && Character.getType(c) == Character.SPACE_SEPARATOR;
    }

    /** {@code from} より後ろで、空白の並びが終わる位置（{@code to} まで。空白が無ければ {@code to}）。 */
    private static int afterSpaces(String t, int from, int to) {
        int i = from + 1;
        while (i < to && t.charAt(i) != ' ') i++;
        while (i < to && t.charAt(i) == ' ') i++;
        return i;
    }

    private static int nextTab(String t, int from, int to) {
        int i = t.indexOf('\t', from);
        return i < 0 || i > to ? to : i;
    }

    /**
     * {@code [a, b)}（幅 {@code w}）の後ろの空白の幅（{@code pre-wrap} で行末にぶら下がる）。保った空白とその他の空白区切り（U+3000 ほか。
     * CSS Text 3 §4.1.3 の段階 II。M8-16 ⑬。以前は U+0020 だけで、U+3000 の後ろで割って次の行へ送った）。
     */
    private static float trailingSpaces(Metrics r, int a, int b, float w) {
        String t = r.box.text;
        int core = b;
        while (core > a && (t.charAt(core - 1) == ' ' || hangingSpace(t.charAt(core - 1)))) core--;
        if (core == b) return 0;
        return core == a ? w : w - r.advance(a, core);
    }
}
