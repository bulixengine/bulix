package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.event_dispatch.EventDispatcher;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.TargetListeners;
import java.util.Map;
import io.github.bulixengine.api.event.Event;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 1 つの操作の範囲（BX-390・BX-391）: 操作の始まった文書。イベントを 1 つ送るたびに頁のコードが動き、的を外すことも、別の文書（別のビュー）へ移すことも、文書を
 * 終わらせることもできる。操作は始まった文書の中だけで続くので、続きのイベントも既定の動作もここを通して送り、送った後に続けてよいかをここへ聞く。
 *
 * <p>どの文書のものかを決めるのは、操作の入口の 1 度だけ: 公開の API は {@link #of}、ビューの入力は {@link #over}。続きの処理は範囲を引数で受け取り、その時の節から
 * 文書を引き直さない（引き直すと、受け手が移した先の文書で続く）。エンジンの中からは、毎回入口になる公開の {@code focus()}・{@code click()}・{@code dispatchEvent} ほかを
 * 呼ばない。どちらも {@code EventScopeGuardTest} が見張る。</p>
 *
 * <p>文書ごとに 1 つで（{@link NodeDocument#events}）、イベントごとに作らない。文書の寿命が終わると範囲も終わり、途中の操作は止まる。</p>
 */
public final class EventScope {
    /** イベントの既定の動作。文書と的は渡されたものを使う（{@code event.getTarget()} や節の今の文書から引き直さない）。 */
    @FunctionalInterface
    public interface DefaultAction {
        void run(EventScope scope, HtmlNode target, Event event);
    }

    /** {@code on*} 属性の動作を動かす所（文書の持ち主）。 */
    public interface InlineRunner {
        /** {@code node} の {@code on*} 属性に書いた {@code action} を動かす。 */
        default void runInlineAction(HtmlNode node, Event event, String action) { }
    }

    /** 範囲の文書。どの文書のものでもない木なら、その根（ビューに文書が無いか、文書の寿命が終わっていれば null）。 */
    @Nullable
    private HtmlNode document;

    public EventScope(@Nullable HtmlNode document) {
        this.document = document;
    }

    /** 節 {@code node} の公開の API から始める操作の範囲（入口だけが呼ぶ）。 */
    public static EventScope of(HtmlNode node) {
        NodeDocument document = DocumentLink.find(node);
        return document != null ? document.events() : new EventScope(TreeOps.root(node));
    }

    /** 文書の根 {@code root} を持つビューの入力の範囲（文書が無ければ、何も届かない範囲）。 */
    public static EventScope over(@Nullable HtmlNode root) {
        return root instanceof NodeDocument document ? document.events() : new EventScope(root);
    }

    /** 範囲の文書の根。 */
    @Nullable
    public HtmlNode root() { return document; }

    /** 文書の寿命が終わった: 途中の操作は、もう何も送らず、続かない（範囲を持ったままの物が、終わった文書を残すことも無い）。 */
    public void end() { document = null; }

    /** まだこの文書のものか（木から外しただけなら、まだこの文書のもの）。 */
    public boolean owns(@Nullable HtmlNode node) {
        return node != null && document != null && DocumentLink.find(node) == (document instanceof NodeDocument ? document : null);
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
    public boolean tell(@Nullable HtmlNode target, Event event, @Nullable DefaultAction action) {
        if (!owns(target)) return false;
        deliver(target, event, action);
        return owns(target);
    }

    /**
     * 伝播 → 止められていなければ {@code on*} 属性の動作（{@link InlineRunner} へ。伝播が全て終わってからなので、どの受け手も先に
     * 止められる）→ まだ止められておらず、的がこの文書のものなら既定の動作。既定の動作を行う所は、エンジンの中でここだけ。
     */
    private void deliver(HtmlNode target, Event event, @Nullable DefaultAction action) {
        InlineRunner runner = document instanceof NodeDocument doc ? doc.inlineRunner() : null;
        List<EventDispatcher.InlineAction> inline = EventDispatcher.propagate(target, event, runner != null, DocumentLink.find(target));
        if (!event.isDefaultPrevented()) for (EventDispatcher.InlineAction a : inline) runner.runInlineAction((HtmlNode) a.target(), event, a.action());
        if (action != null && !event.isDefaultPrevented() && owns(target)) action.run(this, target, event);
    }

    /**
     * 自分か祖先か {@code Window} が種類 {@code type} の受け手を持つか（リスナーか、空でない {@code on*} 属性。既定動作の無い事象を、受け手が無いときに作らずに済ませる）。
     * 確保しない。
     */
    static boolean listened(HtmlNode target, String type) {
        HtmlNode root = target;
        for (HtmlNode n = target; n != null; n = n.parent) {
            root = n;
            TargetListeners listeners = n.rare != null ? n.rare.listeners : null;
            if (listeners != null && listeners.has(type)) return true;
            Map<String, String> attrs = n.attrs;
            if (attrs.isEmpty()) continue;
            // 属性の表が既定の形でなければ（試験の差し替えなど）、中身を見ずに受け手があるとみなす
            if (!(attrs instanceof AttributeMap am) || attributeReceives(am, type)) return true;
        }
        return root instanceof NodeDocument document && document.windowListens(type);
    }

    private static boolean attributeReceives(AttributeMap attrs, String type) {
        for (int i = 0, c = attrs.size(); i < c; i++) {
            String name = attrs.nameAt(i);
            if (name.length() == type.length() + 2 && name.regionMatches(true, 0, "on", 0, 2)
                    && name.regionMatches(true, 2, type, 0, type.length())) {
                String v = attrs.valueAt(i);
                if (v != null && !v.isEmpty()) return true;
            }
        }
        return false;
    }
}
