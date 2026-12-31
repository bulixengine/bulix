package io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines;

import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph.Item;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock.Place;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.FirstLine;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLines;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l1_base.text.BidiText;
import io.github.bulixengine.core.l1_base.text.font.OutlineFontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 画面に組んだ行と、編集の位置の対応（BX-381）: 位置のある行・キャレットの矩形・行の中の点に最も近い位置・行の端。どの行に当たるかの探索（クリックと
 * 上下の移動）は {@link LineSearch} がこれを使って行う。
 *
 * <p>行はレイアウトが組んだもの（{@link SceneLines}）をそのまま読み、位置は {@link EditText} の 1 つの型で受け渡す。行の並びは文書の順なので、
 * 位置のある行は二分探索で引く（費用は文書の大きさに比例しない）。1 回の問いのために作って捨てる。</p>
 */
public final class EditLines {
    /**
     * キャレットの場所: 平文の位置、折り返しの所で前の行の終わりに立つか（同じ位置が 2 つの行に見える所だけで効く）、上下の移動が目指す行内方向の
     * 位置（文書の座標。無ければ NaN）。
     */
    public record Spot(int at, boolean upstream, float goal) {
        public Spot(int at) {
            this(at, false, Float.NaN);
        }

        Spot toward(float goal) {
            return new Spot(at, upstream, goal);
        }
    }

    /** 組んだ 1 行。 */
    record Row(SceneLines.Block block, int index) {
        LineFragment line() {
            return block.lines[index];
        }

        HtmlNode node() {
            return block.box.node();
        }

        boolean rtl() {
            return block.box.layer().source().box.style.facts.rtl;
        }

        /** 行に載った中身の矩形（文書の座標）。 */
        float[] rect() {
            LineFragment l = line();
            return block.rect(l, 0, 0, l.width(), l.height());
        }
    }

    /**
     * キャレットの立つ行 {@code row} と、高さを決める物 {@code item}。横は、{@code after} なら前の物の後ろ、でなければ後ろの物の手前（{@code outer} なら、
     * そこが行の終わりか始め）。
     */
    private record Side(Item item, Row row, boolean after, boolean outer) { }

    final EngineView view;
    final EditText text;
    /** 最後に引いた箱と、その行（1 回の問いの中で、隣り合う物は同じ箱を引く）。 */
    @Nullable
    private HtmlNode container;
    private List<SceneLines.Block> blocks = List.of();

    public EditLines(EngineView view, EditText text) {
        this.view = view;
        this.text = text;
    }

    // ---- キャレットの矩形 ----

    /** キャレットの矩形 {x, y, w, h}（文書の座標。描かれていなければ null）。 */
    public float @Nullable [] caret(Spot s) {
        Place p = text.place(s.at());
        if (p.line().solid) return besideBlock(p);
        Side side = side(p, s.upstream());
        if (side == null) return emptyLine(p);
        Row r = side.row();
        LineFragment l = r.line();
        float x = side.outer() && mixed(r) ? outerEdge(r, side.after()) : edge(r, p, side.after());
        LinePiece near = side.item().isObject() ? null : pieceNear(l, side.item(), x);
        if (near == null) return drawn(r, x, 0, l.height());
        Style style = style(r, near);
        return drawn(r, x, near.top() + near.base() - ascent(style), glyphHeight(style));
    }

    /** 行 {@code r} の左から {@code x}・上から {@code top} の、高さ {@code h} のキャレット。行の端では、並べる箱の内側に収める（Chrome と同じ）。 */
    private static float[] drawn(Row r, float x, float top, float h) {
        LineFragment l = r.line();
        float right = Math.max(r.block().inlineSize(), l.x() + l.width()) - 1;
        return r.block().rect(l, Math.max(Math.min(0, l.x()), Math.min(l.x() + x, right)) - l.x(), top, 1, Math.max(1, h));
    }

    /** 1 行を占める物の前か後ろ（物の高さ。文字より低い {@code <hr>} などは文字の高さ）。 */
    private float @Nullable [] besideBlock(Place p) {
        SceneLocation loc = view.locate(p.line().item(0).node());
        if (loc == null || loc.displayNone()) return null;
        Style block = p.block().box.style;
        int flow = WritingModes.flowOf(block.inherited.writingMode);
        boolean vertical = WritingModes.isVertical(flow), far = p.at() > 0 != (block.facts.rtl != WritingModes.lineLeftAtBottom(flow));
        float across = vertical ? loc.w() : loc.h(), h = Math.max(across, glyphHeight(block)), lead = (across - h) / 2;
        return vertical ? new float[] {loc.x() + lead, far ? loc.y() + loc.h() - 1 : loc.y(), h, 1}
                : new float[] {far ? loc.x() + loc.w() - 1 : loc.x(), loc.y() + lead, 1, h};
    }

