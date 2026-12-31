package io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines;

import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines.Row;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines.Spot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock.Place;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLines;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 点や今の行から、当たる行を探す（BX-381。クリックとドラッグ、上下の移動）。
 *
 * <p>探す範囲は箱の入れ子に沿って広げる。点は、それを含む最も内側の箱の行（無ければ 1 つ外の箱）に当たり、箱の間の隙間は後ろの行に当たる。上下の移動は、
 * 今の行の箱から外へ、出てきた子より先にある最初の行を選ぶ。こうすると、横に並ぶ箱（flex・表・float・段組）の隣の列の行を、上下の行と取り違えない。</p>
 *
 * <p>行の積まれる向きの帯に掛からない部分木へは下りない（{@link SceneLines#visit}）ので、費用は文書の大きさに比例しない。</p>
 */
public final class LineSearch implements SceneLines.Visitor {
    /**
     * 見つけた行。{@code rect} は行の矩形、{@code lane} は行を並べる箱の矩形（横に並ぶ箱を見分ける。どちらも文書の座標）。{@code row} が null なら
     * 行を持たない物（{@code <hr>} ほか 1 行を占める物・中身の無いブロック）で、{@code at} がその平文の位置。{@code turned} は、行の向きの違う箱
     * （横書きの中の縦書きなど。中の行は、入ってから選ぶ）。
     */
    private record Found(@Nullable Row row, int at, float[] rect, float[] lane, @Nullable SceneLocation turned) { }

    private final EditLines lines;
    private final SceneLocation box;
    /** 行の書字方向と、行の積まれる向きが横か（縦書き）・右から左か。 */
    private final int flow;
    private final boolean vertical, flipped;
    /** 探す向き（1: 後ろの行、-1: 前の行）・始める所・広さ。{@code touching} なら始める所に掛かる行も数える。 */
    private final int dir;
    private final float from, reach;
    private final boolean touching;
    private final List<Found> found = new ArrayList<>();

    private LineSearch(EditLines lines, SceneLocation box, int dir, float from, float reach, boolean touching) {
        this.lines = lines;
        this.box = box;
        this.flow = flow(box);
        this.vertical = WritingModes.isVertical(flow);
        this.flipped = WritingModes.blockFromRight(flow);
        this.dir = dir;
        this.from = from;
        this.reach = reach;
        this.touching = touching;
    }

    /** 箱 {@code box} の行の書字方向（座標の写し方が同じものは同じ値）。 */
    private static int flow(SceneLocation box) {
        return WritingModes.coordinates(WritingModes.flowOf(box.layer().source().box.style.inherited.writingMode));
    }

    // ---- 当たり ----

    /** 文書の座標の点に最も近いキャレットの場所（編集の根が描かれていなければ null）。 */
    @Nullable
    public static Spot hit(EditLines lines, float px, float py) {
        SceneLocation root = lines.view.locate(lines.text.host());
        if (root == null) return null;
        List<SceneLocation> under = under(lines, root, px, py);
        for (int i = under.size() - 1; i >= 0; i--) {
            Spot s = near(lines, under.get(i), px, py);
            if (s != null) return s;
        }
        return null;
    }

    /** 箱 {@code box} の中で、点のある行か、無ければ後ろの行、それも無ければ前の行の、点に最も近い場所。 */
    @Nullable
    private static Spot near(EditLines lines, SceneLocation box, float px, float py) {
        int flow = flow(box);
        boolean vertical = WritingModes.isVertical(flow);
        float level = vertical ? WritingModes.blockFromRight(flow) ? -px : px : py, goal = vertical ? py : px;
        Spot s = first(lines, box, 1, level, goal, true, level);
        return s != null ? s : first(lines, box, -1, level, goal, true, level);
    }

    /**
     * 行 {@code r} の、行内方向の位置 {@code goal}（文書の座標）に最も近い場所。最も近い物が中に行を持つ塊（{@code inline-block}）なら、その中の行へ
     * 入る（{@code dir} の向きで最初の行。{@code dir} が 0 なら、行の積まれる向きの位置 {@code level} の行）。
     */
    private static Spot spotIn(EditLines lines, Row r, float goal, int dir, float level) {
        int i = lines.nearest(r, goal);
        HtmlNode cluster = i < 0 ? null : lines.cluster(r, i);
        if (cluster == null) return lines.spotAt(r, i, goal);
        SceneLocation box = lines.view.locate(cluster);
        Spot in = box == null || box.displayNone() ? null : inside(lines, box, flow(r.block().box), goal, dir, level);
        return in != null ? in : new Spot(lines.text.offsetOf(DomSelectionNav.beforeNode(cluster)));
    }

    /**
     * 外の行から箱 {@code box} の中へ入った場所。{@code goal} と {@code level} は、書字方向 {@code flow} の外の行の軸。行の向きが同じなら、来た側の縁に
     * 近い行。違うなら、点は箱の軸で測り直し、上下の移動は文書の順の最初の行（前へ戻るなら最後の行）に入る。
     */
    @Nullable
    private static Spot inside(EditLines lines, SceneLocation box, int flow, float goal, int dir, float level) {
        if (dir == 0) {
            boolean vertical = WritingModes.isVertical(flow);
            return near(lines, box, vertical ? WritingModes.blockFromRight(flow) ? -level : level : goal, vertical ? goal : level);
        }
        if (flow(box) == flow) {
            LineSearch back = new LineSearch(lines, box, -dir, 0, 0, false); // 来た側の縁から
            return first(lines, box, dir, back.edge(rect(box)) - dir, goal, false, level);
        }
        Place p = lines.text.place(new DomSelectionNav.DomPoint(box.node(), dir > 0 ? 0 : DomSelectionNav.size(box.node())));
        Row r = lines.rowAt(p, dir < 0);
        return r == null ? new Spot(p.offset()) : spotIn(lines, r, goal, dir, level);
    }

    /** 点を含む箱の道（編集の根から最も内側まで。重なる箱は、上に描くもの: 位置を指定した箱・float・流れの中の箱の順で、同じなら後のもの）。 */
    private static List<SceneLocation> under(EditLines lines, SceneLocation root, float px, float py) {
        List<SceneLocation> path = new ArrayList<>(List.of(root));
        SceneLines.visit(root, lines.view.propertyTrees(), new SceneLines.Visitor() {
            @Override
            public boolean near(float x0, float y0, float x1, float y1) {
                return x0 <= px && px < x1 && y0 <= py && py < y1;
            }

            @Override
            public boolean enter(SceneLocation at) {
                BoxNode b = at.layer().source().box;
                if (at == root || b == null || at.anonymous()) return true;
                if (EditLines.generated(b) || EditBlock.isAtom(b)) return false;
                if ((EditBlock.isBlock(b) || b.kind.atomicInline()) && near(at.x(), at.y(), at.x() + at.w(), at.y() + at.h())
                        && near(at.portX(), at.portY(), at.portX() + at.portW(), at.portY() + at.portH())) {
                    int n = path.size();
                    while (!DomSelectionNav.isInside(path.get(n - 1).node(), at.node())) n--;
                    if (n < path.size() && layer(b) < layer(path.get(n).layer().source().box)) return false;
                    path.subList(n, path.size()).clear();
                    path.add(at);
                }
                return true;
            }

            private static int layer(BoxNode b) {
                return b.outOfFlowPositioned() ? 2 : b.style.facts.floating ? 1 : 0;
            }

            @Override
            public void block(SceneLines.Block b) { }
        });
        return path;
    }

    // ---- 上下 ----

    /** 場所 {@code s} から {@code dir} の向き（1: 後ろの行、-1: 前の行）の行の、同じ行内方向の位置に最も近い場所。隣の行が無ければ文書の端。 */
    public static Spot move(EditLines lines, Spot s, int dir) {
        float[] c = lines.caret(s);
        Place p = lines.text.place(s.at());
        Row row = lines.rowAt(p, s.upstream());
        SceneLocation box = row != null ? row.block().box : lines.view.locate(p.line().item(0).node());
        if (c == null || box == null) return s;
        LineSearch axis = new LineSearch(lines, box, dir, 0, 0, false);
        float goal = Float.isNaN(s.goal()) ? (float) Math.floor(c[axis.vertical ? 1 : 0]) : s.goal(); // 描くキャレットの画素（Chrome と同じ）
        Found here = axis.found(row, s.at(), box), next = axis.beside(here);
        if (next != null) { // 同じ段落の次の行か、隣の段の始め（段の中の位置を保つ）
            if (dir * (axis.middle(next.rect()) - axis.middle(here.rect())) < 0) goal += axis.start(next.rect(), true) - axis.start(here.rect(), true);
            return axis.spot(next, goal, 0).toward(goal);
        }
        float from = axis.edge(here.rect());
        for (boolean inside = row != null; ; inside = true) { // 行を持つ箱の中の後ろ（行の間に挟まったブロック）から、外の箱へ
            if (inside) {
                Spot to = first(lines, box, dir, from, goal, false, 0);
                if (to != null) return to.toward(goal);
                from = axis.edge(rect(box));
            }
            if (box.node() == lines.text.host()) break;
            SceneLocation outer = container(lines, box.node());
            if (outer == null || flow(outer) != axis.flow) break;
            box = outer;
        }
        Found flow = axis.flowNext(p); // 形の上では先に行が無いか、外の箱と行の向きが違う: 文書の順の隣の段落
        return (flow != null ? axis.spot(flow, goal, 0) : new Spot(dir > 0 ? lines.text.length() : 0)).toward(goal);
    }

    /** 節 {@code node} を囲む、行を割る箱（{@code display: contents} と行内の要素は飛ばす）。 */
    @Nullable
    private static SceneLocation container(EditLines lines, HtmlNode node) {
        for (HtmlNode n = node.parent(); n != null; n = n.parent()) {
            BoxNode b = lines.view.boxOf(n);
            if (n == lines.text.host() || b != null && (EditBlock.isBlock(b) || b.kind.atomicInline())) return lines.view.locate(n);
        }
        return null;
    }

    /**
     * 今の行 {@code here} と中身の続く、隣の行: 同じ並びの次の行（段組で分けた箱なら次の段の始めも）か、段の終わりなら次の段の始めの段落（文書の順で
     * 次の段落が、流れの中で横に並ぶ）。
     */
    @Nullable
    private Found beside(Found here) {
        Row r = here.row();
        if (r != null) {
            int i = r.index() + dir;
            if (i >= 0 && i < r.block().lines.length) return found(new Row(r.block(), i), -1, r.block().box);
            if (r.block().box.layer().columnSlice()) {
                List<SceneLines.Block> all = lines.linesOf(r.node());
                for (int k = 0; k < all.size(); k++) {
                    SceneLines.Block n = all.get(k).box.layer() == r.block().box.layer() && k + dir >= 0 && k + dir < all.size() ? all.get(k + dir) : null;
                    if (n != null && n.box.layer() != r.block().box.layer() && n.lines.length > 0) return found(new Row(n, dir > 0 ? 0 : n.lines.length - 1), -1, n.box);
                }
            }
        }
        Found next = flowNext(lines.text.place(here.at()));
        if (next == null || overlaps(here.lane(), next.lane()) || dir * (middle(next.rect()) - middle(here.rect())) > 0) return null;
        for (HtmlNode n = here.row() != null ? r.node() : box.node(); n != null && n != lines.text.host(); ) { // 間の箱が全て流れか
            SceneLocation outer = container(lines, n);
            if (outer == null || flow(outer) != flow) return null;
            n = outer.node();
            if (DomSelectionNav.isInside(n, next.row() != null ? next.row().node() : lines.text.place(next.at()).line().item(0).node())) {
                BoxKind k = outer.layer().source().box.kind;
                return k == BoxKind.BLOCK || k == BoxKind.INLINE_BLOCK || k == BoxKind.TABLE_CELL ? next : null;
            }
        }
        return null;
    }

    /** 文書の順で、段落 {@code p} の隣の段落の手前の行（無ければ null）。 */
    @Nullable
    private Found flowNext(Place p) {
        int at = dir > 0 ? p.base() + p.line().length() + 1 : p.base() - 1;
        if (at < 0 || at > lines.text.length()) return null;
        Place q = lines.text.place(at);
        Row r = lines.rowAt(q, dir < 0);
        SceneLocation loc = r != null ? r.block().box : lines.view.locate(q.line().item(0).node());
        return loc == null ? null : found(r, r != null ? -1 : q.base(), loc);
    }

    // ---- 行を集める ----

    /**
     * 箱 {@code box} の中で、行の積まれる向きの位置 {@code from} から {@code dir} の側にある最初の行の、{@code goal} に最も近い場所（無ければ null）。
     * 横に並ぶ箱があれば、それぞれの最初の行のうち {@code goal} に最も近い箱のもの。
     */
    @Nullable
    private static Spot first(EditLines lines, SceneLocation box, int dir, float from, float goal, boolean touching, float level) {
        for (float reach = 64; ; reach *= 8) { // 近くに無ければ、広げて探す
            LineSearch s = new LineSearch(lines, box, dir, from, reach, touching);
            SceneLines.visit(box, lines.view.propertyTrees(), s);
            Found f = s.pick(goal);
            if (f != null && (s.gap(goal, f.lane()) == 0 || reach > 500)) return s.spot(f, goal, level);
            if (reach > 1e7f) return null;
        }
    }

    private Spot spot(Found f, float goal, float level) {
        if (f.turned() != null) {
            Spot s = inside(lines, f.turned(), flow, goal, touching ? 0 : dir, level);
            return s != null ? s : new Spot(f.at());
        }
        if (f.row() != null) return spotIn(lines, f.row(), goal, touching ? 0 : dir, level);
        Place p = lines.text.place(f.at());
        if (!p.line().solid) return new Spot(f.at());
        boolean rule = "hr".equals(p.line().item(0).node().tag); // 幅いっぱいの線は、来た向きの手前の側
        boolean after = rule ? dir < 0 && !touching : goal > start(f.rect(), true) + size(f.rect(), true) / 2 != p.block().box.style.facts.rtl;
        return new Spot(f.at() + (after ? 1 : 0));
    }

    @Override
    public boolean near(float x0, float y0, float x1, float y1) {
        float[] r = {x0, y0, x1 - x0, y1 - y0};
        float a = start(r, false), b = a + size(r, false);
        return dir > 0 ? b >= from && a <= from + reach : b >= from - reach && a <= from;
    }

    @Override
    public boolean enter(SceneLocation at) {
        BoxNode b = at.layer().source().box;
        if (b == null || at.anonymous()) return true;
        if (EditLines.generated(b)) return false;
        boolean root = at.layer() == box.layer();
        if (!root && b.kind.atomicInline()) return false; // 行内の塊は、それを載せた行が代わりをする
        boolean atom = !root && EditBlock.isAtom(b);
        if (!root && !atom && EditBlock.isBlock(b) && flow(at) != flow) {
            Place p = lines.text.place(new DomSelectionNav.DomPoint(b.node, 0));
            if (DomSelectionNav.isInside(b.node, p.line().item(p.at()).node())) add(new Found(null, p.offset(), rect(at), rect(at), at));
            return false;
        }
        if (EditBlock.isBlock(b) && (atom || at.layer().children.size == 0 && (at.layer().source().frag == null || at.layer().source().frag.lines == null))) {
            Place p = lines.text.place(atom ? DomSelectionNav.beforeNode(b.node) : new DomSelectionNav.DomPoint(b.node, 0));
            EditParagraph.Item it = p.line().item(p.at());
            if (it != null && it.node() == b.node && (p.line().solid ? !p.line().island : it.kind() == EditParagraph.EMPTY)) add(found(null, p.offset(), at));
        }
        return !atom;
    }

    @Override
    public void block(SceneLines.Block b) {
        for (int i = 0; i < b.lines.length; i++) {
            Row r = new Row(b, i);
            Found f = found(r, -1, b.box);
            if (accepts(f.rect()) && lines.firstOffset(r) >= 0) add(f);
        }
    }

    private Found found(@Nullable Row row, int at, SceneLocation loc) {
        float[] lane = rect(loc);
        return new Found(row, at, row != null ? row.rect() : lane, lane, null);
    }

    private static float[] rect(SceneLocation b) {
        return new float[] {b.x(), b.y(), b.w(), b.h()};
    }

    private void add(Found f) {
        if (accepts(f.rect()) && (f.row() == null || f.row().block().shows(f.rect(), box))) found.add(f);
    }

    /** 矩形 {@code r} の行が、始める所の先にあるか。 */
    private boolean accepts(float[] r) {
        float at = !touching ? middle(r) : dir > 0 ? start(r, false) + size(r, false) : start(r, false);
        return dir > 0 ? at > from && at <= from + reach + size(r, false) : at < from && at >= from - reach - size(r, false);
    }

    /** 集めた行のうち、同じ列の手前に別の行が無いものから、{@code goal} に最も近いもの。 */
    @Nullable
    private Found pick(float goal) {
        found.sort(Comparator.comparingDouble(f -> dir * middle(f.rect())));
        List<Found> firsts = new ArrayList<>();
        for (Found f : found) {
            boolean behind = false;
            for (Found g : firsts) behind |= overlaps(f.lane(), g.lane()) && dir * (middle(f.rect()) - edge(g.rect())) >= 0;
            if (!behind) firsts.add(f);
        }
        Found best = null;
        for (Found f : firsts) {
            if (best == null || gap(goal, f.lane()) < gap(goal, best.lane())
                    || gap(goal, f.lane()) == gap(goal, best.lane()) && gap(goal, f.rect()) < gap(goal, best.rect())) best = f;
        }
        return best;
    }

    // ---- 軸 ----

    /** 矩形の始め（{@code inline} なら行内方向、でなければ行の積まれる向き）。 */
    private float start(float[] r, boolean inline) {
        if (vertical == inline) return r[1];
        return !inline && flipped ? -(r[0] + r[2]) : r[0];
    }

    private float size(float[] r, boolean inline) {
        return vertical == inline ? r[3] : r[2];
    }

    private float middle(float[] r) {
        return start(r, false) + size(r, false) / 2;
    }

    /** 矩形の、進む向きの側の縁。 */
    private float edge(float[] r) {
        return start(r, false) + (dir > 0 ? size(r, false) : 0);
    }

    /** 行内方向の位置 {@code goal} の、矩形からの距離。 */
    private float gap(float goal, float[] r) {
        float a = start(r, true);
        return goal < a ? a - goal : Math.max(0, goal - a - size(r, true));
    }

    /** 2 つの矩形の行内方向の範囲が重なるか。 */
    private boolean overlaps(float[] a, float[] b) {
        return Math.min(start(a, true) + size(a, true), start(b, true) + size(b, true)) - Math.max(start(a, true), start(b, true)) > 1;
    }
}
