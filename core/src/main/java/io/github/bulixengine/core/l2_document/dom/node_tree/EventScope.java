package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.web.Event;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 1 つの操作の範囲（BX-390・BX-391）: 操作の始まった文書。イベントを 1 つ送るたびに頁のコードが動き、的を外すことも、別の文書（別のビュー）へ移すことも、文書を
 * 終わらせることもできる。操作は始まった文書の中だけで続くので、続きのイベントも既定の動作もここを通して送り、送った後に続けてよいかをここへ聞く。
 *
 * <p>どの文書のものかを決めるのは、操作の入口の 1 度だけ: 公開の API は {@link #of}、ビューの入力は {@link #over}。続きの処理は範囲を引数で受け取り、その時の節から
 * 文書を引き直さない（引き直すと、受け手が移した先の文書で続く）。エンジンの中からは、毎回入口になる公開の {@code focus()}・{@code click()}・{@code dispatchEvent} ほかを
 * 呼ばない。どちらも {@code EventScopeGuardTest} が見張る。</p>
 *
 * <p>文書ごとに 1 つで（{@link HtmlDocument#events}）、イベントごとに作らない。文書の寿命が終わると範囲も終わり、途中の操作は止まる。</p>
 */
public final class EventScope {
    /** イベントの既定の動作。文書と的は渡されたものを使う（{@code event.getTarget()} や節の今の文書から引き直さない）。 */
    @FunctionalInterface
    public interface DefaultAction {
        void run(EventScope scope, HtmlNode target, Event event);
    }

    /** 範囲の文書。どの文書のものでもない木なら、その根（ビューに文書が無いか、文書の寿命が終わっていれば null）。 */
    @Nullable
    private HtmlNode document;

    EventScope(@Nullable HtmlNode document) {
        this.document = document;
    }

    /** 節 {@code node} の公開の API から始める操作の範囲（入口だけが呼ぶ）。 */
    static EventScope of(HtmlNode node) {
        HtmlDocument document = DocumentLink.find(node);
        return document != null ? document.events() : new EventScope(TreeOps.root(node));
    }

    /** 文書の根 {@code root} を持つビューの入力の範囲（文書が無ければ、何も届かない範囲）。 */
    public static EventScope over(@Nullable HtmlNode root) {
        return root instanceof HtmlDocument document ? document.events() : new EventScope(root);
    }

    /** 範囲の文書の根。 */
    @Nullable
    HtmlNode root() { return document; }

    /** 文書の寿命が終わった: 途中の操作は、もう何も送らず、続かない（範囲を持ったままの物が、終わった文書を残すことも無い）。 */
    void end() { document = null; }

    /** まだこの文書のものか（木から外しただけなら、まだこの文書のもの）。 */
    public boolean owns(@Nullable HtmlNode node) {
        return node != null && document != null && DocumentLink.find(node) == (document instanceof HtmlDocument ? document : null);
    }

    /** この文書の木の中にあるか。 */
    public boolean shows(@Nullable HtmlNode node) {
        return node != null && TreeOps.root(node) == document;
    }

    /** 文書の木の中にある {@code target} へ送る。送って、まだ木の中にあるか。 */
    public boolean send(@Nullable HtmlNode target, Event event) {
        return send(target, event, null);
    }

    /** {@link #send(HtmlNode, Event)} の、既定の動作 {@code action} を添える形。 */
    public boolean send(@Nullable HtmlNode target, Event event, @Nullable DefaultAction action) {
        if (!shows(target)) return false;
        deliver(target, event, action);
        return shows(target);
    }

    /** もう起きたこと（{@code input}・{@code change}・{@code blur} ほか）を知らせる。受け手が木から外していても届く。知らせて、まだこの文書のものか。 */
    public boolean tell(@Nullable HtmlNode target, Event event) {
        return tell(target, event, null);
    }

    /** {@link #tell(HtmlNode, Event)} の、既定の動作 {@code action} を添える形。 */
    boolean tell(@Nullable HtmlNode target, Event event, @Nullable DefaultAction action) {
        if (!owns(target)) return false;
        deliver(target, event, action);
        return owns(target);
    }

    /**
     * 伝播 → 止められていなければ {@code on*} 属性の動作（文書の持ち主 {@link DocumentOwner#runInlineAction} へ。伝播が全て終わってからなので、どの受け手も先に
     * 止められる）→ まだ止められておらず、的がこの文書のものなら既定の動作。既定の動作を行う所は、エンジンの中でここだけ。
     */
    private void deliver(HtmlNode target, Event event, @Nullable DefaultAction action) {
        DocumentOwner owner = document instanceof HtmlDocument doc ? doc.owner() : DocumentOwner.NONE;
        InlineActions inline = EventDispatcher.propagate(target, event, owner != DocumentOwner.NONE);
        if (inline != null && !event.isDefaultPrevented()) inline.run(owner, event);
        if (action != null && !event.isDefaultPrevented() && owns(target)) action.run(this, target, event);
    }

    /** 伝播の間に通った {@code on*} 属性の動作。 */
    static final class InlineActions {
        private final List<HtmlNode> nodes = new ArrayList<>(2);
        private final List<String> actions = new ArrayList<>(2);

        /** {@code to}（まだ無ければ、ここで作る）に足す。 */
        static InlineActions add(@Nullable InlineActions to, HtmlNode node, String action) {
            InlineActions all = to != null ? to : new InlineActions();
            all.nodes.add(node);
            all.actions.add(action);
            return all;
        }

        private void run(DocumentOwner owner, Event event) {
            for (int i = 0; i < nodes.size(); i++) owner.runInlineAction(nodes.get(i), event, actions.get(i));
        }
    }
}