    /** 文字も物も無い行（改行だけの行か、中身の無いブロック）。 */
    private float @Nullable [] emptyLine(Place p) {
        Row r = rowAt(p, false);
        Item it = p.line().item(p.at());
        if (r == null) return it == null ? null : emptyBlock(it.kind() == EditParagraph.EMPTY ? it.node() : p.block().box.node, p.block().box.style);
        BoxNode box = view.boxOf(it.node());
        Style style = firstLine(r, box != null ? box.style : p.block().box.style);
        boolean central = WritingModes.usesUpright(WritingModes.flowOf(r.block().box.layer().source().box.style.inherited.writingMode), style); // 縦書きの行は真ん中で揃える
        return drawn(r, r.rtl() ? 0 : r.line().width(), r.line().baseline() - (central ? glyphHeight(style) / 2 : ascent(style)), glyphHeight(style));
    }

    private float @Nullable [] emptyBlock(HtmlNode block, Style style) {
        SceneLocation loc = view.locate(block);
        if (loc == null || loc.displayNone()) return null;
        float left = loc.x() + loc.bL() + loc.pL(), w = loc.w() - loc.bL() - loc.pL() - loc.bR() - loc.pR(), h = glyphHeight(style);
        float top = loc.y() + loc.bT() + loc.pT(), tall = loc.h() - loc.bT() - loc.pT() - loc.bB() - loc.pB(), lead = Math.max(0, strut(loc.style()) - h) / 2;
        TextAlign align = style.inherited.textAlign == null ? TextAlign.START : style.inherited.textAlign;
        float at = switch (align.physical(style.facts.rtl)) {
            case CENTER -> 0.5f;
            case RIGHT -> 1;
            default -> 0;
        };
        int flow = WritingModes.flowOf(style.inherited.writingMode);
        if (!WritingModes.isVertical(flow)) return new float[] {left + Math.max(0, w - 1) * at, top + lead, 1, h};
        return new float[] {WritingModes.blockFromRight(flow) ? left + w - lead - h : left + lead,
                top + Math.max(0, tall - 1) * (WritingModes.lineLeftAtBottom(flow) ? 1 - at : at), h, 1};
    }

    // ---- 範囲の矩形 ----

    /**
     * 行 {@code r} に載った平文の {@code [from, to)} の矩形（文書の座標。左右に接するものは 1 つにまとめる）。{@code tall} なら行の高さで物も含め、
     * でなければ文字の高さで文字だけ。
     */
    List<float[]> rects(Row r, int from, int to, boolean tall) {
        LineFragment l = r.line();
        List<float[]> spans = new ArrayList<>(2); // {左, 右, 上, 下}（行の左上から）
        for (int i = 0; i < l.pieces().length; i++) {
            LinePiece p = l.pieces()[i];
            float[] x = generated(p.text()) ? null : covered(r, i, from, to);
            if (x == null) continue;
            Style style = style(r, p);
            float top = tall ? 0 : p.top() + p.base() - ascent(style);
            spans.add(new float[] {x[0], x[1], top, tall ? l.height() : top + glyphHeight(style)});
        }
        if (tall) for (PlacedFragment a : l.atoms()) {
            int object = generated(a.frag().box) ? -1 : text.objectAround(new DomPoint(a.frag().box.node, 0));
            if (object >= from && object < to) spans.add(new float[] {a.x(), a.x() + a.frag().width, 0, l.height()});
        }
        spans.sort(Comparator.comparingDouble(s -> s[0]));
        List<float[]> out = new ArrayList<>(1);
        for (int i = 0; i < spans.size(); ) {
            float[] s = spans.get(i++);
            for (; i < spans.size() && spans.get(i)[0] - s[1] < 1; i++) {
                float[] n = spans.get(i);
                s = new float[] {s[0], Math.max(s[1], n[1]), Math.min(s[2], n[2]), Math.max(s[3], n[3])};
            }
            out.add(r.block().rect(l, s[0], s[2], s[1] - s[0], s[3] - s[2]));
        }
        return out;
    }

