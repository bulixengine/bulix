package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.Display;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.model.Position;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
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
 * （{@link #receive}）、子を組む間だけ層ごとに積む（{@link #enter}・{@link #exit}）。主はその子の並びの文書の順の位置に置く。道はブロック水準の箱
 * だけを通る（行の中のインラインの箱と sticky の箱で止める。そこより内側の重ねの文脈は主にしない: 残す穴）。top layer の箱は包含ブロックに置く。</p>
 *
 * <p>主に届かなかった項（道の層が組まれなかった）は包含ブロックが置き、数を {@link #misses} に数える（テストで 0 に固定する）。</p>
 */
final class OofRouter {
    /** 層ごとの、子へ渡す項・包含ブロックとして通した項・自分が置く項と、子の位置に足す基準。 */
    private OofRoute[][] pass = new OofRoute[8][], own = new OofRoute[8][], hosted = new OofRoute[8][];
    private float[] baseX = new float[8], baseY = new float[8];
    private int depth, misses;

    /** 直近の組み立てで、主に届かず包含ブロックに置いた項の数。 */
    int misses() { return misses; }

    /** 組み立ての初め。 */
    void begin() {
        reset();
        misses = 0;
    }

    /** 組み立ての終わり（例外で抜けたときも積んだ層を捨てる）。 */
    void reset() {
        for (int i = 0; i < depth; i++) pass[i] = own[i] = hosted[i] = null;
        depth = 0;
    }

    /**
     * 箱 {@code b} の層（親の子の位置 {@code (x, y)}。親が {@link #base} を決めたならそれを足した所が親の border-box からの位置）が受ける項
     * （無ければ null）。
     */
    OofRoute[] receive(BoxNode b, float x, float y) {
        OofRoute[] rs = depth > 0 ? pass[depth - 1] : null;
        if (rs == null) return null;
        float bx = baseX[depth - 1], by = baseY[depth - 1];
        List<OofRoute> out = null;
        for (OofRoute r : rs) {
            if (r.next == null || r.next.box != b) continue;
            if (out == null) out = new ArrayList<>(rs.length);
            out.add(r.enter(x + bx, y + by));
        }
        return out == null ? null : out.toArray(OofRoute.NONE);
    }

    /** 箱 {@code b} の層の子を組み始める: 受けた項 {@code in} のうち {@code b} が主のものは置く項、ほかと {@code originated} は子へ渡す項。 */
    void enter(OofRoute[] in, OofRoute[] originated, BoxNode b) {
        if (depth == pass.length) {
            int n = depth * 2;
            pass = Arrays.copyOf(pass, n);
            own = Arrays.copyOf(own, n);
            hosted = Arrays.copyOf(hosted, n);
            baseX = Arrays.copyOf(baseX, n);
            baseY = Arrays.copyOf(baseY, n);
        }
        List<OofRoute> down = null, here = null;
        if (in != null) {
            for (OofRoute r : in) {
                if (r.host == b) {
                    if (here == null) here = new ArrayList<>(in.length);
                    here.add(r);
                } else {
                    if (down == null) down = new ArrayList<>(in.length);
                    down.add(r);
                }
            }
        }
        if (originated != null) {
            if (down == null) down = new ArrayList<>(originated.length);
            down.addAll(Arrays.asList(originated));
        }
        pass[depth] = down == null ? null : down.toArray(OofRoute.NONE);
        own[depth] = originated;
        hosted[depth] = here == null ? null : here.toArray(OofRoute.NONE);
        baseX[depth] = baseY[depth] = 0f;
        depth++;
    }

    void exit() {
        depth--;
        pass[depth] = own[depth] = hosted[depth] = null;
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

    /** 今の層（包含ブロック）が置いた断片 {@code p} を主に置いたか（置いたなら包含ブロックは置かない。置けなかった項は数える）。 */
    boolean routedAway(PlacedFragment p) {
        OofRoute[] rs = depth > 0 ? own[depth - 1] : null;
        if (rs == null) return false;
        for (OofRoute r : rs) {
            if (r.placed != p) continue;
            if (r.isPlaced()) return true;
            misses++;
            return false;
        }
        return false;
    }

    /** 今の層が子へ渡す項のうち、流れのチャンク {@code fc} の子が受けるものがあるか（あればチャンクを使い回さず、窓の外でも組む）。 */
    boolean wants(FlowChunk fc) {
        OofRoute[] rs = depth > 0 ? pass[depth - 1] : null;
        if (rs == null) return false;
        for (OofRoute r : rs) {
            if (r.next == null) continue;
            for (LayoutFragment c : fc.frags) if (c.box == r.next.box) return true;
        }
        return false;
    }

    /**
     * 包含ブロック {@code f}（最新の箱の表 {@code latest}・{@code display}・物理の枠 {@code frame}）が置いた流れの外の断片のうち、道の上に重ねの文脈が
     * あるものの項（無ければ null）。部分木の最新の箱はたどってあること。
     */
    static OofRoute[] originate(LayoutFragment f, Display display, SceneInlineBuilder.Frame frame, LatestBoxes latest) {
        List<OofRoute> out = null;
        for (PlacedFragment p : f.oof) {
            OofPath path = p.path();
            BoxNode box = p.frag().box;
            // 直下の子・Top Layer の箱は包含ブロックに置く（Top Layer の所属は最新の箱が写した対話状態。M9-2A）
            if (path == null || path.inner == null || box == null || latest.of(box).topLayer() != 0) continue;
            BoxNode host = null;
            List<HtmlNode> scrollers = null;
            int undo = 0;
            boolean parentFlexGrid = flexOrGrid(display);
            for (OofPath e = path; e.inner != null; e = e.inner) {
                if (e.box.kind == BoxKind.CONTENTS) continue; // 層を作らない（子は親の層の子）
                BoxNode lb = latest.of(e.box);
                ComputedStyle st = new ComputedStyle(lb.style);
                Display d = SceneNodes.displayOf(e.box, SceneNodes.nodeOf(e.box), st);
                d = d != null ? d.blockified(st) : null;
                if (d == null || (d.isInlineLevel() && !parentFlexGrid) || lb.style.box.position == Position.STICKY) break;
                HtmlNode node = SceneNodes.nodeOf(e.box);
                if (lb.style.facts.scrollContainer && node != null) {
                    if (scrollers == null) scrollers = new ArrayList<>(2);
                    scrollers.add(node);
                }
                if (!e.box.anonymousTableBox() && SceneLayerProps.createsStacking(lb, st, parentFlexGrid)) {
                    host = e.box;
                    undo = scrollers == null ? 0 : scrollers.size();
                }
                parentFlexGrid = flexOrGrid(d);
            }
            if (host == null) continue;
            float[] r = frame.rect(p.x(), p.y(), p.frag().width, p.frag().height);
            HtmlNode[] u = undo == 0 ? null : scrollers.subList(0, undo).toArray(new HtmlNode[0]);
            if (out == null) out = new ArrayList<>(f.oof.length);
            out.add(new OofRoute(p, path, host, r[0], r[1], u));
        }
        return out == null ? null : out.toArray(OofRoute.NONE);
    }

    private static boolean flexOrGrid(Display d) {
        Display.Inner in = d != null ? d.inner() : null;
        return in == Display.Inner.FLEX || in == Display.Inner.GRID;
    }
}
