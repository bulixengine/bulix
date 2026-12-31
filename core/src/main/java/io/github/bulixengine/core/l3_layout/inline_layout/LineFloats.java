package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l3_layout.flow_placement.Floats;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineSpans.Open;

import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import java.util.ArrayList;
import java.util.List;

/**
 * 行の中の float と、float を避けた行の左端・幅（{@link InlineLineBuilder} の作業域。BX-345 ⑱。以前は文字の中の float で行を割り、
 * {@code Hello<float>Kitty} が 2 行になった）。float は行を割らず、折り返しの機会も作らない（CSS 2.2 §9.5.1。置き方は Chrome と同じ）:
 *
 * <ul>
 *   <li>行の頭（前に中身も箱の端も無い）の float は、行の上端から入る所に置き、行はその横から始まる。</li>
 *   <li>行の途中の float は、置いた中身の横に入り、行の上端に置けるなら今の行の上端に置く（行の左端が動き、置いた中身も寄る）。</li>
 *   <li>入らないか、前の float・{@code clear} で行の上端より下がるなら、今の行の下に置く。後ろの float は前の float より上に来ないので、
 *       待っている float があれば続く float も待つ。</li>
 * </ul>
 *
 * <p>行の帯は、行の高さ（始めは支柱。高い中身を置けばその高さ）に掛かる float を避ける。float の断片は行に入れず、持ち主の流れが子として
 * 並べる（{@link #put}。シーン・段組・後ろの兄弟への受け渡しは直下の float と同じ）。</p>
 */
public final class LineFloats {
    /** 置いた float（{@code x}, {@code y} は内容ボックス基準の border-box の左上。{@code in} は囲むいちばん内側のインラインの箱か null）。 */
    public record Put(Floats.Sized sized, float x, float y, Open in) { }

    private record Waiting(Floats.Sized sized, Open in) { }

    private final Floats.Around around;
    private final float availW, strutH, pctH;
    private final boolean rtl;
    private final LayoutSession s;
    private FloatSpace space;
    /** 今の行の左端と使える幅と、それを決めた行の高さ。 */
    float left, width;
    private float bandH;
    /** 今の行に float があるか（前から続く float は数えない）。 */
    boolean here;
    /** 置いた float・行の下で置く float（どちらも文書の順。無ければ null）と、置く前に幅を測った float（{@link LineContinuation}）。 */
    private List<Put> put;
    private List<Waiting> waiting;
    private List<Floats.Sized> measured;

    LineFloats(Floats.Around around, Style container, float availW, float strutH, float pctH, LayoutSession s) {
        this.around = around;
        this.space = around.space();
        this.here = around.here();
        this.availW = availW;
        this.strutH = strutH;
        this.pctH = pctH;
        this.rtl = LineAlign.rtl(container);
        this.s = s;
    }

    /** 上端 {@code cursor} の行を始める: 支柱の高さで帯を決める。 */
    void line(float cursor) {
        band(cursor, strutH);
    }

    private void band(float cursor, float h) {
        bandH = h;
        if (space.isEmpty()) {
            left = 0;
            width = availW;
            return;
        }
        float[] av = space.available(around.originY() + cursor, around.originY() + cursor + Math.max(h, 0.01f), availW);
        left = av[0];
        width = Math.max(0, av[1] - av[0]);
    }

    /** 行の高さが {@code h} になったときの帯の幅（今の高さより低ければ今の幅）。 */
    float widthAt(float cursor, float h) {
        if (h <= bandH || space.isEmpty()) return width;
        float[] av = space.available(around.originY() + cursor, around.originY() + cursor + h, availW);
        return Math.max(0, av[1] - av[0]);
    }

    /** 行に中身を置いて高さが {@code h} になった: 掛かる float が増えれば帯を狭める。 */
    void grow(float cursor, float h) {
        if (h > bandH && !space.isEmpty()) band(cursor, h);
    }