    /** 片 {@code i} の文字のうち平文の {@code [from, to)} に入る分の左右の縁（入らなければ null）。 */
    private float @Nullable [] covered(Row r, int i, int from, int to) {
        LineFragment l = r.line();
        LinePiece p = l.pieces()[i];
        int object = text.objectAround(new DomPoint(p.text().node, 0));
        if (object >= 0) return object >= from && object < to ? new float[] {p.x(), p.x() + p.width()} : null;
        int a = offsetOfText(p.text(), p.start()), b = offsetOfText(p.text(), p.end()), lo = Math.max(a, from), hi = Math.min(b, to);
        if (lo >= hi) return null;
        Place s = text.place(lo);
        float x = lo == a ? Float.NaN : edgeOf(r, s.line().item(s.at()), false), y = hi == b ? Float.NaN : edgeOf(r, s.line().item(hi - s.base() - 1), true);
        if (Float.isNaN(x)) x = l.rtl(i) ? p.x() + p.width() : p.x();
        if (Float.isNaN(y)) y = l.rtl(i) ? p.x() : p.x() + p.width();
        return new float[] {Math.min(x, y), Math.max(x, y)};
    }

    // ---- 行の中の点 ----

    /** 行 {@code r} の、行内方向の位置 {@code goal}（文書の座標）に最も近い片か原子（片の数を足した番号。疑似要素のほかに何も無い行なら -1）。 */
    int nearest(Row r, float goal) {
        LineFragment l = r.line();
        float x = r.block().inline(l, goal, goal), least = Float.POSITIVE_INFINITY;
        int best = -1;
        for (int i = 0, k = l.pieces().length, n = k + l.atoms().length; i < n; i++) {
            float d = distance(x, left(l, i), i < k ? l.pieces()[i].width() : l.atoms()[i - k].frag().width);
            if (d >= least || generated(box(l, i))) continue;
            least = d;
            best = i;
        }
        return best;
    }

    /** 片か原子 {@code i} が、1 つの物でない行内の塊（中に行を持つ {@code inline-block}）なら、その節（でなければ null）。 */
    @Nullable
    HtmlNode cluster(Row r, int i) {
        HtmlNode node = box(r.line(), i).node;
        return i < r.line().pieces().length || text.objectAround(new DomPoint(node, 0)) >= 0 ? null : node;
    }

    /** 片か、1 つの物の原子 {@code i}（-1 なら、片も原子も無い行の始め）の、行内方向の位置 {@code goal} に最も近い場所。 */
    Spot spotAt(Row r, int i, float goal) {
        float x = r.block().inline(r.line(), goal, goal);
        int object = i < 0 ? -1 : text.objectAround(new DomPoint(box(r.line(), i).node, 0));
        if (object >= 0) return beside(r, i, object, x);
        int at = amongTabs(r, i < 0 ? Math.max(0, firstOffset(r)) : offsetIn(r, i, x), x);
        return new Spot(at, wrapsAt(r, at), Float.NaN);
    }

    /** 平文の位置 {@code at} と、その前後に続くタブ（片に載らない）の境目のうち、行の左端から {@code x} に最も近いもの。 */
    private int amongTabs(Row r, int at, float x) {
        Place p = text.place(at);
        EditParagraph line = p.line();
        int best = p.at(), from = Math.max(line.lineStart(best), firstOffset(r) - p.base()), to = line.lineEnd(best);
        float least = Math.abs(edge(r, p, best > from) - x);
        for (int dir = -1; dir <= 1; dir += 2) {
            for (int k = p.at() + dir; k >= from && k <= to && line.text.charAt(dir < 0 ? k : k - 1) == '\t'; k += dir) {
                float d = Math.abs(edge(r, text.place(p.base() + k), k > from) - x);
                if (d >= least) continue;
                least = d;
                best = k;
            }
        }
        return p.base() + best;
    }

