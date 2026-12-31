package io.github.bulixengine.core.l4_paint.scene_building;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * レイアウトの入力の箱から最新の箱への対応（BX-278）。{@link SceneEmitter} の 1 回の構築の間だけ使う作業領域で、記憶ではない。
 *
 * <p>描画だけが変わったフレームでは、レイアウトは前回の断片を返す（断片の箱はレイアウトの入力の箱）が、層は最新の箱の値を読む。2 つの木は同じ形
 * （{@link BoxNode#flow}）なので、分岐した所から並べてたどれば対応が分かる。前は構築の初めに分岐した所を全てたどっていたので、文書全体の継承する
 * 色が変わると、窓の外の組まない行まで文書の大きさに比例してたどっていた（決定 Y に反する）。今は分岐した子のチャンクの組を待たせ、組む所でだけ
 * たどる:</p>
 * <ul>
 *   <li>流れのチャンクは組むときに子の 1 段だけたどる（{@link #expand}）。窓の外の組まないチャンクは、組の最新の側のチャンクから子の最新の箱を
 *       読み、たどらない（{@link #itemOf}）。</li>
 *   <li>流れでない層（行・flex・grid・表）の子の断片と、流れの外に置いた断片は、部分木のどこの箱でも指し得る（インラインの中の
 *       {@code inline-block}・インラインの中のブロック・包含ブロックへ上げた位置指定の子孫）ので、その層の部分木の待っている組を全てたどる
 *       （{@link #expandSubtree}。前と同じ量）。</li>
 * </ul>
 * <p>分岐していない箱（2 つの木で同じ参照）は対応に入れない（{@link #of} はその箱自身を返す）。</p>
 */
final class LatestBoxes {
    private final Map<BoxNode, BoxNode> latest = new IdentityHashMap<>();
    /** 分岐したチャンク（レイアウトの側。最新の側と違う参照）。子の並びの数が変わった親では全てのチャンク。 */
    private final Set<BoxChunk> diverged = Collections.newSetFromMap(new IdentityHashMap<>());
    /** 子をまだたどっていない分岐したチャンク → 最新の側の同じ位置のチャンク。 */
    private final Map<BoxChunk, BoxChunk> pending = new IdentityHashMap<>();
    /** 部分木をたどり切ったチャンク（{@link #expandSubtree} が同じ部分木を 2 度たどらない）。 */
    private final Set<BoxChunk> walked = Collections.newSetFromMap(new IdentityHashMap<>());

    /** レイアウトの側の {@code l} と最新の側の {@code p} を対応させる（子のチャンクの組は待たせる）。 */
    void pair(BoxNode l, BoxNode p) {
        if (l == p) return;
        latest.put(l, p);
        BoxChildren lf = l.flow, pf = p.flow;
        int lc = lf.chunkCount(), pc = pf.chunkCount();
        if (lc == pc) {
            for (int c = 0; c < lc; c++) {
                BoxChunk lch = lf.chunk(c), pch = pf.chunk(c);
                if (lch == pch) continue;
                diverged.add(lch);
                pending.put(lch, pch);
            }
        } else { // 子の並びのチャンクの数が変わった: 全てのチャンクが分岐し、子は通しの位置で対応させる（1 段だけ）
            for (int c = 0; c < lc; c++) diverged.add(lf.chunk(c));
            for (int i = 0, n = Math.min(lf.size(), pf.size()); i < n; i++) pair(lf.get(i), pf.get(i));
        }
        if (l.marker() != null && p.marker() != null) pair(l.marker(), p.marker());
    }

    /** {@code l}（レイアウトの側）の最新の箱。分岐していなければ {@code l}。親のチャンクをたどってあること。 */
    BoxNode of(BoxNode l) {
        BoxNode p = latest.get(l);
        return p != null ? p : l;
    }

    /** 断片の塊 {@code fc} の子が来た箱の塊（flex・grid の区画は行が塊をまたぐ）のどれかが最新の木で分岐しているか（子のどれかの最新の箱が違う）。 */
    boolean diverged(FlowChunk fc) {
        for (int i = 0, n = fc.outerCount(); i < n; i++) expand(fc.outer(i)); // display: contents の箱を開かないと、中の塊の分岐が分からない（BX-369）
        for (int i = 0, n = fc.sourceCount(); i < n; i++) if (diverged.contains(fc.source(i))) return true;
        return false;
    }

    /** 箱 {@code owner} の断片の塊 {@code fc} の子をたどる: 普段は 1 段、{@code display: contents} の子の子を持つなら部分木。 */
    void expand(BoxNode owner, FlowChunk fc) {
        if (fc.hasContents()) expandSubtree(owner);
        else for (int i = 0, n = fc.sourceCount(); i < n; i++) expand(fc.source(i));
    }

    /** チャンク {@code lch} の子を 1 段たどる（待っていなければ何もしない）。 */
    private void expand(BoxChunk lch) {
        BoxChunk pch = pending.remove(lch);
        if (pch == null) return;
        for (int i = 0, n = Math.min(lch.size(), pch.size()); i < n; i++) pair(lch.get(i), pch.get(i));
    }

    /**
     * チャンク {@code lch} の子 {@code l} の最新の箱を、チャンクの子をたどらずに読む（窓の外の組まないチャンク）。{@code hint} は探し始める位置。
     * 子がチャンクに無ければ（{@code display: contents} の子の子）チャンクの子の部分木をたどってから引く。
     */
    BoxNode itemOf(BoxChunk lch, BoxNode l, int hint) {
        BoxChunk pch = lch != null ? pending.get(lch) : null;
        if (pch == null) return of(l);
        int n = lch.size();
        for (int k = 0; k < n; k++) {
            int i = (hint + k) % n;
            if (lch.get(i) == l) return i < pch.size() ? pch.get(i) : l;
        }
        expandDeep(lch);
        return of(l);
    }

    /** チャンク {@code lch} の子と、その部分木の待っている組を全てたどる。 */
    private void expandDeep(BoxChunk lch) {
        expand(lch);
        for (int i = 0, n = lch.size(); i < n; i++) expandSubtree(lch.get(i));
    }

    /** 箱 {@code l}（対応させた箱か分岐していない箱）の部分木の、待っている組を全てたどる。 */
    void expandSubtree(BoxNode l) {
        if (pending.isEmpty() || !latest.containsKey(l)) return;
        BoxChildren f = l.flow;
        for (int c = 0, n = f.chunkCount(); c < n; c++) {
            BoxChunk ch = f.chunk(c);
            if (!diverged.contains(ch) || !walked.add(ch)) continue;
            expand(ch);
            for (int i = 0, m = ch.size(); i < m; i++) expandSubtree(ch.get(i));
        }
        if (l.marker() != null) expandSubtree(l.marker());
    }

    void clear() {
        latest.clear();
        diverged.clear();
        pending.clear();
        walked.clear();
    }
}
