package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.ArrayList;

/**
 * 対話状態のうち、節の鎖で決まる部分（BX-164A で {@link InteractionState} から出した）: ポインタの下・押下中・フォーカス中の節と、
 * それぞれの祖先の鎖（{@code :hover}・{@code :active}・{@code :focus-within}）、Top Layer の積み順（{@code :modal}・
 * {@code :popover-open}）と、そこから決まる不活性（{@code inert} 属性・最前面のモーダルの外側）。
 *
 * <p>ビットの読み書きと無効化は持ち主（{@link InteractionState}）の {@code setHovered} などを通す。鎖の更新は作業用の並びを
 * 使い回し、フレームごとに確保しない。</p>
 */
final class InteractionChains {
    private final InteractionState state;

    /** 現在 {@code :hover} な節（ポインタの下の節とその祖先）。 */
    private ArrayList<HtmlNode> hoveredChain = new ArrayList<>(16);
    /** 現在 {@code :active} な節（押下中の節とその祖先）。 */
    private ArrayList<HtmlNode> activeChain = new ArrayList<>(16);
    /** 現在 {@code :focus-within} な節（フォーカス中の節とその祖先）。 */
    private ArrayList<HtmlNode> focusWithinChain = new ArrayList<>(16);
    /** 鎖更新時の作業用リスト（フレームごとの確保を避ける）。 */
    private ArrayList<HtmlNode> scratchChain = new ArrayList<>(16);
    /**
     * Top Layer の所属と表示順（{@code dialog.showModal()}・{@code showPopover()} の順。BX-313A・決定 DE の唯一の決定元）。不活性・フォーカスは
     * この並びを、描画と当たり判定は各節の番号（{@link StateFlags#topLayerOrder}。箱の {@code BoxExtras#topLayer} へ写す）を読む。
     */
    private final ArrayList<HtmlNode> topLayerOrder = new ArrayList<>(4);
    /**
     * 最後に振った Top Layer の番号。積むたびに 1 つ進め、閉じても減らさない（外した節・閉じて開き直した節の古い番号が、新しく積んだ節の番号と
     * 並ばない。所属が同じで順だけが変わった節も番号が変わり、箱の作り直しとして描画へ届く）。使い切ったら積んだ順に振り直す。
     */
    private int topLayerStamp;

    /** ポインタの下の節（{@link #hoveredChain} の末端）。 */
    HtmlNode hoveredNode;
    /** 押下中の節（{@link #activeChain} の末端）。 */
    HtmlNode activeNode;
    /** フォーカス中の節。 */
    HtmlNode focusedNode;

    InteractionChains(InteractionState state) {
        this.state = state;
    }

    /** ポインタの下の節を更新する。{@code target} とその祖先が {@code :hover}、それ以外は外れる。null で全解除。 */
    boolean setHoveredNode(HtmlNode target) {
        hoveredNode = target;
        return moveChain(hoveredChain, target, true);
    }

    /** 押下中の節を更新する。{@code target} とその祖先が {@code :active}、それ以外は外れる。null で全解除。 */
    boolean setActiveNode(HtmlNode target) {
        activeNode = target;
        return moveChain(activeChain, target, false);
    }

    /**
     * 祖先の列 {@code prev}（{@link #hoveredChain} か {@link #activeChain}）を {@code target} とその祖先の列へ移す。外れた節の状態を外し、
     * 新しい列の節に状態を付け、作業用の列と入れ替える（確保しない）。hover と active が同じ差分の走査を使い、書く状態だけが違う（BX-357 B7）。
     * 列が同じなら何もしない。状態が変わったら true。
     */
    private boolean moveChain(ArrayList<HtmlNode> prev, HtmlNode target, boolean hover) {
        ArrayList<HtmlNode> next = fillAncestorsAndSelf(target, scratchChain);
        if (sameChain(prev, next)) {
            next.clear();
            return false;
        }

        boolean changed = false;
        for (int i = 0, n = prev.size(); i < n; i++) {
            HtmlNode left = prev.get(i);
            if (!containsRef(next, left)) changed |= mark(left, hover, false);
        }
        // 入った節だけでなく列の全ての節に付ける（付いていれば何もしない）。外して入れ直した節（親が移った押下中の節）は、前の列にあっても
        // 状態を失っている（BX-357 B7 で見つけた）
        for (int i = 0, n = next.size(); i < n; i++) changed |= mark(next.get(i), hover, true);
        reuse(prev);
        if (hover) hoveredChain = next;
        else activeChain = next;
        return changed;
    }

