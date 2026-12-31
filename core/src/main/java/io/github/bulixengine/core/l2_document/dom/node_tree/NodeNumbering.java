package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * 節の番号（{@link NodeIds}）の振り方。{@link HtmlNode} から分けた（BX-198）。
 *
 * <p>番号の空間は木の根が 1 つ持つ（文書は最初の子が付いたとき、切り離された木は番号を問われたときに作る）。
 * 子の並びに加わった部分木には番号を振り、外れた部分木の番号は手放す。番号を持つのは子の並びに載った節だけで、描画が作る仮想の節は持たない。</p>
 *
 * <p>文書から外れた節は、最後の番号と世代を自分の欄に覚えておき（{@link HtmlNode#nodeId}・{@link HtmlNode#numberGeneration}）、同じ文書へ戻れば、
 * 番号がまだほかの節へ渡っていない限り取り戻す（{@link NodeIds#resume}。BX-386）。戻るまでの間に別の空間の番号を持った節は、文書の番号を
 * {@link NodeRare.Reservation} に覚えておく。</p>
 */
final class NodeNumbering {
    private NodeNumbering() {}

    /** {@code n} が {@code ids} 上の自分の番号を持っているか。 */
    static boolean numberedIn(HtmlNode n, NodeIds ids) {
        return ids != null && n.ids == ids && n.nodeId >= 0 && ids.owner(n.nodeId) == n;
    }

    /**
     * {@code child} の部分木が {@code parent} の子の並びに加わった。木に番号の空間があれば番号を振る。{@code child} が前にこの文書で持っていた番号を
     * 取り戻したか（前に組んだ箱がまだあり得る）。
     */
    static boolean attached(HtmlNode parent, HtmlNode child) {
        NodeIds ids = treeIds(parent, false);
        if (ids == null) return false;
        // 文書の根は最初の子が付いたときに番号の空間を持つ。親にも番号が要る
        if (!numberedIn(parent, ids)) take(parent, ids);
        return assign(child, ids);
    }

    /** {@code child} の部分木が子の並びから外れた。同じ木の中の移動でなければ番号を手放す。 */
    static void detached(HtmlNode child) {
        if (!child.movingInTree) release(child);
    }

    private static void release(HtmlNode n) {
        if (numberedIn(n, n.ids)) free(n);
        for (HtmlNode c : n.children) release(c);
    }

    /** 番号を手放す。文書の番号は、戻ったときに取り戻せるよう番号と空間を覚えておく。切り離された木の空間は、木ごと手放す。 */
    private static void free(HtmlNode n) {
        n.ids.free(n.nodeId);
        n.derivedKey = null;
        if (!n.ids.document) forgetNumber(n);
    }

    private static void forgetNumber(HtmlNode n) {
        n.nodeId = -1;
        n.ids = null;
    }

    /** {@code n} の木（根まで辿った先）の番号の空間。文書の根は常に作る。断片の根は {@code create} のときだけ作り、木ごと番号を振る。 */
    static NodeIds treeIds(HtmlNode n, boolean create) {
        HtmlNode top = n.treeTop();
        if (NodeRare.rootIds(top) == null && (create || top instanceof HtmlDocument)) {
            NodeIds ids = NodeRare.ensureRootIds(top);
            if (!(top instanceof HtmlDocument)) numberTree(top, ids);
        }
        return NodeRare.rootIds(top);
    }

    /** 木全体を行きがけ順に番号付けする（既存の番号は捨てて振り直す）。 */
    private static void numberTree(HtmlNode top, NodeIds ids) {
        ids.reset();
        assign(top, ids);
        ids.sealStatic();
    }

    /** 部分木に {@code ids} の番号を振る。{@code n} が前の番号を取り戻したか。 */
    private static boolean assign(HtmlNode n, NodeIds ids) {
        boolean resumed = !numberedIn(n, ids) && take(n, ids);
        for (HtmlNode c : n.children) assign(c, ids);
        return resumed;
    }

    /** {@code ids} の番号を持たない {@code n} に番号を振る: 前にこの空間で持っていた番号が空けてあればそれ、無ければ新しい番号。取り戻したか。 */
    private static boolean take(HtmlNode n, NodeIds ids) {
        if (n.ids != ids) {
            if (numberedIn(n, n.ids)) free(n);
            if (n.ids != null) NodeRare.reserve(n);
            NodeRare.restoreReservation(n, ids);
        }
        n.derivedKey = null;
        if (n.ids == ids && ids.resume(n.nodeId, n.numberGeneration, n)) return true;
        number(n, ids, ids.allocate(n));
        return false;
    }

    private static void number(HtmlNode n, NodeIds ids, int id) {
        n.nodeId = id;
        n.ids = ids;
        n.numberGeneration = ids.generation(id);
    }

    /** 番号。無ければ（切り離された木でも）ここで木ごと番号を振る。 */
    static int idOf(HtmlNode n) {
        if (numberedIn(n, n.ids)) return n.nodeId;
        NodeIds tree = treeIds(n, true);
        if (!numberedIn(n, tree)) take(n, tree);
        return n.nodeId;
    }

    /** 明示した {@code id} があればそれ、無ければ番号から導く {@code ~番号}（テキストは {@code ~t番号}）。 */
    static String key(HtmlNode n) {
        String id = n.attrs.get("id");
        if (id != null && !id.isEmpty()) return id;
        int number = idOf(n);
        String k = n.derivedKey;
        if (k == null) {
            n.derivedKey = k = (n.nodeType == NodeType.TEXT ? HtmlNode.DERIVED_TEXT_KEY_PREFIX : "" + HtmlNode.DERIVED_KEY_PREFIX) + number;
        }
        return k;
    }

    /** {@code ~番号} の鍵が指す節を {@code scope} の木の番号の空間から引く。鍵が派生鍵の形でなければ null。 */
    static HtmlNode resolveDerivedKey(HtmlNode scope, String key) {
        if (key.length() < 2 || key.length() > 12 || key.charAt(0) != HtmlNode.DERIVED_KEY_PREFIX) return null;
        long value = 0;
        for (int i = key.charAt(1) == 't' ? 2 : 1; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c < '0' || c > '9') return null;
            value = value * 10 + (c - '0');
        }
        if (value > Integer.MAX_VALUE) return null;
        NodeIds ids = NodeRare.rootIds(scope.treeTop());
        return ids != null && ids.owner((int) value) instanceof HtmlNode found ? found : null;
    }

    /** 文書のパースが終わった。番号を行きがけ順に振り直し、静的領域として閉じる（サーバーとクライアントで鍵が揃う）。 */
    static void seal(HtmlNode any) {
        HtmlNode top = any.treeTop();
        numberTree(top, NodeRare.ensureRootIds(top));
    }

    /**
     * ネットワーク越しに受け取った番号で、木の番号を振り直す（サーバーの鍵とクライアントの鍵を揃える）。
     * {@code idOf} が負を返す節には、空いている番号を新しく振る。
     */
    static void restore(HtmlNode any, ToIntFunction<HtmlNode> idOf, int staticCount) {
        HtmlNode top = any.treeTop();
        NodeIds ids = NodeRare.ensureRootIds(top);
        ids.reset();
        List<HtmlNode> unnumbered = new ArrayList<>();
        restoreWalk(top, ids, idOf, unnumbered);
        ids.finishRestore(staticCount);
        for (HtmlNode n : unnumbered) number(n, ids, ids.allocate(n));
    }

    private static void restoreWalk(HtmlNode n, NodeIds ids, ToIntFunction<HtmlNode> idOf, List<HtmlNode> unnumbered) {
        int want = idOf.applyAsInt(n);
        n.derivedKey = null;
        if (want >= 0 && (want >= ids.highWater() || ids.owner(want) == null)) {
            ids.restore(want, n);
            number(n, ids, want);
        } else {
            forgetNumber(n);
            unnumbered.add(n);
        }
        for (HtmlNode c : n.children) restoreWalk(c, ids, idOf, unnumbered);
    }
}