    /** 行 {@code r} の、平文の位置 {@code object} の物の、近い側の縁（行内の編集できない部分は、行に載った分の全体を 1 つの物とみなす）。 */
    private Spot beside(Row r, int i, int object, float x) {
        LineFragment l = r.line();
        Place p = text.place(object);
        HtmlNode node = p.line().item(p.at()).node();
        float left = Float.POSITIVE_INFINITY, right = Float.NEGATIVE_INFINITY;
        for (LinePiece q : l.pieces()) {
            if (!DomSelectionNav.isInside(node, q.text().node)) continue;
            left = Math.min(left, q.x());
            right = Math.max(right, q.x() + q.width());
        }
        for (PlacedFragment a : l.atoms()) {
            if (!DomSelectionNav.isInside(node, a.frag().box.node)) continue;
            left = Math.min(left, a.x());
            right = Math.max(right, a.x() + a.frag().width);
        }
        return new Spot(standing(r, i, x > (left + right) / 2));
    }

    private static float distance(float x, float left, float w) {
        return x < left ? left - x : Math.max(0, x - left - w);
    }

    /** 片 {@code i} の中の、行の左端から {@code x} に最も近い字の境目の平文の位置（片の縁なら {@link #standing}）。 */
    private int offsetIn(Row r, int i, float x) {
        LineFragment l = r.line();
        LinePiece p = l.pieces()[i];
        String s = p.string(), v = l.visual(i, s);
        Style style = style(r, p);
        OutlineFontFace face = face(style);
        int n = s.length(), k = face == null ? (x > p.x() + p.width() / 2 ? n : 0)
                : Math.min(n, OutlineFontFace.nearestBoundary(v, face.positions(v, style.facts.fontStyle), x - p.x()));
        return k == 0 || k == n ? standing(r, i, k > 0) : offsetOfText(p.text(), p.start() + (l.rtl(i) ? n - k : k));
    }

    /**
     * 片か原子（片の数を足した番号）{@code i} の左か右の縁に立つキャレットの平文の位置（{@link #side} の逆）: 隣の物と字の向きが違う縁は、段落の向きの
     * 方の物の位置で、行の縁なら行の始めか終わり。
     */
    private int standing(Row r, int i, boolean right) {
        LineFragment l = r.line();
        if (l.rtl(i) == r.rtl()) return offsetAt(l, i, right);
        int j = neighbor(l, i, right);
        if (j < 0) return right != r.rtl() ? lastOffset(r) : firstOffset(r);
        return l.rtl(j) == r.rtl() ? offsetAt(l, j, !right) : offsetAt(l, i, right);
    }

    /** 片か原子 {@code i} の左か右の縁の、その物の平文の位置。 */
    private int offsetAt(LineFragment l, int i, boolean right) {
        BoxNode box = box(l, i);
        boolean end = right != l.rtl(i);
        int object = text.objectAround(new DomPoint(box.node, 0));
        if (object >= 0) return end ? object + 1 : object;
        if (i >= l.pieces().length) return text.offsetOf(end ? DomSelectionNav.afterNode(box.node) : DomSelectionNav.beforeNode(box.node));
        return offsetOfText(box, end ? l.pieces()[i].end() : l.pieces()[i].start());
    }

    /** 片か原子 {@code i} の、見た目で左か右の隣の片か原子（同じ物の中と疑似要素は数えない。無ければ -1）。 */
    private int neighbor(LineFragment l, int i, boolean right) {
        int own = text.objectAround(new DomPoint(box(l, i).node, 0)), best = -1;
        for (int k = 0, n = l.pieces().length + l.atoms().length; k < n; k++) {
            boolean beyond = right ? left(l, k) > left(l, i) : left(l, k) < left(l, i);
            if (!beyond || generated(box(l, k)) || own >= 0 && text.objectAround(new DomPoint(box(l, k).node, 0)) == own) continue;
            if (best < 0 || (right ? left(l, k) < left(l, best) : left(l, k) > left(l, best))) best = k;
        }
        return best;
    }

    private static BoxNode box(LineFragment l, int i) {
        return i < l.pieces().length ? l.pieces()[i].text() : l.atoms()[i - l.pieces().length].frag().box;
    }

    private static float left(LineFragment l, int i) {
        return i < l.pieces().length ? l.pieces()[i].x() : l.atoms()[i - l.pieces().length].x();
    }

    // ---- 行の端 ----

