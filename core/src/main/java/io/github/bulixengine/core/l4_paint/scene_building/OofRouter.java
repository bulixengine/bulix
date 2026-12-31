package io.github.bulixengine.core.l4_paint.scene_building;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.OofPath;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.OofBase;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.OofRoute;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.OofRouteTable;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayerProps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneNodes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流れの外の層を描く順の親へ通す（BX-313 ①。計画書 §3.5「BX-313 ① の設計」）。{@link SceneEmitter} の 1 回の組み立ての間だけ使う作業領域で、記憶ではない
 * （層の控えが持つ通す列 {@code LayerSource#routes} が記憶の鍵の一部）。
 *
 * <p>包含ブロック C が流れの外の断片を置くとき、道（{@link OofPath}）の上に C を作らない重ねの文脈（不透明度・{@code clip-path}・マスク・混合・
 * {@code isolation}・z-index のある flex と grid の項目）があれば、最も内側のもの（主）の層の子に置く（{@link #originate}）。項は道に沿って子へ渡り
 * （{@link #receive}）、子を組む間だけ層ごとに積む（{@link #enter}・{@link #exit}）。主はその子の並びの文書の順の位置に置く。道はブロック水準の箱・
 * 行の中のインラインの箱（行を持つ箱の層が通す。{@link #throughInlines}）・原子・sticky の箱を通り（BX-313C。以前はインラインと sticky で止めた）、
 * 間の層がスクロール・sticky で動くなら層は位置の基準（{@link OofBase}）から置く。{@code display: contents} の箱は層を作らないので飛ばす。
 * top layer の箱は包含ブロックに置く。</p>
 *
 * <p>主に届かなかった項（道の層が組まれなかった）は包含ブロックが置き、数を {@link #misses} に数える（テストで 0 に固定する）。</p>
 *
 * <p>計算量（BX-313B）: 子へ渡す項が多い層は、項を次の子の箱で分けた表（{@link OofRouteTable}。その層の子を組む間だけ）を 1 度作って子ごとに引き、
 * 受ける項の数だけの列を作る（以前は子ごとに全ての項を比べ、当たると全ての項の数の枠を確保した。兄弟 N 個に各 1 項で二次）。包含ブロックが置いた
 * 項は {@code f.oof} と同じ添字に並べ（{@link #originate}）、置いたかを添字で引く。比べた回数と確保した枠の数は {@link #visits}・
 * {@link #slots}（試験が子の数に比例することを見る）。</p>
 */
final class OofRouter {
    /** 子へ渡す項がこれより多い層は、次の子の箱で引く表を作る（少なければ並びを順に比べる）。 */
    private static final int TABLE_OVER = 4;
    /** 層ごとの、子へ渡す項・包含ブロックとして通した項（{@code f.oof} と同じ添字。通さない断片は null）・自分が置く項・子へ渡す項の表と、子の位置に足す基準。 */
    private OofRoute[][] pass = new OofRoute[8][], own = new OofRoute[8][], hosted = new OofRoute[8][];
    private OofRouteTable[] groups = new OofRouteTable[8];
    /** 層ごとの、子へ渡す全ての項が同じ子へ入るならその箱（道の上の 1 本道。表を作らない）。{@link #ONE_UNKNOWN} はまだ調べていない。 */
    private Object[] one = new Object[8];
    private static final Object ONE_UNKNOWN = new Object(), ONE_MIXED = new Object();
    private float[] baseX = new float[8], baseY = new float[8];
    private int depth, misses;
    private long visits, slots;

    /** 直近の組み立てで、主に届かず包含ブロックに置いた項の数。 */
    int misses() { return misses; }

    /** 直近の組み立てで、項を振り分け・層を差し込むために比べた回数（BX-313B）。 */
    long visits() { return visits; }

    /** 直近の組み立てで、項の列と表に確保した要素の枠の数（BX-313B）。 */
    long slots() { return slots; }

    void visited(int n) { visits += n; }

    /** 組み立ての初め。 */
    void begin() {
        reset();
        misses = 0;
        visits = slots = 0;
    }

    /** 組み立ての終わり（例外で抜けたときも積んだ層を捨てる）。 */
    void reset() {
        for (int i = 0; i < depth; i++) {
            pass[i] = own[i] = hosted[i] = null;
            groups[i] = null;
            one[i] = null;
        }
        depth = 0;
    }

    /**
     * 箱 {@code b} の層（親の子の位置 {@code (x, y)}。親が {@link #base} を決めたならそれを足した所が親の border-box からの位置）が受ける項
     * （無ければ null）。同じ箱の断片が複数の列に現れれば、それぞれが同じ項を受ける（置いた印は共有。先の断片が置けば後の断片は置かない）。
     */
    OofRoute[] receive(BoxNode b, float x, float y) {
        int d = depth - 1;
        OofRoute[] rs = d >= 0 ? pass[d] : null;
        if (rs == null) return null;
        float cx = x + baseX[d], cy = y + baseY[d];
        OofRoute[] out;
        if (rs.length > TABLE_OVER && one(d) != ONE_MIXED) { // 全ての項が同じ子へ入る（道の上の 1 本道）
            if (one[d] != b) return null;
            out = new OofRoute[rs.length];
            for (int i = 0; i < rs.length; i++) out[i] = rs[i].enter(cx, cy);
        } else if (rs.length > TABLE_OVER) {
            OofRouteTable g = groups(d);
            int at = g.find(b);
            visits += g.takeProbes();
            if (at < 0) return null;
            int from = g.from(at), n = g.count(at);
            out = new OofRoute[n];
            for (int i = 0; i < n; i++) out[i] = g.route(from + i).enter(cx, cy);
        } else {
            int n = 0;
            for (OofRoute r : rs) if (r.next != null && r.next.box == b) n++;
            visits += rs.length;
            if (n == 0) return null;
            out = new OofRoute[n];
            n = 0;
            for (OofRoute r : rs) if (r.next != null && r.next.box == b) out[n++] = r.enter(cx, cy);
        }
        slots += out.length;
        return out;
    }

    /**
     * 箱 {@code b} の層の子を組み始める: 受けた項 {@code in} のうち {@code b} が主のものは置く項、ほかと {@code originated}（{@link #originate}。
     * 通さない断片は null）は子へ渡す項。
     */
    void enter(OofRoute[] in, OofRoute[] originated, BoxNode b) {
        if (depth == pass.length) {
            int n = depth * 2;
            pass = Arrays.copyOf(pass, n);
            own = Arrays.copyOf(own, n);
            hosted = Arrays.copyOf(hosted, n);
            groups = Arrays.copyOf(groups, n);
            one = Arrays.copyOf(one, n);
            baseX = Arrays.copyOf(baseX, n);
            baseY = Arrays.copyOf(baseY, n);
        }
        int here = 0, down = 0, made = 0;
        if (in != null) for (OofRoute r : in) if (r.host == b) here++;
        if (in != null) down = in.length - here;
        if (originated != null) for (OofRoute r : originated) if (r != null) made++;
        OofRoute[] h = here == 0 ? null : new OofRoute[here], p;
        if (made == 0 && here == 0) {
            p = in; // 全て子へ渡す: 受けた列をそのまま使う（書き換えるときは写す）
        } else {
            p = down + made == 0 ? null : new OofRoute[down + made];
            here = down = 0;
            if (in != null) {
                for (OofRoute r : in) {
                    if (r.host == b) h[here++] = r;
                    else p[down++] = r;
                }
            }
            if (originated != null) for (OofRoute r : originated) if (r != null) p[down++] = r;
            slots += here + down;
        }
        for (int i = 0; p != null && i < p.length; i++) {
            OofRoute r = pastContents(p[i]);
            if (r == p[i]) continue;
            if (p == in) {
                p = in.clone();
                slots += p.length;
            }
            p[i] = r;
        }
        pass[depth] = p;
        own[depth] = originated;
        hosted[depth] = h;
        groups[depth] = null;
        one[depth] = ONE_UNKNOWN;
        baseX[depth] = baseY[depth] = 0f;
        depth++;
    }

    /** 層を作らない {@code display: contents} の段を飛ばした項（子は親の層の子）。 */
    private static OofRoute pastContents(OofRoute r) {
        while (r.next != null && r.next.box.kind == BoxKind.CONTENTS && r.next.inner != null) r = r.enter(0f, 0f);
        return r;
    }

    /**
     * 行を持つ今の層の子へ渡す項を、行の中のインラインの箱（原子でない。{@code display: contents} を含む）の段の先へ進める（BX-313C）: インラインの
     * 箱は座標の原点でないので位置はそのまま。インラインの箱が主の項は子へ渡さず、主の箱ごとに返す（行を組んだ後に、その箱の下書きの子に置く。
     * {@link OofHosting#intoInlines}）。無ければ null。
     */
    Map<BoxNode, List<OofRoute>> throughInlines() {
        int d = depth - 1;
        OofRoute[] rs = d >= 0 ? pass[d] : null;
        if (rs == null) return null;
        Map<BoxNode, List<OofRoute>> hosted = null;
        OofRoute[] out = rs; // 書き換えるときだけ写す（受けた列は層の通す列でもある）
        int keep = 0;
        for (int i = 0; i < rs.length; i++) {
            OofRoute r = rs[i];
            visits++;
            while (r.next != null && r.next.inner != null && r.host != r.next.box
                    && (r.next.box.kind == BoxKind.INLINE || r.next.box.kind == BoxKind.CONTENTS)) r = r.enter(0f, 0f);
            boolean hostedHere = r.next != null && r.host == r.next.box && r.next.box.kind == BoxKind.INLINE;
            if ((hostedHere || r != rs[i]) && out == rs) {
                out = Arrays.copyOf(rs, rs.length);
                slots += out.length;
            }
            if (hostedHere) {
                if (hosted == null) hosted = new IdentityHashMap<>();
                hosted.computeIfAbsent(r.host, h -> new ArrayList<>(2)).add(r.enter(0f, 0f)); // 次の段は主の子（並びの文書の順に使う）
                continue;
            }
            out[keep++] = r;
        }
        if (out == rs) return null; // 行の中を通る項は無い（{@link #wants} が作った表も使える）
        pass[d] = keep == 0 ? null : keep == out.length ? out : Arrays.copyOf(out, keep);
        groups[d] = null;
        one[d] = ONE_UNKNOWN;
        return hosted;
    }

    void exit() {
        depth--;
        pass[depth] = own[depth] = hosted[depth] = null;
        groups[depth] = null;
        one[depth] = null;
    }

    /** 今の層の子の位置に足す基準（一様なチャンクの子はチャンクの位置から）。 */
    void base(float x, float y) {
        baseX[depth - 1] = x;
        baseY[depth - 1] = y;
    }

    /** 今の層が主として置く項（無ければ null）。 */
    OofRoute[] hosted() {
        return depth > 0 ? hosted[depth - 1] : null;
    }

    /**
     * 今の層（包含ブロック）が置いた {@code i} 番目の断片（{@code f.oof[i]}）を主に置いたか（置いたなら包含ブロックは置かない。置けなかった項は数える）。
     * 断片ごとの印なので、同じ箱が複数の列に現れても取り違えない。
     */
    boolean routedAway(int i) {
        OofRoute[] rs = depth > 0 ? own[depth - 1] : null;
        OofRoute r = rs != null ? rs[i] : null;
        if (r == null) return false;
        if (r.isPlaced()) return true;
        misses++;
        return false;
    }

    /**
     * 今の層が子へ渡す項のうち、流れのチャンク {@code fc} の子が受けるものがあるか（あればチャンクを使い回さず、窓の外でも組む）。行の中の箱は断片に
     * 現れないことがあるので（中身が流れの外の箱だけのインラインの箱）、箱の並びで見る。{@link #throughInlines} より前に呼ぶ。
     */
    boolean wants(FlowChunk fc) {
        int d = depth - 1;
        if (d < 0 || pass[d] == null) return false;
        for (LayoutFragment c : fc.frags) if (c.box != null && takes(d, c.box)) return true;
        if (!fc.hasInline()) return false;
        boolean[] hit = {false};
        fc.forEachChild(c -> hit[0] = hit[0] || takesAny(d, c));
        return hit[0];
    }

    private boolean takesAny(int d, BoxNode c) {
        if (c.kind != BoxKind.CONTENTS) return takes(d, c);
        for (int i = 0, n = c.flow.size(); i < n; i++) if (takesAny(d, c.flow.get(i))) return true;
        return false;
    }

    /** 層 {@code d} の子へ渡す項のどれかが、子の箱 {@code box} へ入るか。 */
    private boolean takes(int d, BoxNode box) {
        OofRoute[] rs = pass[d];
        if (rs.length <= TABLE_OVER) {
            visits += rs.length;
            for (OofRoute r : rs) if (r.next != null && r.next.box == box) return true;
            return false;
        }
        if (one(d) != ONE_MIXED) {
            visits++;
            return one[d] == box;
        }
        OofRouteTable g = groups(d);
        boolean hit = g.find(box) >= 0;
        visits += g.takeProbes();
        return hit;
    }

    /** 層 {@code d} の子へ渡す全ての項が入る同じ子の箱（項が 1 本道でなければ {@link #ONE_MIXED}。調べるのは層ごとに 1 度）。 */
    private Object one(int d) {
        if (one[d] != ONE_UNKNOWN) return one[d];
        OofRoute[] rs = pass[d];
        Object box = null;
        for (OofRoute r : rs) {
            visits++;
            Object b = r.next != null ? r.next.box : null;
            if (b == null || (box != null && b != box)) {
                box = ONE_MIXED;
                break;
            }
            box = b;
        }
        return one[d] = box != null ? box : ONE_MIXED;
    }

    private OofRouteTable groups(int d) {
        OofRouteTable g = groups[d];
        if (g == null) {
            groups[d] = g = new OofRouteTable(pass[d]);
            slots += g.slots();
            visits += g.takeProbes();
        }
        return g;
    }

    /**
     * 包含ブロック {@code f}（最新の箱の表 {@code latest}・{@code display}・物理の枠 {@code frame}）が置いた流れの外の断片のうち、包含ブロックより内側の層に
     * 置くものの項（{@code f.oof} と同じ添字。通さない断片は null。どれも通さなければ null）。部分木の最新の箱はたどってあること。
     *
     * <p>置く層（主）は道の段のうち、重ねの文脈か、後に位置指定の中身を描くかもしれない兄弟がある最も内側の段（BX-313C ②。{@link #laterMayPaint}。
     * 無い段は浅い層で文書の順に差し込んでも同じ順）。スクロールコンテナの中へは、より内側に重ねの文脈があるときだけ入る（順のためだけには
     * 入らない: 窓の外の行を組まず、スクロールを 1 つの節にまとめられる）。道の途中に流れの外の箱があれば、その箱が同じ規則で置かれた層を
     * 通る道に組み替える（{@link #through}）。</p>
     */
    static OofRoute[] originate(LayoutFragment f, Display display, SceneInlineBuilder.Frame frame, LatestBoxes latest) {
        OofRoute[] out = null;
        for (int i = 0; i < f.oof.length; i++) {
            PlacedFragment p = f.oof[i];
            OofPath path = p.path();
            BoxNode box = p.frag().box;
            // 直下の子・Top Layer の箱は包含ブロックに置く（Top Layer の所属は最新の箱が写した対話状態。BX-313A）
            if (path == null || path.inner == null || box == null || latest.of(box).topLayer() != 0) continue;
            OofPath route = path;
            BoxNode host = null;
            boolean hostMoves = false;
            if (!nestsOof(path, latest)) {
                boolean moves = false, inScroller = false, parentFlexGrid = flexOrGrid(display);
                for (OofPath e = path; e.inner != null; e = e.inner) {
                    if (e.box.kind == BoxKind.CONTENTS) continue; // 層を作らない（子は親の層の子）
                    int fl = flags(e, parentFlexGrid, latest);
                    // 間の層が動く（スクロールコンテナの子・sticky の箱とその子孫）なら、位置は包含ブロックの子の原点から（BX-313C）
                    moves |= (fl & MOVES) != 0;
                    if (hosts(fl, inScroller)) {
                        host = e.box;
                        hostMoves = moves;
                    }
                    inScroller = (inScroller && (fl & STACKS) == 0) || (fl & SCROLLS) != 0;
                    parentFlexGrid = (fl & FLEX_GRID) != 0;
                }
            } else {
                Through t = through(path, box, display, latest);
                if (t != null) {
                    route = t.route();
                    host = t.host();
                    hostMoves = t.moves();
                }
            }
            if (host == null) continue;
            // 包含ブロックがビューポート（文書の根の箱）の fixed は、ビューポートのスクロールで動く層の中に置いても動かない: 位置の基準から置く（BX-356）
            if (f.box.role == io.github.bulixengine.core.l2_document.box_tree.box_node.BoxRole.DOCUMENT && latest.of(box).style.box.position == Position.FIXED) hostMoves = true;
            float[] r = frame.rect(p.x(), p.y(), p.frag().width, p.frag().height);
            if (out == null) out = new OofRoute[f.oof.length];
            out[i] = new OofRoute(p, route, host, r[0], r[1], hostMoves ? new OofBase(f.box, r[0], r[1]) : null);
        }
        return out;
    }

    private static final int STACKS = 1, SCROLLS = 2, MOVES = 4, LATER = 8, OOF_ABS = 16, OOF_FIXED = 32, CB_ABS = 64, CB_FIXED = 128,
            FLEX_GRID = 256;

    /** 段の箱が主になるか（{@code inScroller}: 外側のスクロールコンテナの中で、その後に重ねの文脈が無い）。 */
    private static boolean hosts(int fl, boolean inScroller) {
        return (fl & STACKS) != 0 || (!inScroller && (fl & SCROLLS) == 0 && (fl & LATER) != 0);
    }

    /** 道の段 {@code e} の箱の性質（{@code parentFlexGrid}: 箱の木の親がフレックス・グリッドの容器）。 */
    private static int flags(OofPath e, boolean parentFlexGrid, LatestBoxes latest) {
        BoxNode lb = latest.of(e.box);
        ComputedStyle st = new ComputedStyle(lb.style);
        Display d = SceneNodes.displayOf(lb);
        Position pos = lb.style.box.position;
        boolean scroller = lb.style.facts.scrollContainer && SceneNodes.nodeOf(e.box) != null;
        int fl = 0;
        if (!e.box.anonymousTableBox() && SceneLayerProps.createsStacking(lb, st, parentFlexGrid)) fl |= STACKS;
        if (scroller) fl |= SCROLLS;
        if (scroller || pos == Position.STICKY) fl |= MOVES;
        // フレックス・グリッドの項目は order の順に描く（文書の順で親に差し込めない）ので、項目の層に置く
        if (parentFlexGrid || laterMayPaint(e, lb, latest)) fl |= LATER;
        if (pos == Position.ABSOLUTE) fl |= OOF_ABS;
        if (pos == Position.FIXED) fl |= OOF_FIXED;
        if (holdsAbsolute(lb)) fl |= CB_ABS;
        if (lb.style.facts.containsFixed) fl |= CB_FIXED;
        if (flexOrGrid(d)) fl |= FLEX_GRID;
        return fl;
    }

    /** 道の途中（先頭の段より内側）に流れの外の箱があるか。 */
    private static boolean nestsOof(OofPath path, LatestBoxes latest) {
        for (OofPath e = path.inner; e != null && e.inner != null; e = e.inner) {
            Position pos = latest.of(e.box).style.box.position;
            if (pos == Position.ABSOLUTE || pos == Position.FIXED) return true;
        }
        return false;
    }

    /** 組み替えた道 {@code route}（層の木の上の段と箱自身）・主・主までの段が動くか。 */
    private record Through(OofPath route, BoxNode host, boolean moves) { }

    /**
     * 途中に流れの外の箱 B がある、箱 {@code box} の道を層の木の上の段（{@code display: contents} を除く）に組み替える（主が無ければ null）: B の層は
     * B の包含ブロックの段から同じ規則で選んだ層の子なので、その間の段は B の層の祖先でない。間の段を除いて B を続け、主はその列で選ぶ。
     * 主より内側は元の段のまま（主に置くときの文書の順の鍵）。
     */
    private static Through through(OofPath path, BoxNode box, Display display, LatestBoxes latest) {
        int n = 0;
        for (OofPath e = path; e.inner != null; e = e.inner) if (e.box.kind != BoxKind.CONTENTS) n++;
        OofPath[] lv = new OofPath[n];
        int[] fl = new int[n], eff = new int[n];
        boolean parentFlexGrid = flexOrGrid(display);
        n = 0;
        for (OofPath e = path; e.inner != null; e = e.inner) {
            if (e.box.kind == BoxKind.CONTENTS) continue;
            lv[n] = e;
            fl[n] = flags(e, parentFlexGrid, latest);
            parentFlexGrid = (fl[n] & FLEX_GRID) != 0;
            n++;
        }
        int m = 0;
        for (int i = 0; i < n; i++) {
            eff[m++] = i;
            if (i == 0 || (fl[i] & (OOF_ABS | OOF_FIXED)) == 0) continue;
            int cb = (fl[i] & OOF_FIXED) != 0 ? CB_FIXED : CB_ABS, k = m - 2;
            while (k >= 0 && (fl[eff[k]] & cb) == 0) k--;
            int h = hostIn(eff, fl, k + 1, m - 2), keep = h >= 0 ? h : k;
            eff[keep + 1] = i;
            m = keep + 2;
        }
        int h = hostIn(eff, fl, 0, m - 1);
        if (h < 0) return null;
        boolean moves = false;
        for (int t = 0; t <= h; t++) moves |= (fl[eff[t]] & MOVES) != 0;
        // 主までは層の木の段、主より内側は箱の木の段（主の子の並びに文書の順で差し込む鍵は、主の箱の木の子）
        OofPath route = OofPath.of(box);
        for (int i = n - 1; i > eff[h]; i--) route = route.lift(lv[i].box);
        for (int t = h; t >= 0; t--) route = route.lift(lv[eff[t]].box);
        return new Through(route, lv[eff[h]].box, moves);
    }

    /** 段の列 {@code eff}（{@code fl} の添字）の {@code from}..{@code to} のうち主になる最も内側の位置（無ければ -1。外側のスクロールの状態は持ち込まない）。 */
    private static int hostIn(int[] eff, int[] fl, int from, int to) {
        int host = -1;
        boolean inScroller = false;
        for (int t = from; t <= to; t++) {
            int f = fl[eff[t]];
            if (hosts(f, inScroller)) host = t;
            inScroller = (inScroller && (f & STACKS) == 0) || (f & SCROLLS) != 0;
        }
        return host;
    }

    /** 箱が絶対配置の子孫の包含ブロックになるか（{@code position} が static でない、{@code transform} など、{@code will-change}）。 */
    private static boolean holdsAbsolute(BoxNode lb) {
        Position pos = lb.style.box.position;
        return (pos != null && pos != Position.STATIC) || lb.style.facts.containsFixed || lb.style.facts.containsAbsolute;
    }

    /** 通した項 {@code originated}（{@link #originate}）のどれかが位置の基準を持つか（包含ブロックの層の印 {@code SceneLayer#FLAG_PLACES_OOF_AWAY}）。 */
    static boolean withBase(OofRoute[] originated) {
        if (originated != null) for (OofRoute r : originated) if (r != null && r.base != null) return true;
        return false;
    }

    /** 子を調べる数の上限（越える子を持つ箱の段は描くかもしれないとみなす。1 段の費用を兄弟の数に比例させず、同じ親の兄弟は同じ答え）。 */
    private static final int LATER_SCAN = 8;

    /**
     * 道の段 {@code e}（箱 {@code lb} は最新の箱）で、道の次の子より後の兄弟（{@code display: contents} の中の兄弟を含む）が位置指定の中身を描くかもしれないか
     * （BX-313C ②）。描かないのは文字と、包含ブロックがこの段より外の流れの外の箱（同じ規則で同じか浅い層に、文書の順で後に置かれる）だけ。
     * 子が {@link #LATER_SCAN} を越える箱は調べずに描くかもしれないとみなす。
     */
    private static boolean laterMayPaint(OofPath e, BoxNode lb, LatestBoxes latest) {
        boolean staticBox = !holdsAbsolute(lb); // 絶対配置の兄弟の包含ブロックがこの段の箱でない
        for (OofPath f = e; f.inner != null; f = f.inner) {
            if (f != e && f.box.kind != BoxKind.CONTENTS) break;
            var kids = f.box.flow;
            if (kids.size() > LATER_SCAN) return true;
            for (int i = kids.size() - 1; i >= 0; i--) {
                BoxNode s = kids.get(i);
                if (s == f.inner.box) break;
                if (s.kind == BoxKind.TEXT) continue;
                Position sp = latest.of(s).style.box.position;
                if (sp == Position.FIXED || (sp == Position.ABSOLUTE && staticBox)) continue;
                return true;
            }
        }
        return false;
    }

    private static boolean flexOrGrid(Display d) {
        Display.Inner in = d != null ? d.inner() : null;
        return in == Display.Inner.FLEX || in == Display.Inner.GRID;
    }
}