    /** 使い終えた列を、節を残さずに作業用の列にする（残すと、外した節を次の更新まで生かす。BX-386）。 */
    private void reuse(ArrayList<HtmlNode> chain) {
        chain.clear();
        scratchChain = chain;
    }

    private boolean mark(HtmlNode node, boolean hover, boolean on) {
        return hover ? state.setHovered(node, on) : state.setActive(node, on);
    }

    /**
     * フォーカス中の節を更新する。{@code target} が {@code :focus}、{@code target} とその祖先が
     * {@code :focus-within}、前にフォーカスされていた節は外れる。null でフォーカスを外す。
     */
    boolean setFocusedNode(HtmlNode target, boolean focusVisible) {
        boolean changed = false;

        if (focusedNode != target) {
            if (focusedNode != null) {
                StateFlags oldFlags = state.getOrCreate(focusedNode);
                if (oldFlags.setBit(ElementState.FOCUS | ElementState.FOCUS_VISIBLE, false)) {
                    state.invalidateState(focusedNode, ElementState.FOCUS | ElementState.FOCUS_VISIBLE);
                    changed = true;
                }
            }
            focusedNode = target;
        }

        if (target != null) {
            changed |= state.setFocused(target, true, focusVisible);
        }

        ArrayList<HtmlNode> nextChain = fillAncestorsAndSelf(target, scratchChain);
        for (int i = 0, n = focusWithinChain.size(); i < n; i++) {
            HtmlNode left = focusWithinChain.get(i);
            if (containsRef(nextChain, left)) continue;
            StateFlags flags = state.getOrCreate(left);
            if (flags.setBit(ElementState.FOCUS_WITHIN, false)) {
                state.invalidateState(left, ElementState.FOCUS_WITHIN);
                changed = true;
            }
        }
        for (int i = 0, n = nextChain.size(); i < n; i++) {
            HtmlNode entered = nextChain.get(i);
            StateFlags flags = state.getOrCreate(entered);
            if (flags.setBit(ElementState.FOCUS_WITHIN, true)) {
                state.invalidateState(entered, ElementState.FOCUS_WITHIN);
                changed = true;
            }
        }
        reuse(focusWithinChain);
        focusWithinChain = nextChain;
        return changed;
    }

    /**
     * 節の {@code :modal}・{@code :popover-open} のビットが変わった後に、Top Layer の所属を合わせる（{@code wasMember} は変わる前に所属して
     * いたか）。入ったら最前面へ積んで新しい番号を振り、出たら並びから外して番号を 0 にする。所属が変わらなければ何もしない（モーダルの
     * {@code dialog} が {@code popover} も持つときに片方だけ閉じても出ない）。
     */
    void topLayerChanged(HtmlNode node, boolean wasMember) {
        StateFlags f = state.getOrCreate(node);
        boolean member = (f.state & TOP_LAYER_BITS) != 0;
        if (member == wasMember) return;
        removeIdentity(topLayerOrder, node);
        if (!member) {
            f.topLayerOrder = 0;
            return;
        }
        topLayerOrder.add(node);
        if (topLayerStamp == Integer.MAX_VALUE) renumberTopLayer();
        else f.topLayerOrder = ++topLayerStamp;
    }

    /** {@link #topLayerChanged} が見る、Top Layer に入れる状態のビット。 */
    static final int TOP_LAYER_BITS = ElementState.MODAL | ElementState.POPOVER_OPEN;

    /** 番号を使い切った: 積んだ順に 1 から振り直し、番号の変わった節の箱を作り直させる（int の数だけ開いた後の 1 回）。 */
    private void renumberTopLayer() {
        topLayerStamp = 0;
        for (int i = 0, n = topLayerOrder.size(); i < n; i++) {
            HtmlNode node = topLayerOrder.get(i);
            state.getOrCreate(node).topLayerOrder = ++topLayerStamp;
            state.invalidateNode(node);
        }
    }

    /** {@code parent} の下から外れた部分木 {@code subtree} の中に端があれば、フォーカスは外し、ホバーと押下の端は {@code parent} にする。 */
    void removed(HtmlNode parent, HtmlNode subtree) {
        if (isDescendantOrSelf(focusedNode, subtree)) setFocusedNode(null, false);
        if (isDescendantOrSelf(hoveredNode, subtree)) setHoveredNode(parent);
        if (isDescendantOrSelf(activeNode, subtree)) setActiveNode(parent);
    }