    /** 場所 {@code s} の見えている行の始めか終わり。 */
    public Spot lineEdge(Spot s, boolean end) {
        Place p = text.place(s.at());
        if (p.line().solid) return new Spot(p.base() + (end ? 1 : 0));
        Row r = rowAt(p, s.upstream());
        if (r == null) return s;
        Spot to = end ? pastHidden(r, Math.max(p.base() + p.line().lineStart(p.at()), lastOffset(r))) : new Spot(Math.max(0, firstOffset(r)));
        return to.at() == s.at() && to.upstream() == s.upstream() ? s : to; // 動かなければ、上下の移動が目指す位置も覚えたまま（Chrome と同じ）
    }

    /** 行 {@code r} の最後の物の後ろの平文の位置（編集の文字も物も無い行なら -1）。 */
    private int lastOffset(Row r) {
        LineFragment l = r.line();
        int last = -1;
        for (int i = 0, n = l.pieces().length + l.atoms().length; i < n; i++) {
            if (!generated(box(l, i))) last = Math.max(last, offsetAt(l, i, !l.rtl(i)));
        }
        return last;
    }

    /** 行 {@code r} の中身の終わりの位置 {@code at} から、折り返しで消えている空白を越えた場所（Chrome の {@code End} と同じ）。 */
    private Spot pastHidden(Row r, int at) {
        Place p = text.place(at);
        int to = p.base() + hidden(r.line(), p.line(), p.at());
        return new Spot(to, wrapsAt(r, to), Float.NaN);
    }

    /** 位置 {@code at} が行 {@code r} の終わりで、続きが同じ箱の次の行にあるか（折り返しの所）。 */
    private boolean wrapsAt(Row r, int at) {
        Place p = text.place(at);
        if (p.at() <= p.line().lineStart(p.at()) || p.at() >= p.line().lineEnd(p.at())) return false;
        Row next = rowOf(p, p.line().item(p.at()));
        return next != null && next.node() == r.node() && next.line() != r.line();
    }

    // ---- 位置 → 行 ----

    /**
     * キャレットの寄り添う所: 同じ行の前の物の後ろ、でなければ後ろの物の手前（どちらも無ければ null）。前後が別の行に載る折り返しの所は、
     * {@code upstream} なら前の行の終わり、でなければ後ろの行の始め。左から右の字と右から左の字の境目は、段落の向きの字の縁で、行の始めと終わりは、字の
     * 向きによらず段落の向きの行の縁（どれも Chrome と同じ）。
     */
    @Nullable
    private Side side(Place p, boolean upstream) {
        EditParagraph line = p.line();
        Item next = p.at() < line.lineEnd(p.at()) ? line.item(p.at()) : null;
        Item prev = p.at() > line.lineStart(p.at()) ? line.item(p.at() - 1) : null;
        Row a = prev != null ? rowOf(p, prev) : null, b = next != null ? rowOf(p, next) : null;
        if (a == null) return b == null ? null : new Side(next, b, false, true);
        boolean same = b != null && a.line() == b.line();
        if (same && ends(p, a)) return new Side(prev, a, true, true);
        if (b == null || a.node() != b.node() || (same ? !turns(a, prev, next) : upstream)) {
            return new Side(prev, a, true, b == null || !same && (a.node() == b.node() || !DomSelectionNav.isInside(a.node(), b.node())));
        }
        return new Side(same ? prev : next, b, false, !same);
    }

    /** 位置 {@code p} より後ろに、行 {@code r} の見える物が無いか（折り返しで消えた空白だけが続く）。 */
    private boolean ends(Place p, Row r) {
        int k = hidden(r.line(), p.line(), p.at());
        if (k == p.at() || k == p.line().lineEnd(k)) return k > p.at();
        Row next = rowOf(p, p.line().item(k));
        return next != null && next.line() != r.line();
    }

    /** 段落の位置 {@code k} から、行に載っていない空白を越えた位置。 */
    private int hidden(LineFragment l, EditParagraph line, int k) {
        int end = line.lineEnd(k);
        while (k < end && EditParagraph.isSpace(line.text.charAt(k)) && covering(l, line.item(k)) < 0) k++;
        return k;
    }

    /** 物 {@code prev} と {@code next} の間で字の向きが変わり、{@code next} の側が段落の向きか。 */
    private boolean turns(Row r, Item prev, Item next) {
        return mixed(r) && rtl(r, prev) != r.rtl() && rtl(r, next) == r.rtl();
    }

    /** 右から左の段落か、右から左の字の載った行か。 */
    private static boolean mixed(Row r) {
        return r.rtl() || r.line().marks() != null && r.line().marks().rtl() != null;
    }

