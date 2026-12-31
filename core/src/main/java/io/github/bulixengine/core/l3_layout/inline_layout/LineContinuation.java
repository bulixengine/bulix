package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.text.text_types.LineBreak;
import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.FirstLine;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineItems;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import java.util.Arrays;

/**
 * 文字の項目の最後の語が、後ろの項目へ折り返しの機会なしに続く分の幅（{@link InlineLineBuilder} の作業域。BX-345）。行を組む側は項目ごとに語を
 * 置くので、{@code サンプル文<span>ぁ</span>} の「文」と「ぁ」の間で割れないとき（{@code line-break: strict} の小書きの仮名・
 * {@code abc<b>def</b>}）、前の項目の「文」を置いてから「ぁ」が入らないと分かっても「文」を次の行へ戻せず、「ぁ」が行からはみ出した。続く分の
 * 幅を最後の語の幅に足して入るかを決めれば（閉じる箱の終了端 {@code trail} と同じ）、割れない並びは要素の境目をまたいでも一緒に次の行へ移る
 * （CSS Text 3 §5.1）。
 *
 * <p>続く分は、後ろの文字の項目の最初の折り返しの機会までの幅と、間で開く・閉じる箱の開始端・終了端（margin・border・padding。
 * 項目の直後に続けて閉じる箱の終了端は {@code trail} が数える）の和（流れの外の箱は飛ばす）。間の float（{@link InlineItems#FLOAT}）は、今の行に
 * 入るなら行の幅をその分だけ狭める（{@link #fits}）。折り返しを許さない項目（{@code nowrap}）は中の空白も含めて全体が続く。原子・{@code <br>}・
 * {@code <wbr>}・区間の境目・折り返せる空白・保った改行とタブ・折り返しの機会のある境目で止まる。境目が割れるかは行を組む側と同じく共通の
 * 祖先の {@code white-space}（{@link InlineItems#commonWhiteSpace}）と後ろの項目の {@code word-break}・{@code line-break} で決める
 * （{@link InlineFlow#breaksBetween}）。</p>
 *
 * <p>測るのは項目の最後の語の前で折り返せるか決めるときだけ（{@link #fits}。折り返せない並びの途中の項目では測らないので、費用は項目の数に
 * 比例する）。</p>
 */
final class LineContinuation {
    private final InlineItems items;
    private final Style container;
    private final float availW;
    private final InlineBidi bidi;
    private final LineFloats floats;
    private final LayoutSession s;

    /** 今の文字の項目（無ければ -1）と区間の終わり・測った印。 */
    private int item = -1, to;
    private boolean measured;
    /** 途中の float ごとの {前の float からの幅, float の外側の幅, float の直後に閉じる箱の端の幅}（{@link #n} 個。float が無ければ使わない）。 */
    private float[] parts;
    private int n;
    /** 続く分の末のタブの幅の単位（無ければ 0）と、その文字の空白の幅。 */
    private float tabW, spaceW;
    /** 最後の float からの幅（float が無ければ続く分の全体。行末にぶら下がる空白を除く）。 */
    private float tail;

    LineContinuation(InlineItems items, Style container, float availW, InlineBidi bidi, LineFloats floats, LayoutSession s) {
        this.items = items;
        this.container = container;
        this.availW = availW;
        this.bidi = bidi;
        this.floats = floats;
        this.s = s;
    }

    /** 文字の項目 {@code i} を置き始める（{@code to} は区間の終わり）。 */
    void after(int i, int to) {
        item = i;
        this.to = to;
        measured = false;
    }

    /** 1 行目を閉じて書式が変わった: 続く分を測り直す。 */
    void restyle() {
        measured = false;
    }

    /**
     * 最後の語を右端 {@code x} まで置いた後、続く分も行の右の端 {@code limit}（誤差込み）に収まるか。{@code firstLine} は 1 行目の書式
     * （{@link FirstLine#of}。無ければ null）。
     */
    boolean fits(float x, float limit, Style firstLine) {
        if (x > limit) return false;
        measure(firstLine);
        boolean open = floats.open();
        for (int k = 0; k < n; k++) {
            x += parts[3 * k];
            if (x > limit) return false;
            open &= x + parts[3 * k + 1] + parts[3 * k + 2] <= limit;
            if (open) limit -= parts[3 * k + 1]; // 今の行に入る float は後ろの中身の幅を狭める（入らなければ行の下）
        }
        x += tail;
        return (tabW > 0 ? floats.tabStop(x, tabW, spaceW) : x) <= limit;
    }

    /** 続く分が、ぶら下がらないタブで終わる（その幅は置く位置で決まる）。 */
    private void tab(TextRun.Metrics m) {
        tabW = InlineFlow.tabWidth(m, container, s);
        spaceW = m.spaceW();
    }

    private void measure(Style firstLine) {
        if (measured) return;
        measured = true;
        n = 0;
        tail = 0;
        tabW = 0;
        float hang = run(firstLine);
        tail -= hang;
    }

    private void beside(int j) {
        float closing = 0;
        for (int c = items.closingAfter(j), k = j + 1; c > 0; c--, k++) closing += closing(items.box(k));
        if (parts == null || parts.length < 3 * (n + 1)) parts = parts == null ? new float[6] : Arrays.copyOf(parts, parts.length * 2);
        parts[3 * n] = tail;
        parts[3 * n + 1] = floats.size(items.box(j)).outerW();
        parts[3 * n++ + 2] = closing;
        tail = 0;
    }

    private float closing(BoxNode b) {
        BoxGeometry g = new BoxGeometry(b.style, availW, s);
        return g.pR + g.bR + g.mR;
    }