    /** 文書から外れた部分木 {@code subtree} の中の Top Layer の節（自分を含む。外れる前に積んだ順の写し）。無ければ空。 */
    java.util.List<HtmlNode> topLayerWithin(HtmlNode subtree) {
        java.util.List<HtmlNode> out = java.util.List.of();
        for (int i = 0, n = topLayerOrder.size(); i < n; i++) {
            HtmlNode node = topLayerOrder.get(i);
            if (!isDescendantOrSelf(node, subtree)) continue;
            if (out.isEmpty()) out = new ArrayList<>(2);
            out.add(node);
        }
        return out;
    }

    /** 最前面で開いているモーダル {@code <dialog>}。無ければ null。 */
    HtmlNode activeModalDialog() {
        for (int i = topLayerOrder.size() - 1; i >= 0; i--) {
            HtmlNode n = topLayerOrder.get(i);
            if (state.stateOf(n).modal() && rootOf(n) instanceof HtmlDocument) return n;
        }
        return null;
    }

    /**
     * 節が不活性（{@code inert} 属性の配下、または最前面モーダル {@code <dialog>} の外側）か。
     * モーダルより後に Top Layer へ積まれた popover 配下は不活性にしない。
     */
    boolean isInert(HtmlNode node) {
        if (node == null) return false;
        HtmlNode topModal = activeModalDialog();
        HtmlNode cur = node;
        HtmlNode root = null;
        while (cur != null) {
            if (cur.hasAttribute("inert")) return true;
            if (cur == topModal) return false;
            root = cur;
            cur = cur.parent();
        }
        if (topModal == null) return false;
        if (root != rootOf(topModal)) return false;
        int modalIdx = indexOfIdentity(topLayerOrder, topModal);
        for (int i = modalIdx + 1, n = topLayerOrder.size(); i < n; i++) {
            HtmlNode upper = topLayerOrder.get(i);
            if (state.stateOf(upper).popoverOpen() && isDescendantOrSelf(node, upper)) return false;
        }
        return true;
    }

    /** 不活性になった節からホバー／押下状態を外す（フォーカス解除は焦点イベントを伴うため呼び出し側で行う）。 */
    void clearInertPointerStates() {
        if (hoveredNode != null && isInert(hoveredNode)) setHoveredNode(null);
        if (activeNode != null && isInert(activeNode)) setActiveNode(null);
    }

    void clear() {
        hoveredChain.clear();
        activeChain.clear();
        focusWithinChain.clear();
        hoveredNode = null;
        activeNode = null;
        focusedNode = null;
        topLayerOrder.clear();
        topLayerStamp = 0;
    }

    private static HtmlNode rootOf(HtmlNode n) {
        HtmlNode cur = n;
        while (cur != null && cur.parent() != null) cur = cur.parent();
        return cur;
    }

    private static boolean isDescendantOrSelf(HtmlNode node, HtmlNode ancestor) {
        for (HtmlNode cur = node; cur != null; cur = cur.parent()) {
            if (cur == ancestor) return true;
        }
        return false;
    }

    private static void removeIdentity(ArrayList<HtmlNode> list, HtmlNode target) {
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i) == target) list.remove(i);
        }
    }

    private static int indexOfIdentity(ArrayList<HtmlNode> list, HtmlNode target) {
        for (int i = 0, n = list.size(); i < n; i++) {
            if (list.get(i) == target) return i;
        }
        return -1;
    }

    private static ArrayList<HtmlNode> fillAncestorsAndSelf(HtmlNode node, ArrayList<HtmlNode> out) {
        out.clear();
        for (HtmlNode cur = node; cur != null; cur = cur.parent()) {
            out.add(cur);
        }
        return out;
    }

    private static boolean sameChain(ArrayList<HtmlNode> a, ArrayList<HtmlNode> b) {
        int n = a.size();
        if (n != b.size()) return false;
        for (int i = 0; i < n; i++) {
            if (a.get(i) != b.get(i)) return false;
        }
        return true;
    }

    private static boolean containsRef(ArrayList<HtmlNode> list, HtmlNode target) {
        for (int i = 0, n = list.size(); i < n; i++) {
            if (list.get(i) == target) return true;
        }
        return false;
    }
}