    /** 物 {@code it} を、行 {@code r} の右から左の段に置いたか（行に載っていない物は段落の向き）。 */
    private boolean rtl(Row r, Item it) {
        LineFragment l = r.line();
        int i = it.isObject() ? -1 : covering(l, it);
        for (int k = 0, n = l.pieces().length + l.atoms().length; it.isObject() && i < 0 && k < n; k++) {
            if (DomSelectionNav.isInside(it.node(), box(l, k).node)) i = k;
        }
        return i < 0 ? r.rtl() : l.rtl(i);
    }

    /** 位置 {@code p} のキャレットが立つ行（行を持たない物とブロックなら null）。 */
    @Nullable
    Row rowAt(Place p, boolean upstream) {
        if (p.line().solid) return null;
        Side s = side(p, upstream);
        if (s != null) return s.row();
        Item it = p.line().item(p.at());
        return it == null || it.kind() == EditParagraph.EMPTY ? null : rowOf(p, it);
    }

    /** 箱 {@code box} に並ぶ行の全部（段組なら列ごとの断片の全部。文書の順）。 */
    List<SceneLines.Block> linesOf(HtmlNode box) {
        if (box == container) return blocks;
        SceneLocation loc = view.locate(box);
        List<SceneLines.Block> out = new ArrayList<>(1);
        if (loc != null && !loc.displayNone()) {
            for (SceneLocation l : loc.layer().columnSlice() ? view.locateAll(box) : List.of(loc)) out.addAll(SceneLines.of(l, view.propertyTrees()));
        }
        container = box;
        return blocks = out;
    }

    /** 段落 {@code p} の物 {@code it} の載った行（行の始めの物が {@code it} より後ろでない、最後の行）。 */
    @Nullable
    private Row rowOf(Place p, Item it) {
        List<SceneLines.Block> all = linesOf(it.box() != null ? it.box() : p.block().box.node);
        if (all.isEmpty() && it.isText()) all = linesOf(it.node()); // flex・grid の直の文字は、自分が行を持つ
        int lo = 0, hi = all.size() - 1;
        while (lo < hi) {
            int m = (lo + hi + 1) >>> 1;
            if (startsAfter(all.get(m), 0, it)) hi = m - 1;
            else lo = m;
        }
        if (hi < 0) return null;
        SceneLines.Block b = all.get(lo);
        int from = 0, to = b.lines.length - 1;
        while (from < to) {
            int m = (from + to + 1) >>> 1;
            if (startsAfter(b, m, it)) to = m - 1;
            else from = m;
        }
        return to < 0 ? null : new Row(b, from);
    }

    /** 塊 {@code b} の {@code i} 行目（文書のどこの行か分からない行なら、その後ろの行）が、物 {@code it} より後ろで始まるか。 */
    private boolean startsAfter(SceneLines.Block b, int i, Item it) {
        for (int k = i; k < b.lines.length; k++) {
            DomPoint first = first(b.lines[k]);
            if (first == null) continue;
            if (first.node() == it.node()) return first.offset() > it.shown();
            return DomSelectionNav.compare(new DomPoint(first.node(), 0), new DomPoint(it.node(), 0)) > 0;
        }
        return true;
    }

    /** 行の最初の物（文書の順。箱の節と、箱の中身の位置。疑似要素は数えない。無ければ null）。 */
    @Nullable
    private DomPoint first(LineFragment l) {
        boolean ordered = l.marks() == null || l.marks().rtl() == null; // 左から右だけの行は、片の順が文書の順
        DomPoint first = null;
        for (LinePiece p : l.pieces()) {
            if (generated(p.text())) continue;
            boolean room = p.x() > 0 || !ordered && p.x() + p.width() < l.width();
            first = earlier(first, new DomPoint(p.text().node, base(p.text()) + (room ? beforeTabs(p.text(), p.start()) : p.start())));
            if (ordered) break;
        }
        for (PlacedFragment a : l.atoms()) {
            if (generated(a.frag().box)) continue;
            first = earlier(first, new DomPoint(a.frag().box.node, 0));
            if (ordered) break;
        }
        if (first != null || l.marks() == null || l.marks().end() == null) return first;
        BoxNode end = l.marks().end();
        return new DomPoint(end.node, end.text == null ? l.marks().endAt() : beforeTabs(end, l.marks().endAt()));
    }

