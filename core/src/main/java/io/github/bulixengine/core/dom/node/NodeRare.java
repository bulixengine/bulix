package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.core.dom.node.EventDispatcher.EventListenerEntry;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 節がまれにしか使わない欄（A16②: 節 1 つの大きさを抑えるため、使うときだけ {@link HtmlNode#rare()} が作る）: イベントリスナー・
 * 木の根の番号の空間・スクロール内容の鍵のキャッシュ・インライン style を解いた組（属性の字句と {@code ==} で比べる。M3f-2）。M5-3b で上位の {@code NodeState} の入れ子の型から
 * 出した。
 */
final class NodeRare {

    List<EventListenerEntry> eventListeners;
    /** この節が木の根のときだけ持つ番号の空間（文書は最初の子が付いたとき、断片は鍵を問われたときに作る）。 */
    NodeIds rootIds;
    /** {@code style} 属性を解いた宣言の組（解いた字句を持ち、属性の値と {@code ==} で比べる。M3f-2）。 */
    Object inlineStyle;
    /** 拡張の要素の振る舞い（{@link ElementReactions} が最初の接続で作る。M6f-5A）。 */
    Object behaviors;
    /** 外の部品がこの要素に結んだ値（{@link HtmlNode#attachment}。3D の窓と板。P6）。 */
    Object attachment;
    /** 文字の欄の選択（{@link TextControls#selection}。M6f-10）。 */
    TextControlSelection textSelection;
    /** {@code <video>}・{@code <audio>} の今の {@code src} の再生の操作と様子（{@link MediaElementOps#playback}。M6f-7H-2）。 */
    io.github.bulixengine.core.media.MediaPlayback media;
    /** ホストの場面の要素の描き手（文書から借りる。{@link HtmlElement#hostDrawer}。M6a-10）。 */
    io.github.bulixengine.core.kernel.Lease<io.github.bulixengine.core.dom.element.HostDrawer> drawer;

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
