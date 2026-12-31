package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l2_document.css.property_values.text_and_font.TextOrientation;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l1_base.text.Graphemes;
import io.github.bulixengine.core.l1_base.text.BidiText;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;
import io.github.bulixengine.core.l1_base.text.text_types.LineBreak;
import io.github.bulixengine.core.l1_base.text.text_types.WordBreak;
import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.TextWords;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.FirstLine;
import java.util.Arrays;

/**
 * 文字の節 1 つの走査（Engine v3 BX-181）。行を組む側（{@link InlineLineBuilder}）と内在サイズを測る側（{@link InlineMeasure}）が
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
public final class TextRun {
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

        /** 畳まれる空白（次の語との間の空き。節の {@code at} 番目の字）。{@code wraps} はその空白の {@code white-space} が折り返しを許すか。 */
        void space(float w, boolean wraps, int at);

        /** 語 {@code [start, end)}。{@code hang} は幅 {@code w} のうち行末にぶら下がる後ろの空白の幅。 */
        void word(int start, int end, float w, float hang, boolean first);

        /** 保った空白の中のタブ（次のタブ位置まで進む）。 */
        void tab(int at, boolean first);

        /** 保った改行（節の文字の {@code at} 番目）。 */
        void forcedBreak(int at);

        /**
         * これから測る語の書式（既定は走査した節の書式 {@code scanned}）。行を組む側は {@code ::first-line} の 1 行目の間だけ別の
         * スタイルで測り、1 行目を閉じたら節の本来の書式へ戻す（文字・{@code white-space} は同じ）。
         */
        default Metrics metrics(Metrics scanned) {
            return scanned;
        }

        /**
         * 1 行に収まらない節 {@code r}（{@link Metrics#steady}）の区間 {@code [from, to)}（1 行に並べた幅 {@code whole}）の測定を作って覚える。
         * 覚えないなら null（語ごとに測る）。
         */
        default TextWords keep(Metrics r, int from, int to, float whole) {
            return null;
        }
    }

    /**
     * 1 つの節の文字の書式（走査の間だけ使う）。{@code spaceW} は畳まれる空白 1 つの幅（{@code word-spacing} を含む）、
     * {@code wordSpacing} は語の区切りの文字（空白・改行しない空白）ごとに足す幅（CSS Text 3 §8.1。旧経路は持たない）。
     * {@code ascent}・{@code descent} は文字の並び（高さは {@code line-height}）の上端・下端から行に揃える主なベースラインまで、{@code glyphBase} は
     * 上端から字を描くベースライン（アルファベット）まで、{@code glyphDescent} は字を描くベースラインから書体の内容領域の下端まで
     * （{@link Baselines}。行の片に記録して描画とはみ出しの計算が読む）。{@code bidi} は段落の双方向の段（無ければ null）で、右から左の段の
     * 範囲は描く順の文字列（逆順・対の括弧を反転）で測る（描画が描く字の並びと同じ詰めの幅。BX-308 ①）。{@code words} は前に組んだときの測定
     * （{@code LayoutCache#words}。無いか使えなければ null）。
     */
    public record Metrics(BoxNode box, Style style, FontFace face, FontStyle fs, WhiteSpace ws, WordBreak wb, float spaceW,
                  float ascent, float descent, float glyphBase, float glyphDescent, float wordSpacing, String measured,
                  TextOrientation upright, InlineBidi bidi, int para, TextWords words) {
        /**
         * 節 {@code box} を、スタイル {@code st}（{@code ::first-line} を掛けたものなど）で測る書式。{@code para} は節の段落での位置
         * （{@link InlineBidi#offset}。段が無ければ -1）。
         */
        public static Metrics of(BoxNode box, Style st, InlineBidi bidi, int para, LayoutSession s) {
            FontFace face = s.face(st);
            FontStyle fs = st.facts.fontStyle;
            float lh = Baselines.lineHeight(st, face);
            float ra = Baselines.alignBaseline(face, fs, lh, Baselines.central(st, s.writingMode())); // 行に揃える主なベースライン（縦書きは中央。BX-307B）
            float wsp = wordSpacing(st, s);
            // ::first-line の text-transform は測る文字だけに掛ける（長さは同じなので折り返しの機会と片の位置は節の中身のまま）
            String measured = st == box.style ? box.text : FirstLine.transform(box.text, box.style, st);
            // 縦書きの行で字を正立させ得るなら、正立させる字は縦の送りで測る（BX-307。描画も同じ規則で字を並べる）
            TextOrientation up = WritingModes.usesUpright(s.writingMode(), st)
                    ? WritingModes.orientationOf(st.inherited.textOrientation) : null;
            float below = lh - ra, glyphBase = Baselines.runBaseline(face, fs, lh);
            TextWords kept = st == box.style ? s.cache().words(box) : null;
            float[] used = kept != null ? kept.extents : extents(st, face, measured, up, s);
            if (used != null) {
                float grow = Math.max(0, LayoutUnit.snap(used[0]) - ra);
                ra += grow;
                glyphBase += grow;
                below = Math.max(below, LayoutUnit.snap(used[1]));
            }
            return new Metrics(box, st, face, fs, st.facts.whiteSpace, st.facts.wordBreak, face.advance(" ", fs) + wsp, ra, below,
                    glyphBase, face.descent(fs), wsp,
                    measured, up, bidi, para, bidi == null ? kept : null);
        }

        /**
         * {@code line-height: normal} の節の、代替書体を含む使った書体の全ての、ベースラインより上と下の範囲（{@code normal} の行の高さはこれを覆う。
         * CSS Inline 3 §5.2。Chrome と同じ。BX-308 ③）。{@code normal} でないか縦書きなら null。
         */
        private static float[] extents(Style st, FontFace face, String measured, TextOrientation up, LayoutSession s) {
            return st.facts.lineHeightKind == ComputedStyle.LH_NORMAL && up == null && !Baselines.central(st, s.writingMode())
                    ? face.usedFontExtents(measured, st.facts.fontStyle) : null;
        }

        /** 語の割り方と幅が節の箱だけで決まるか: 空白と改行を畳んで折り返し、双方向の段も {@code ::first-line} のスタイルも掛からない。 */
        boolean steady() {
            return bidi == null && style == box.style && ws.collapses() && ws.wraps() && !ws.preservesNewlines();
        }

        /** 区間 {@code [from, to)} の測定（{@link #steady} の節だけ）。 */
        TextWords measure(int from, int to, float whole, LayoutSession s) {
            return TextRun.words(this, from, to, whole, extents(style, face, measured, upright, s));
        }

        /** 字 {@code [start, end)} の後ろでハイフンを描いて割れるか（{@code hyphens} が許し、{@code &shy;} で終わる。BX-308 ②）。 */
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
         * （CSS Text 3 §5.4。BX-308 ②）。
         */
        int nextBreak(int from, int to) {
            String t = box.text;
            LineBreak lb = style.facts.lineBreak;
            int b = InlineFlow.nextBreak(t, from, to, wb, lb);
            while (b < to && !style.facts.hyphenates && t.charAt(b - 1) == SOFT_HYPHEN) b = InlineFlow.nextBreak(t, b, to, wb, lb);
            return b;
        }

        static float wordSpacing(Style st, LayoutSession s) {
            long v = st.inherited.wordSpacing;
            if (!io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength.isDeclared(v) || io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength.isKeyword(v)) return 0;
            // % は自分の書体の大きさ（1em）が基準で、% のまま継承する（CSS Text 4 §8.1）
            return CssLength.resolve(v, st.inherited.exprs, st.facts.fontStyle.fontSizePx());
        }

        /**
         * {@code [start, end)} の幅。{@code letter-spacing} は字ごとに後ろへ足す（節の最後の字の後ろも。Chrome・Firefox と同じで、節の
         * 割り方〈{@code <br>} か保った改行か〉で幅が変わらない。BX-308 ②）。行を組む側と測る側が同じ幅を使う。
         */
        public float advance(int start, int end) {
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
        float advance(int start, int end, boolean rtl) {
            String t = measured;
            float w;
            if (upright != null) w = mixed(t, start, end);
            else if (!rtl) {
                w = face.advance(t, start, end, fs); // 部分文字列を作らずに覚えた幅を引く（BX-336）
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

        /** 縦書きの行の {@code [start, end)} の送り: 正立させる字は 1 字ずつ縦の送り、寝かせる字の並びは横の送り（BX-307）。 */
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

    /** スタイル {@code st} の空白 1 つの幅（{@code letter-spacing}・{@code word-spacing} を含む）。 */
    static float spaceWidth(Style st, FontFace face, LayoutSession s) {
        return face.advance(" ", st.facts.fontStyle) + Metrics.wordSpacing(st, s);
    }

    static void scan(Metrics r, Sink k) {
        String t = r.box.text;
        if (r.ws.preservesNewlines()) {
            int from = 0;
            for (int nl; (nl = t.indexOf('\n', from)) >= 0; from = nl + 1) {
                segment(r, from, nl, k);
                k.forcedBreak(nl);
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
            k.space(k.metrics(r).spaceW, r.ws.wraps(), from);
            from++;
        }
        boolean trailing = to > from && t.charAt(to - 1) == ' ';
        if (trailing) to--;
        if (to > from) {
            if (!r.ws.wraps()) {
                Metrics m = k.metrics(r);
                for (int w = from, e; w < to; w = e) { // word-spacing があれば語ごとに置く（preserved と同じ）
                    e = m.wordSpacing != 0 ? afterSpaces(t, w, to) : to;
                    float ww = m.advance(w, e);
                    k.word(w, e, ww, hangOf(m, w, e, ww), w == from);
                }
            } else {
                // word-spacing があれば語ごとに置く（一時アダプタが片を語ごとに割って書体の幅で並べ直すので、片を語に揃える）
                Metrics m0 = k.metrics(r);
                TextWords kept = m0.words;
                float whole = !k.triesWhole() || m0.wordSpacing != 0 ? Float.NaN : kept != null ? kept.whole : m0.advance(from, to);
                if (!Float.isNaN(whole) && k.fits(whole)) {
                    k.word(from, to, whole, hangOf(m0, from, to, whole), true); // 1 行に収まる: 語ごとに測らない
                } else {
                    if (kept == null && r.steady()) kept = k.keep(r, from, to, whole);
                    for (int w = from, i = 0; w < to; i++) {
                        int brk = kept != null ? kept.breakAt(i) : r.nextBreak(w, to), core = trimmed(t, w, brk);
                        if (core > w) {
                            Metrics m = k.metrics(r);
                            float ww = kept != null ? kept.width(i) : m.advance(w, core);
                            k.word(w, core, ww, hangOf(m, w, core, ww), w == from);
                        }
                        if (core < brk) k.space(k.metrics(r).spaceW, true, core);
                        w = brk;
                    }
                }
            }
        }
        if (trailing) k.space(k.metrics(r).spaceW, r.ws.wraps(), to);
    }

    /** 語 {@code [from, to)} の、後ろの畳まれる空白を除いた終わり。 */
    static int trimmed(String t, int from, int to) {
        int core = to;
        while (core > from && t.charAt(core - 1) == ' ') core--;
        return core;
    }

    private static void preserved(Metrics r, int a, int b, Sink k) {
        String t = r.box.text;
        boolean wraps = r.ws.wraps(), bs = r.ws.breaksSpaces();
        int tab = t.indexOf('\t', a);
        // word-spacing があれば語ごとに置く（片の中の空白には描く側が word-spacing を足さないので、片を語の後ろの空白で終える。BX-345 ⑰）
        boolean spaced = r.wordSpacing != 0;
        if ((tab < 0 || tab >= b) && !spaced && (!wraps || k.triesWhole())) {
            Metrics m = k.metrics(r);
            float whole = m.advance(a, b);
            if (!wraps || k.fits(whole)) {
                k.word(a, b, whole, hangOf(m, a, b, whole), true);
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
                if (bs) { // break-spaces: 割れるのは空白の後ろだけ（空白の間を含む）。最初の空白の手前は割らず、語は最初の空白まで（BX-345）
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
            k.word(i, j, w, hangOf(m, i, j, w), i == a);
            i = j;
        }
    }

    /**
     * 語 {@code [a, b)} の末の、行末にぶら下がる空白の始まり（無ければ {@code b}。CSS Text 3 §4.1.3 の段階 II）: どの型でも「その他の空白」（U+0020・
     * 改行しない空白を除く Zs。U+3000・U+1680 など）と、{@code pre-wrap} の保った空白（BX-345 ⑬）。{@code pre}・{@code break-spaces} の空白は
     * ぶら下がらない。畳む型の語は U+0020 で終わらない（{@link Sink#space} へ分ける）。
     */
    static int hangStart(Metrics r, int a, int b) {
        if (!r.ws.collapses() && (!r.ws.wraps() || r.ws.breaksSpaces())) return b;
        int core = b;
        while (core > a && breakSpace(r.box.text.charAt(core - 1))) core--;
        return core;
    }

    /**
     * 語の残り（{@code start} から、境目 {@code b} の {@code from} 番目以降。最後の境目は語の終わり）のうち幅 {@code room} に入る最も長い頭の
     * 境目の番号（1 つも入らなければ {@code from - 1}。語の終わりは {@code tail} も入るときだけ）。{@code probe} 個先から、入らない所まで倍々に
     * 延ばして探すので、測るのは入る長さの 2 倍まで（BX-369）。
     */
    static int fitting(Metrics r, int start, int[] b, int from, int probe, float room, float tail) {
        int whole = b.length - 1, lo = from - 1, hi = Math.min(from + probe, whole); // b[lo] までは入る
        while (hi < whole && r.advance(start, b[hi]) <= room) {
            lo = hi;
            hi = Math.min(hi + (hi - from + 1), whole);
        }
        if (hi == whole && r.advance(start, b[whole]) + tail <= room) return whole;
        for (hi--; lo < hi; ) {
            int m = (lo + hi + 1) >>> 1;
            if (r.advance(start, b[m]) <= room) lo = m;
            else hi = m - 1;
        }
        return lo;
    }

    /** 語 {@code [a, b)}（幅 {@code w}）のうち行末にぶら下がる幅（{@link #hangStart}。行の幅と内在サイズに数えない）。 */
    static float hangOf(Metrics r, int a, int b, float w) {
        int core = hangStart(r, a, b);
        return core == b ? 0 : core == a ? w : w - r.advance(a, core);
    }

    /**
     * {@code break-spaces} で後ろが割れる所になる空白: 保った空白と、その他の空白区切り（U+3000 ほか。CSS Text 3 §3。BX-345 ⑬。以前は
     * U+0020 だけで、U+3000 の並びが 1 語になって行からはみ出した）。
     */
    static boolean breakSpace(char c) {
        return c == ' ' || hangingSpace(c);
    }

    private static boolean hangingSpace(char c) {
        return c != ' ' && c != ' ' && c != ' ' && c != ' ' && Character.getType(c) == Character.SPACE_SEPARATOR;
    }

    /** {@code from} より後ろで、空白の並びが終わる位置（{@code to} まで。空白が無ければ {@code to}）。 */
    private static int afterSpaces(String t, int from, int to) {
        int i = from + 1;
        do {
            while (i < to && t.charAt(i) != ' ') i++;
            while (i < to && t.charAt(i) == ' ') i++;
        } while (i < to && Graphemes.continuesCluster(t.codePointAt(i))); // 空白に付く結合文字は空白から離さない
        return i;
    }

    private static int nextTab(String t, int from, int to) {
        int i = t.indexOf('\t', from);
        return i < 0 || i > to ? to : i;
    }

    /** 書式 {@code r} の節の、前後の空白を除いた区間 {@code [from, to)} を測る。 */
    private static TextWords words(Metrics r, int from, int to, float whole, float[] extents) {
        int[] breaks = new int[Math.max(4, (to - from) / 5)];
        float[] widths = new float[breaks.length];
        int n = 0;
        for (int w = from; w < to; ) {
            int brk = r.nextBreak(w, to), core = trimmed(r.box().text, w, brk);
            if (n == breaks.length) {
                breaks = Arrays.copyOf(breaks, n * 2);
                widths = Arrays.copyOf(widths, n * 2);
            }
            breaks[n] = brk;
            widths[n++] = core > w ? r.advance(w, core) : 0;
            w = brk;
        }
        return new TextWords(whole, extents, Arrays.copyOf(breaks, n), Arrays.copyOf(widths, n));
    }
}