    /** 文字の箱 {@code box} の {@code at} 番目の前に続くタブの始め（行の頭のタブは片に載らないが、その行のもの）。 */
    private static int beforeTabs(BoxNode box, int at) {
        while (at > 0 && box.text.charAt(at - 1) == '\t') at--;
        return at;
    }

    private static DomPoint earlier(@Nullable DomPoint a, DomPoint b) {
        if (a == null) return b;
        int order = a.node() == b.node() ? a.offset() - b.offset() : DomSelectionNav.compare(new DomPoint(a.node(), 0), new DomPoint(b.node(), 0));
        return order <= 0 ? a : b;
    }

    /** 行 {@code r} の最初の物の平文の位置（編集の文字も物も無い行なら -1）。 */
    int firstOffset(Row r) {
        DomPoint f = first(r.line());
        if (f == null) return -1;
        int object = text.objectAround(new DomPoint(f.node(), 0));
        if (object >= 0) return object;
        Place p = text.place(new DomPoint(f.node(), 0));
        int at = p.line().offsetOfShown(f.node(), f.offset());
        return at >= 0 ? p.base() + at : text.offsetOf(DomSelectionNav.beforeNode(f.node()));
    }

    // ---- 行の中の横の位置 ----

    /** 行 {@code r} に載った中身（疑似要素を除く）の、行の始めか終わり（{@code end}）の側の縁。 */
    private static float outerEdge(Row r, boolean end) {
        LineFragment l = r.line();
        boolean right = end != r.rtl();
        float x = Float.NaN;
        for (int i = 0, k = l.pieces().length, n = k + l.atoms().length; i < n; i++) {
            if (generated(box(l, i))) continue;
            float w = i < k ? l.pieces()[i].width() : l.atoms()[i - k].frag().width - (box(l, i).def.atomic() ? 1 : 0), e = right ? left(l, i) + w : left(l, i);
            if (Float.isNaN(x) || (right ? e > x : e < x)) x = e;
        }
        return Float.isNaN(x) ? 0 : x;
    }

    /** 段落の位置 {@code p} の、行 {@code r} の左端からの横の位置。{@code after} なら前の物の後ろの縁、でなければ後ろの物の手前の縁。 */
    private float edge(Row r, Place p, boolean after) {
        EditParagraph line = p.line();
        int k = p.at();
        float x = edgeOf(r, line.item(after ? k - 1 : k), after);
        if (!Float.isNaN(x)) return x;
        // 片に載らない空白（節の境目でまとまった空白・タブ・折り返しで消えた空白）: 前後の物の縁の間を等分する
        int lo = k, hi = k, from = line.lineStart(k), to = line.lineEnd(k);
        float a = Float.NaN, b = Float.NaN;
        while (lo > from && Float.isNaN(a = edgeOf(r, line.item(lo - 1), true)) && EditParagraph.isSpace(line.text.charAt(lo - 1))) lo--;
        while (hi < to && Float.isNaN(b = edgeOf(r, line.item(hi), false)) && EditParagraph.isSpace(line.text.charAt(hi))) hi++;
        if (Float.isNaN(a)) a = Float.isNaN(b) || lo == from ? 0 : b;
        if (Float.isNaN(b)) b = hi == to && line.text.lastIndexOf('\t', hi) >= lo ? r.line().width() : a; // 行の終わりのタブは幅を持つ
        return hi == lo ? a : a + (b - a) * (k - lo) / (hi - lo);
    }

    /** 物 {@code it} の後ろか手前の縁の横の位置（この行の片にも原子にも載っていなければ NaN）。 */
    private float edgeOf(Row r, Item it, boolean after) {
        LineFragment l = r.line();
        if (it.isObject()) return edgeOfObject(r, it.node(), after != rtl(r, it));
        int i = covering(l, it);
        if (i < 0) return Float.NaN;
        LinePiece p = l.pieces()[i];
        return xIn(r, i, (after ? it.shownEnd() : it.shown()) - base(p.text()) - p.start());
    }