    /** 行の {@code x} から進むタブの右端。タブの位置は容器の内容の辺から数える（float の横の行でも。BX-345 ⑱）。 */
    float tabStop(float x, float tabW, float spaceW) {
        float edge = inset();
        return InlineFlow.tabStop(edge + x, tabW, spaceW) - edge;
    }

    /**
     * 節 {@code m} の {@code at} 番目のぶら下がらないタブを {@code x} から置いた右端（{@code container} は行を持つ容器）。折り返さない箱なら、後ろの語とタブの間も機会でないので、
     * 節の終わり（か改行）まで（BX-345 ⑲）。
     */
    float tabs(TextRun.Metrics m, int at, float x, Style container) {
        String t = m.box().text;
        float w = InlineFlow.tabWidth(m, container, s);
        int i = at;
        do {
            if (t.charAt(i) == '\t') {
                x = tabStop(x, w, m.spaceW());
                i++;
                continue;
            }
            int j = i;
            while (j < t.length() && t.charAt(j) != '\t' && t.charAt(j) != '\n') j++;
            x += m.advance(i, j);
            i = j;
        } while (!m.ws().breaksSpaces() && i < t.length() && t.charAt(i) != '\n');
        return x;
    }

    /** 高さ {@code h} の行の帯が float で狭まるか。 */
    boolean narrow(float cursor, float h) {
        return !space.isEmpty() && widthAt(cursor, h) < availW - InlineFlow.EPS;
    }

    /** {@code cursor} より下で最初に float が終わる所（無ければ正の無限）。 */
    float below(float cursor) {
        return space.nextBottom(around.originY() + cursor) - around.originY();
    }

    /** float {@code n} の整形した断片（位置は決めない。続けて {@link #add} がそのまま使う）。 */
    Floats.Sized size(BoxNode n) {
        if (measured != null) for (Floats.Sized z : measured) if (z.frag().box == n) return z;
        Floats.Sized z = Floats.size(n, availW, pctH, around.prior(n), s);
        if (measured == null) measured = new ArrayList<>(2);
        measured.add(z);
        return z;
    }

    /**
     * 上端 {@code cursor} の今の行の位置に来た float {@code n} を、今の行か行の下に置く。{@code leading} は行の頭か、{@code used} は行に置いた中身と
     * 直後に閉じる箱の端の幅。
     */
    void add(BoxNode n, float cursor, boolean leading, float used, Open in) {
        Floats.Sized z = size(n);
        measured.remove(z);
        float top = around.originY() + cursor;
        if (waiting != null || !leading && (used + z.outerW() > width + InlineFlow.EPS || space.lastTop() > top
                || space.clearance(n.style.box.clear, rtl) > top)) {
            if (waiting == null) waiting = new ArrayList<>(2);
            waiting.add(new Waiting(z, in));
            return;
        }
        place(z, in, top);
        here = true;
        band(cursor, bandH);
    }

    private void place(Floats.Sized z, Open in, float flowY) {
        Floats.Placed p = Floats.place(z, space, flowY, availW, rtl, around.breaks(), s);
        space = p.space();
        if (put == null) put = new ArrayList<>(2);
        put.add(new Put(z, p.x(), p.y(), in));
    }

    /** 行を閉じた（次の行の上端が {@code cursor}）: 待っていた float を行の下に置く。 */
    void lineClosed(float cursor) {
        here = false;
        if (waiting == null) return;
        for (Waiting w : waiting) place(w.sized(), w.in(), around.originY() + cursor);
        waiting = null;
    }

    /** 今の行で float を置けるか（置けなければ行の下。{@link LineContinuation} が続く float の分を数える）。 */
    boolean open() {
        return waiting == null;
    }

    /** 行の始めの辺から容器の内容の始めの辺までの幅（タブの位置は容器の内容の辺から数える。CSS Text 3 §4.2）。 */
    float inset() {
        return rtl ? availW - left - width : left;
    }

    /** 置いた float（文書の順）。 */
    List<Put> put() {
        return put == null ? List.of() : put;
    }

    /** 置いた float を足した除外領域。 */
    FloatSpace space() {
        return space;
    }
}
