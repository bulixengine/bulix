package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.Display;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.model.Position;
import com.nishiyu.enderframelib.core.layout.fragment.FlowChunk;
import com.nishiyu.enderframelib.core.layout.fragment.LayoutFragment;
import com.nishiyu.enderframelib.core.layout.fragment.OofPath;
import com.nishiyu.enderframelib.core.layout.fragment.PlacedFragment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 流れの外の層を描く順の親へ通す（M9-2 ①。計画書 §3.5「M9-2 ① の設計」）。{@link SceneEmitter} の 1 回の組み立ての間だけ使う作業領域で、記憶ではない
 * （層が持つ通す列 {@link SceneLayer#routes} が記憶の鍵の一部）。
 *
 * <p>包含ブロック C が流れの外の断片を置くとき、道（{@link OofPath}）の上に C を作らない重ねの文脈（不透明度・{@code clip-path}・マスク・混合・
 * {@code isolation}・z-index のある flex と grid の項目）があれば、最も内側のもの（主）の層の子に置く（{@link #originate}）。項は道に沿って子へ渡り
 * （{@link #receive}）、子を組む間だけ層ごとに積む（{@link #enter}・{@link #exit}）。主はその子の並びの文書の順の位置に置く。道はブロック水準の箱・
 * 行の中のインラインの箱（行を持つ箱の層が通す。{@link #throughInlines}）・原子・sticky の箱を通り（M9-2C。以前はインラインと sticky で止めた）、
 * 間の層がスクロール・sticky で動くなら層は位置の基準（{@link OofBase}）から置く。{@code display: contents} の箱は層を作らないので飛ばす。
 * top layer の箱は包含ブロックに置く。</p>
 *
 * <p>主に届かなかった項（道の層が組まれなかった）は包含ブロックが置き、数を {@link #misses} に数える（テストで 0 に固定する）。</p>
 *
 * <p>計算量（M9-2B）: 子へ渡す項が多い層は、項を次の子の箱で分けた表（{@link OofRouteTable}。その層の子を組む間だけ）を 1 度作って子ごとに引き、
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
    private float[] baseX = new float[8], baseY = new float[8];
    private int depth, misses;
    private long visits, slots;

    /** 直近の組み立てで、主に届かず包含ブロックに置いた項の数。 */
    int misses() { return misses; }

    /** 直近の組み立てで、項を振り分け・層を差し込むために比べた回数（M9-2B）。 */
    long visits() { return visits; }

    /** 直近の組み立てで、項の列と表に確保した要素の枠の数（M9-2B）。 */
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
        if (rs.length > TABLE_OVER) {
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
            baseX = Arrays.copyOf(baseX, n);
            baseY = Arrays.copyOf(baseY, n);
        }
        int here = 0, down = 0;
        if (in != null) for (OofRoute r : in) if (r.host == b) here++;
        if (in != null) down = in.length - here;
        if (originated != null) for (OofRoute r : originated) if (r != null) down++;
        OofRoute[] h = here == 0 ? null : new OofRoute[here], p = down == 0 ? null : new OofRoute[down];
        here = down = 0;
        if (in != null) {
            for (OofRoute r : in) {
                if (r.host == b) h[here++] = r;
                else p[down++] = r;
            }
        }
        if (originated != null) for (OofRoute r : originated) if (r != null) p[down++] = r;
        for (int i = 0; i < down; i++) p[i] = pastContents(p[i]);
        slots += here + down;
        pass[depth] = p;
        own[depth] = originated;
        hosted[depth] = h;
        groups[depth] = null;
        baseX[depth] = baseY[depth] = 0f;
        depth++;
    }

    /** 層を作らない {@code display: contents} の段を飛ばした項（子は親の層の子）。 */
    private static OofRoute pastContents(OofRoute r) {
        while (r.next != null && r.next.box.kind == BoxKind.CONTENTS && r.next.inner != null) r = r.enter(0f, 0f);
        return r;
    }

    /**
     * 行を持つ今の層の子へ渡す項を、行の中のインラインの箱（原子でない。{@code display: contents} を含む）の段の先へ進める（M9-2C）: インラインの
     * 箱は座標の原点でないので位置はそのまま。インラインの箱が主の項は子へ渡さず返す（行を組んだ後に、その箱の下書きの子に置く。
     * {@link OofHosting#intoInlines}）。無ければ null。
     */
    List<OofRoute> throughInlines() {
        int d = depth - 1;
        OofRoute[] rs = d >= 0 ? pass[d] : null;
        if (rs == null) return null;
        List<OofRoute> hosted = null;
        int keep = 0;
        for (OofRoute r : rs) {
            visits++;
            while (r.next != null && r.next.inner != null && r.host != r.next.box
                    && (r.next.box.kind == BoxKind.INLINE || r.next.box.kind == BoxKind.CONTENTS)) r = r.enter(0f, 0f);
            if (r.next != null && r.host == r.next.box && r.next.box.kind == BoxKind.INLINE) {
                if (hosted == null) hosted = new ArrayList<>(2);
                hosted.add(r.enter(0f, 0f)); // 次の段は主の子（並びの文書の順に使う）
                continue;
            }
            rs[keep++] = r;
        }
        if (keep != rs.length) pass[d] = keep == 0 ? null : Arrays.copyOf(rs, keep);
        groups[d] = null;
        return hosted;
    }

    void exit() {
        depth--;
        pass[depth] = own[depth] = hosted[depth] = null;
        groups[depth] = null;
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

    /** 今の層が子へ渡す項のうち、流れのチャンク {@code fc} の子が受けるものがあるか（あればチャンクを使い回さず、窓の外でも組む）。 */
    boolean wants(FlowChunk fc) {
        int d = depth - 1;
        OofRoute[] rs = d >= 0 ? pass[d] : null;
        if (rs == null) return false;
        if (rs.length > TABLE_OVER) {
            OofRouteTable g = groups(d);
            boolean hit = false;
            for (LayoutFragment c : fc.frags) {
                hit = g.find(c.box) >= 0;
                visits += g.takeProbes();
                if (hit) break;
            }
            return hit;
        }
        for (OofRoute r : rs) {
            if (r.next == null) continue;
            for (LayoutFragment c : fc.frags) {
                visits++;
                if (c.box == r.next.box) return true;
            }
        }
        return false;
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
     * 包含ブロック {@code f}（最新の箱の表 {@code latest}・{@code display}・物理の枠 {@code frame}）が置いた流れの外の断片のうち、道の上に重ねの文脈が
     * あるものの項（{@code f.oof} と同じ添字。通さない断片は null。どれも通さなければ null）。部分木の最新の箱はたどってあること。
     */
    static OofRoute[] originate(LayoutFragment f, Display display, SceneInlineBuilder.Frame frame, LatestBoxes latest) {
        OofRoute[] out = null;
        for (int i = 0; i < f.oof.length; i++) {
            PlacedFragment p = f.oof[i];
            OofPath path = p.path();
            BoxNode box = p.frag().box;
            // 直下の子・Top Layer の箱は包含ブロックに置く（Top Layer の所属は最新の箱が写した対話状態。M9-2A）
            if (path == null || path.inner == null || box == null || latest.of(box).topLayer() != 0) continue;
            BoxNode host = null;
            boolean moves = false, hostMoves = false;
            boolean parentFlexGrid = flexOrGrid(display);
            for (OofPath e = path; e.inner != null; e = e.inner) {
                if (e.box.kind == BoxKind.CONTENTS) continue; // 層を作らない（子は親の層の子）
                BoxNode lb = latest.of(e.box);
                ComputedStyle st = new ComputedStyle(lb.style);
                Display d = SceneNodes.displayOf(e.box, SceneNodes.nodeOf(e.box), st);
                d = d != null ? d.blockified(st) : null;
                if (d == null) break;
                // 間の層が動く（スクロールコンテナの子・sticky の箱とその子孫）なら、位置は包含ブロックの子の原点から（M9-2C）
                moves |= (lb.style.facts.scrollContainer && SceneNodes.nodeOf(e.box) != null) || lb.style.box.position == Position.STICKY;
                if (!e.box.anonymousTableBox() && SceneLayerProps.createsStacking(lb, st, parentFlexGrid)) {
                    host = e.box;
                    hostMoves = moves;
                }
                parentFlexGrid = flexOrGrid(d);
            }
            if (host == null) continue;
            float[] r = frame.rect(p.x(), p.y(), p.frag().width, p.frag().height);
            if (out == null) out = new OofRoute[f.oof.length];
            out[i] = new OofRoute(p, path, host, r[0], r[1], hostMoves ? new OofBase(f.box, r[0], r[1]) : null);
        }
        return out;
    }

    /** 箱 {@code b} の層が子へ渡す項（受けた {@code in} と通す {@code originated}）のどれかが、行の中のインラインの箱の段へ進むか。 */
    static boolean throughInline(OofRoute[] in, OofRoute[] originated, BoxNode b) {
        if (in != null) for (OofRoute r : in) if (r.host != b && nextInline(r)) return true;
        if (originated != null) for (OofRoute r : originated) if (r != null && nextInline(r)) return true;
        return false;
    }

    private static boolean nextInline(OofRoute r) {
        r = pastContents(r);
        return r.next != null && r.next.box.kind == BoxKind.INLINE;
    }

    /** 通した項 {@code originated}（{@link #originate}）のどれかが位置の基準を持つか（包含ブロックの層の印 {@link SceneLayer#FLAG_PLACES_OOF_AWAY}）。 */
    static boolean withBase(OofRoute[] originated) {
        if (originated != null) for (OofRoute r : originated) if (r != null && r.base != null) return true;
        return false;
    }

    private static boolean flexOrGrid(Display d) {
        Display.Inner in = d != null ? d.inner() : null;
        return in == Display.Inner.FLEX || in == Display.Inner.GRID;
    }
}
