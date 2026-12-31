package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.node_tree.EventDispatcher.EventListenerEntry;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 節がまれにしか使わない欄（BX-136②: 節 1 つの大きさを抑えるため、使うときだけ {@link HtmlNode#rare()} が作る）: イベントリスナー・
 * 木の根の番号の空間・スクロール内容の鍵のキャッシュ・インライン style を解いた組（属性の字句と {@code ==} で比べる。BX-285）。BX-164B で上位の {@code NodeState} の入れ子の型から
 * 出した。
 */
final class NodeRare {

    List<EventListenerEntry> eventListeners;
    /** この節が木の根のときだけ持つ番号の空間（文書は最初の子が付いたとき、断片は鍵を問われたときに作る）。 */
    NodeIds rootIds;
    /** {@code style} 属性を解いた宣言の組（解いた字句を持ち、属性の値と {@code ==} で比べる。BX-285）。 */
    Object inlineStyle;
    /** 拡張の要素の振る舞い（{@link ElementReactions} が最初の接続で作る。BX-363A）。 */
    Object behaviors;
    /** 外の部品がこの要素に結んだ値（{@link HtmlNode#attachment}。3D の窓と板。BX-213）。 */
    Object attachment;
    /** 文字の欄の選択（{@link TextControls#selection}。BX-374）。 */
    TextControlSelection textSelection;
    /** {@code <textarea>} の中に見せている未確定の文字（{@link TextControls#compose}。変換中でなければ null。BX-345 ⑳）。 */
    TextControls.Preedit preedit;
    /** {@code <video>}・{@code <audio>} の今の {@code src} の再生の操作と様子（{@link MediaElementOps#playback}。BX-367B）。 */
    io.github.bulixengine.core.l1_base.media.MediaPlayback media;
    /** その再生が開くのを待っている・知らせ終えた印（BX-397。{@link MediaElementOps#shown}）。 */
    MediaElementOps.Opening opening;
    /** ホストの場面の要素の描き手（文書から借りる。{@link HtmlElement#hostDrawer}。BX-382）。 */
    io.github.bulixengine.core.l1_base.primitives.Lease<io.github.bulixengine.core.l2_document.dom.element_definitions.HostDrawer> drawer;

    /** この節を根とする木は雛形（{@code <template>} の中身とその複製・一覧の行の雛形）で、中の画像を読まない（BX-397）。 */
    boolean template;

    /** {@code n} が雛形の中にあるか。 */
    static boolean inTemplate(HtmlNode n) {
        HtmlNode root = TreeOps.root(n);
        return root.rare != null && root.rare.template;
    }

    /** この節に付いた {@code MutationObserver} の登録（{@link MutationObserverManager}。無ければ null。BX-386）。 */
    List<MutationObserverManager.Registration> mutationObservers;
    /** この節の大きさと見え方の観測（{@link Observations}。無ければ null。BX-386）。 */
    List<Observations.Observation> observations;

    /** 持ち主ごとの状態の値（{@link NodeSlot}。文書から外れたら捨てる。BX-386）。 */
    volatile NodeSlot.Entry slots;
    /** 今の番号の空間とは別の文書で、最後に持っていた番号（{@link NodeNumbering} が書く。BX-386）。 */
    private Reservation reserved;

    /** この節の文書が {@code doc} になった: 付いている観測者を、その文書が知らせる相手に加える。 */
    void entered(HtmlDocument doc) {
        if (mutationObservers != null) doc.mutationObserved = true;
        if (observations != null) for (Observations.Observation o : observations) doc.addLayoutObserver(o.observer);
    }

    /** 文書の番号の空間 {@code ids} で最後に持っていた番号と、その世代。空間は弱く指す（別の文書へ移った節が、前の文書を生かし続けない）。 */
    private record Reservation(WeakReference<NodeIds> ids, int number, int generation, Reservation next) {
        /** まだ取り戻せるか。 */
        boolean holds() {
            NodeIds in = ids.get();
            return in != null && in.reserved(number, generation);
        }

        /** 取り戻せるものだけの並び（{@code drop} の空間のものは除く）。 */
        static Reservation prune(Reservation r, NodeIds drop) {
            if (r == null) return null;
            Reservation rest = prune(r.next, drop);
            if (!r.holds() || r.ids.get() == drop) return rest;
            return rest == r.next ? r : new Reservation(r.ids, r.number, r.generation, rest);
        }
    }

    /** {@code n} が別の空間の番号を持つ前に、今覚えている番号がまだ取り戻せるなら取っておく。 */
    static void reserve(HtmlNode n) {
        if (!n.ids.document || !n.ids.reserved(n.nodeId, n.numberGeneration)) return;
        NodeRare r = n.rare();
        r.reserved = new Reservation(new WeakReference<>(n.ids), n.nodeId, n.numberGeneration, Reservation.prune(r.reserved, n.ids));
    }

    /** 空間 {@code ids} で最後に持っていた番号が取り戻せるなら、{@code n} の欄へ戻す（{@link NodeIds#resume} の前）。 */
    static void restoreReservation(HtmlNode n, NodeIds ids) {
        NodeRare rare = n.rare;
        if (rare == null || rare.reserved == null) return;
        for (Reservation r = rare.reserved; r != null; r = r.next) {
            if (r.ids.get() != ids || !r.holds()) continue;
            n.ids = ids;
            n.nodeId = r.number;
            n.numberGeneration = r.generation;
            break;
        }
        rare.reserved = Reservation.prune(rare.reserved, ids);
    }

    /** {@code n} が根のときの番号の空間（無ければ null）。 */
    static NodeIds rootIds(HtmlNode n) {
        NodeRare r = n.rare;
        return r != null ? r.rootIds : null;
    }

    /** {@code n} が根のときの番号の空間（無ければ作る）。 */
    static NodeIds ensureRootIds(HtmlNode n) {
        NodeRare r = n.rare();
        if (r.rootIds == null) {
            r.rootIds = new NodeIds();
            r.rootIds.document = n instanceof HtmlDocument;
        }
        return r.rootIds;
    }

    /** イベントリスナーの並び（無ければ {@code create} のときだけ作り、それ以外は null）。 */
    static List<EventListenerEntry> eventListeners(HtmlNode n, boolean create) {
        NodeRare r = create ? n.rare() : n.rare;
        if (r == null) return null;
        if (r.eventListeners == null && create) r.eventListeners = new CopyOnWriteArrayList<>();
        return r.eventListeners;
    }
}