    private float edgeOfObject(Row r, HtmlNode node, boolean right) {
        LineFragment l = r.line();
        float x = Float.NaN;
        for (PlacedFragment a : l.atoms()) {
            if (a.frag().box.node == node) return right ? a.x() + a.frag().width - (a.frag().box.def.atomic() ? 1 : 0) : a.x();
        }
        for (LinePiece p : l.pieces()) { // 行内の編集できない部分
            if (!DomSelectionNav.isInside(node, p.text().node)) continue;
            float e = right ? p.x() + p.width() : p.x();
            if (Float.isNaN(x) || (right ? e > x : e < x)) x = e;
        }
        if (!Float.isNaN(x)) return x;
        SceneLocation own = view.locate(node); // 行の外に置いた物（float・絶対配置）
        return own == null ? Float.NaN : r.block().inline(l, own.x() + (right ? own.w() - 1 : 0), own.y());
    }

    /** 物 {@code it} を載せた片の番号（無ければ -1）。 */
    int covering(LineFragment l, Item it) {
        for (int i = 0; i < l.pieces().length; i++) {
            LinePiece p = l.pieces()[i];
            if (p.text().node != it.node() || generated(p.text())) continue;
            int base = base(p.text());
            if (base + p.start() <= it.shown() && it.shownEnd() <= base + p.end()) return i;
        }
        return -1;
    }

    /** 片 {@code i} の先頭から {@code k} 文字の所の、行の左端からの横の位置。 */
    private float xIn(Row r, int i, int k) {
        LineFragment l = r.line();
        LinePiece p = l.pieces()[i];
        String s = p.string();
        int at = Math.clamp(k, 0, s.length());
        Style style = style(r, p);
        OutlineFontFace face = face(style);
        if (face == null) return p.x() + p.width() * (l.rtl(i) ? s.length() - at : at) / Math.max(1, s.length());
        float[] xs = face.positions(BidiText.visualRun(s, l.rtl(i)), style.facts.fontStyle);
        if (!l.rtl(i)) return p.x() + xs[Math.min(at, xs.length - 1)];
        return p.x() + p.width() - (xs[xs.length - 1] - xs[Math.clamp(xs.length - 1 - at, 0, xs.length - 1)]);
    }

    @Nullable
    private LinePiece pieceNear(LineFragment l, Item it, float x) {
        int i = covering(l, it);
        if (i >= 0) return l.pieces()[i];
        LinePiece best = null;
        for (LinePiece p : l.pieces()) if (best == null || distance(x, p.x(), p.width()) < distance(x, best.x(), best.width())) best = p;
        return best;
    }

    /** 箱の中身 {@code box} の {@code k} 番目の平文の位置。 */
    private int offsetOfText(BoxNode box, int k) {
        Place p = text.place(new DomPoint(box.node, 0));
        int at = p.line().offsetOfShown(box.node, base(box) + k);
        return at >= 0 ? p.base() + at : text.offsetOf(new DomPoint(box.node, 0));
    }

    /** {@code ::first-letter} で分けた文字の箱の、元の文字の箱の中の始まり（分けていなければ 0）。 */
    private int base(BoxNode box) {
        if (box.firstLetterBox()) return 0;
        BoxNode own = view.boxOf(box.node);
        return own == null || own == box || own.text == null ? 0 : Math.max(0, own.text.length() - box.text.length());
    }

    /** 編集する文字を持たない箱（疑似要素）か。 */
    static boolean generated(BoxNode box) {
        return box.uneditable();
    }

    // ---- 書体 ----

    private static Style style(Row r, LinePiece p) {
        return firstLine(r, p.text().style);
    }

    private static Style firstLine(Row r, Style style) {
        BoxNode owner = r.block().box.layer().source().box;
        return r.index() == 0 && r.block().firstLine ? FirstLine.of(style, owner.style, owner.firstLine()) : style;
    }

    private float glyphHeight(Style style) {
        FontStyle st = style.facts.fontStyle;
        OutlineFontFace face = face(style);
        return Math.max(1f, face != null ? face.ascent(st) + face.descent(st) : st.fontSizePx() * 1.2f);
    }

    /** 行の無い空のブロックに、文字が入ったときにできる行の高さ（整形は行を作っていないので、整形と同じ口でここで求める）。 */
    private float strut(Style style) {
        return Baselines.lineHeight(style, face(style));
    }

    private float ascent(Style style) {
        OutlineFontFace face = face(style);
        return face != null ? face.ascent(style.facts.fontStyle) : style.facts.fontStyle.fontSizePx();
    }

    @Nullable
    private OutlineFontFace face(Style style) {
        return TextFieldOverlay.face(view.host().fontResolver(), style.inherited.fontFamily, style.inherited.language);
    }
}