    /** 続く項目を足し、続く分の末の、行末にぶら下がる空白の幅（入るかの判定に数えない。行を組む側の語と同じ）を返す。 */
    private float run(Style firstLine) {
        int i = item;
        String t = items.box(i).text;
        boolean wraps = items.whiteSpace(i).wraps();
        if (t.isEmpty() || wraps && space(t.charAt(t.length() - 1))) return 0;
        // 折り返さない項目の末の畳まれる空白は、後ろの語との間に残る（折り返しの機会にならない）
        float gap = 0, hang = 0;
        if (!wraps && t.charAt(t.length() - 1) == ' ' && items.whiteSpace(i).collapses()) gap = metrics(i, firstLine).spaceW();
        int last = t.codePointBefore(t.length()), lastItem = i;
        int counted = i + items.closingAfter(i); // ここまでの閉じる箱の終了端は trail が数える
        for (int j = i + 1; j < to; j++) {
            byte k = items.kind(j);
            if (k == InlineItems.OOF || k == InlineItems.CLOSE && j <= counted) continue;
            if (k == InlineItems.FLOAT) {
                beside(j);
                continue;
            }
            if (k == InlineItems.OPEN || k == InlineItems.CLOSE) {
                BoxGeometry g = new BoxGeometry(items.box(j).style, availW, s);
                tail += k == InlineItems.OPEN ? g.mL + g.bL + g.pL : g.pR + g.bR + g.mR;
                continue;
            }
            if (k != InlineItems.TEXT) return hang;
            String u = items.box(j).text;
            if (u.isEmpty()) continue;
            WhiteSpace ws = items.whiteSpace(j);
            if (ws.breaksSpaces()) { // 空白とタブはぶら下がらず、機会はその後ろ: 最初の空白・タブまでが続く
                int sp = 0;
                while (sp < u.length() && u.charAt(sp) != '\t' && u.charAt(sp) != '\n' && !TextRun.breakSpace(u.charAt(sp))) sp++;
                Style st = style(j, firstLine);
                boolean cut = (sp > 0 || st.facts.lineBreak == LineBreak.ANYWHERE) && gap == 0 && !space((char) last)
                        && items.commonWhiteSpace(lastItem, j).wraps()
                        && InlineFlow.breaksBetween(last, u.codePointAt(0), st.facts.wordBreak, st.facts.lineBreak);
                if (cut) return hang;
                if (sp < u.length() && InlineFlow.nextBreak(u, 0, u.length(), st.facts.wordBreak, st.facts.lineBreak) >= sp) {
                    TextRun.Metrics m = metrics(j, firstLine);
                    boolean tabbed = u.charAt(sp) == '\t';
                    int end = tabbed || u.charAt(sp) == '\n' ? sp : sp + 1;
                    if (end > 0) tail += gap + m.advance(0, end);
                    if (tabbed) tab(m);
                    return 0;
                }
            }
            if (space(u.charAt(0))) {
                if (ws.wraps()) return hang;
            } else if (gap == 0 && !space((char) last)) { // 折り返さない箱の末の空白の後ろは機会でない（LineBoundary）
                Style st = style(j, firstLine);
                if (items.commonWhiteSpace(lastItem, j).wraps() && InlineFlow.breaksBetween(last, u.codePointAt(0), st.facts.wordBreak, st.facts.lineBreak)) {
                    return hang;
                }
            }
            TextRun.Metrics m = metrics(j, firstLine);
            hang = 0;
            if (!ws.wraps()) {
                gap = nowrap(m, u, ws, gap);
                if (gap < 0) return 0;
            } else {
                Style st = m.style();
                int end = InlineFlow.nextBreak(u, 0, u.length(), st.facts.wordBreak, st.facts.lineBreak);
                int stop = firstStop(u, end); // 保った改行（強制の改行）とタブで止まる
                int core = stop;
                while (core > 0 && space(u.charAt(core - 1))) core--;
                if (core > 0) {
                    float ww = m.advance(0, core);
                    tail += gap + ww;
                    gap = 0;
                    hang = TextRun.hangOf(m, 0, core, ww);
                }
                if (stop < end || core < u.length()) return hang; // 項目の中に機会（空白か割れる所・改行・タブ）がある
            }
            last = u.codePointBefore(u.length());
            lastItem = j;
        }
        return hang;
    }

    /**
     * 折り返さない項目 {@code u} の全体を足す（{@code gap} は前に畳まれた空白の幅）。末の畳まれる空白の幅を返す（保った改行・タブで止まれば負）。
     */
    private float nowrap(TextRun.Metrics m, String u, WhiteSpace ws, float gap) {
        int a = 0, b = u.length();
        if (ws.collapses()) {
            if (u.charAt(0) == ' ') {
                gap = Math.max(gap, m.spaceW());
                a++;
            }
            if (b > a && u.charAt(b - 1) == ' ') b--;
        }
        int stop = firstStop(u, b);
        if (stop > a) tail += gap + m.advance(a, stop);
        if (stop < b) return -1;
        return b < u.length() ? m.spaceW() : stop > a ? 0 : gap;
    }

    private Style style(int j, Style firstLine) {
        Style own = items.box(j).style;
        return firstLine != null ? FirstLine.of(own, container, firstLine) : own;
    }

    private TextRun.Metrics metrics(int j, Style firstLine) {
        return TextRun.Metrics.of(items.box(j), style(j, firstLine), bidi, bidi == null ? -1 : bidi.offset(j), s);
    }

    private static int firstStop(String u, int end) {
        for (int k = 0; k < end; k++) {
            char c = u.charAt(k);
            if (c == '\n' || c == '\t' || c == '\r') return k;
        }
        return end;
    }

    private static boolean space(char c) {
        return c == ' ' || c == '\n' || c == '\t' || c == '\r';
    }
}
