package io.github.bulixengine.core.dom.node;


import io.github.bulixengine.web.Comment;
import io.github.bulixengine.web.CSSStyleDeclaration;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.DocumentFragment;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLCollection;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.NodeList;
import io.github.bulixengine.web.Text;
import io.github.bulixengine.web.Event;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * WHATWG DOM Standard の {@link Document} インターフェースを実装したクラス。
 *
 * <p>文書に接続している節の {@code id} 属性を索引（{@code nodesById}）に持ち、線形探索なしで引き当てられる。
 * 索引の更新は {@link HtmlNode} の子の増減と {@code id} 属性の変更が行うので、
 * {@code children} / {@code attrs} を直接触る経路でも索引は古くならない。</p>
 */
public class HtmlDocument extends HtmlNode implements Document {

    /** id 属性 → その id を持つ接続中の節（文書順は問わず、引くときに最初のものを選ぶ）。 */
    private final Map<String, List<HtmlNode>> nodesById = new HashMap<>();
    private String title = "";
    private DocumentState interactionState = NodeServices.get().newDocumentState();
    private InlineActionSink inlineActionSink = null;
    /** 文書内に {@code inert} 属性を持つ要素がいくつあるか（0 なら不活性判定の高速経路を通れる）。 */
    private int inertAttrCount = 0;

    /**
     * 文書の外へ出ていく入口。イベントの伝播が終わり、{@code preventDefault} されていなければ、
     * 伝播経路の節が持つ {@code on*} 属性のアクション名が、順にここへ渡る。
     * 文書の外（描画やネットワーク）がアクション名の意味を決めるので、DOM 側は名前と宣言を渡すだけにする。
     */
    @FunctionalInterface
    public interface InlineActionSink {
        /** {@code onclick="アクション名"} のような属性ハンドラ。 */
        void run(HtmlNode node, Event event, String action);
    }

    public void setInlineActionSink(@Nullable InlineActionSink sink) {
        this.inlineActionSink = sink;
    }

    @Nullable
    public InlineActionSink inlineActionSink() {
        return inlineActionSink;
    }

    /**
     * この文書の独自要素の展開の規則（{@link CustomTagExpander}。{@code innerHTML}・{@code outerHTML} の断片と、この文書の Window の
     * {@code DOMParser} が読む）。ビューは自分の拡張の、エンジンの {@code DOMParser} は既定の拡張の規則を結ぶ（M6f-7E。以前は断片の解析を
     * プロセスに 1 つの static の口で差し替えていた）。
     */
    private Map<String, TagMacro> tagMacros = Map.of();

    public Map<String, TagMacro> tagMacros() { return tagMacros; }

    public void tagMacros(Map<String, TagMacro> macros) { this.tagMacros = Map.copyOf(macros); }

    /** 文書のスタイルシート（{@code css.StyleSheet}。インライン svg の描画が読む。ノードの型はスタイルシートの型を知らない）。 */
    public volatile Object authorSheet;

    public HtmlDocument() {
        super(NodeType.ROOT, "root");
        this.ownerDocument = this;
    }

    /** この文書の Window（初めて読まれたときに作る。M6f-3A）。 */
    private DomWindow window;
    boolean ended;

    /** この文書の Window（{@code document.defaultView}。無ければ作る）。 */
    public DomWindow window() {
        DomWindow w = window;
        if (w == null) window = w = new DomWindow(this);
        return w;
    }

    /** 作った Window（まだ誰も読んでいなければ null。配送の経路が Window を作らずに済ませる）。 */
    @Nullable
    public DomWindow windowIfCreated() {
        return window;
    }

    @Override
    public io.github.bulixengine.web.Window getDefaultView() {
        return window();
    }

    /**
     * 文書の寿命を終える（ビューを閉じた・別の文書を読み込んだ）: Window へ {@code pagehide} を送り、タイマーの口を外す（範囲を渡さずに作った
     * 購読はこの知らせで外れる）。2 度目からは何もしない。
     */
    public void endLifetime() {
        if (ended) return;
        ended = true;
        DomWindow w = window;
        if (w != null) w.firePageHide();
        if (reactions != null) reactions.end();
    }

    /** 拡張の要素の振る舞い（M6f-5A。{@link ElementReactions#install} が結ぶ。表が空なら null）。 */
    ElementReactions reactions;

    // ---- Range / Selection

    /** 生きた範囲（弱参照。使われなくなった範囲は集められる）。節の増減と文字の変更で境界点を直す。 */
    private final List<java.lang.ref.WeakReference<HtmlRange>> liveRanges = new java.util.concurrent.CopyOnWriteArrayList<>();
    private HtmlSelection selection;

    void registerRange(HtmlRange range) {
        liveRanges.removeIf(ref -> ref.get() == null);
        liveRanges.add(new java.lang.ref.WeakReference<>(range));
    }

    private void forEachRange(java.util.function.Consumer<HtmlRange> action) {
        if (liveRanges.isEmpty()) return;
        for (var ref : liveRanges) {
            HtmlRange range = ref.get();
            if (range != null) action.accept(range);
        }
    }

    void rangesNodeInserted(HtmlNode parent, int index, int count) {
        forEachRange(r -> r.onInsert(parent, index, count));
    }

    void rangesNodeRemoving(HtmlNode removed, HtmlNode parent, int index) {
        forEachRange(r -> r.onRemove(removed, parent, index));
    }

    void rangesReplaceData(HtmlNode node, int offset, int count, int newLength) {
        forEachRange(r -> r.onReplaceData(node, offset, count, newLength));
    }

    void rangesSplitText(HtmlNode node, int offset, HtmlNode newNode) {
        forEachRange(r -> r.onSplitText(node, offset, newNode));
    }

    @Override
    public io.github.bulixengine.web.Range createRange() {
        return new HtmlRange(this);
    }

    /** 描いていない選択の変化があるか（編集の選択は木を変えないので、フレームを頼む合図をここに置く。M6f-10）。 */
    private boolean selectionChange;

    void selectionChanged() {
        selectionChange = true;
    }

    public boolean selectionChangePending() {
        return selectionChange;
    }

    /** {@link #selectionChangePending} を下ろして返す（描く側が拾う）。 */
    public boolean takeSelectionChange() {
        boolean was = selectionChange;
        selectionChange = false;
        return was;
    }

    @Override
    public io.github.bulixengine.web.Selection getSelection() {
        if (selection == null) selection = new HtmlSelection(this);
        return selection;
    }

    // ==========================================
    // :target と :defined の元になる文書の状態
    // ==========================================

    /** 文書の URL のフラグメント識別子（{@code #} の後ろ）。空ならターゲットは無い。 */
    private String targetFragment = "";
    /** {@code customElements.define} で登録した、ハイフンを含む要素名（小文字）。 */
    private final java.util.Set<String> definedCustomElements = new java.util.HashSet<>();
    private java.util.function.BiConsumer<HtmlNode, HtmlNode> targetChangeListener = null;

    /**
     * フラグメント識別子を変える（{@code <a href="#id">} の既定動作が呼ぶ）。{@code :target} の規則が掛かる
     * 前後の要素を再スタイルできるよう、変わったときは前のターゲットと新しいターゲットをリスナーへ渡す。
     */
    public void setTargetFragment(@Nullable String fragment) {
        String next = fragment == null ? "" : fragment;
        if (next.startsWith("#")) next = next.substring(1);
        if (next.equals(targetFragment)) return;
        HtmlNode before = getTargetElement();
        targetFragment = next;
        HtmlNode target = getTargetElement();
        if (target != null) revealUntilFound(target); // 見つけるまで隠した祖先を見せてから :target を当てる
        if (targetChangeListener != null) targetChangeListener.accept(before, getTargetElement());
    }

    /** {@code node} の祖先の {@code hidden=until-found} を見せる（{@code beforematch} を送る。見せたら true。M6f-3D）。 */
    public boolean revealUntilFound(HtmlNode node) { return GlobalAttributes.revealUntilFound(node); }

    /** フラグメント識別子に一致する id を持つ最初の要素。無ければ null。 */
    @Nullable
    public HtmlNode getTargetElement() {
        if (targetFragment.isEmpty()) return null;
        List<HtmlNode> sameId = nodesById.get(targetFragment);
        return sameId == null || sameId.isEmpty() ? null : sameId.getFirst();
    }

    public void setTargetChangeListener(@Nullable java.util.function.BiConsumer<HtmlNode, HtmlNode> listener) {
        this.targetChangeListener = listener;
    }

    /** 文書のスタイルシートの源（採用したシートと {@code <style>}・{@code <link>}。M6f-3D）。 */
    private final DocumentSheets sheets = new DocumentSheets(this);

    DocumentSheets sheets() { return sheets; }

    /** 採用したシートの CSS（作者スタイルの末尾に足す。M3f-2: 変わると別の値になる）。 */
    public String adoptedCss() { return sheets.adoptedCss(); }

    public String ownerSheetsCss(@Nullable java.util.function.Function<String, String> resolver) { return sheets.ownerCss(resolver); }

    @Override public List<io.github.bulixengine.web.CSSStyleSheet> getAdoptedStyleSheets() { return sheets.adopted(); }

    @Override public void setAdoptedStyleSheets(List<io.github.bulixengine.web.CSSStyleSheet> s) { sheets.setAdopted(s); }

    @Override public io.github.bulixengine.web.StyleSheetList getStyleSheets() { return sheets.styleSheets(); }

    /** 読み込んだ文書の最初の {@code autofocus} へフォーカスする（何もフォーカスしていなければ。M6f-3D）。 */
    public void focusAutofocus() { TopLayerOps.focusAutofocus(this); }

    /** シートの源が変わった（持ち主に次のフレームを頼む）。 */
    void sheetSourcesChanged() {
        if (domChangeListener != null) domChangeListener.onDomChanged(this, null);
    }

    /** ハイフンを含む要素名を、定義済みのカスタム要素として登録する。 */
    public void defineCustomElement(String name) {
        if (name != null) definedCustomElements.add(name.toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * {@code :defined} に一致する要素名か。標準の要素と（ハイフンを含まない）未知の要素は常に定義済み、
     * ハイフンを含む名前は {@link #defineCustomElement} で登録されたときだけ定義済み
     * （HTML §4.13.2 の予約名は登録できないので常に定義済み扱い）。
     */
    public boolean isElementDefined(String tagName) {
        if (tagName == null || tagName.indexOf('-') < 0) return true;
        String name = tagName.toLowerCase(java.util.Locale.ROOT);
        return switch (name) {
            case "annotation-xml", "color-profile", "font-face", "font-face-src", "font-face-uri",
                 "font-face-format", "font-face-name", "missing-glyph" -> true;
            default -> definedCustomElements.contains(name);
        };
    }

    /** この文書の対話状態。セッションに属する文書では、セッションの {@link InteractionState} が挿し込まれる。 */
    public DocumentState interactionState() {
        return interactionState;
    }

    public void setInteractionState(DocumentState interactionState) {
        this.interactionState = interactionState != null ? interactionState : NodeServices.get().newDocumentState();
    }

    // ==========================================
    // CSSOM View（レイアウト結果の読み取り）
    // ==========================================

    private LayoutQuery layoutQuery;
    private final List<LayoutObserver> layoutObservers = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** レイアウト結果の読み口。差し込まれていなければ CSSOM View は 0 を返す。 */
    @Nullable
    public LayoutQuery layoutQuery() {
        return layoutQuery;
    }

    public void setLayoutQuery(@Nullable LayoutQuery layoutQuery) {
        this.layoutQuery = layoutQuery;
    }

    /** 要素の算出スタイル（{@code Window#getComputedStyle} の中身）。 */
    public CSSStyleDeclaration computedStyle(Element element) {
        HtmlNode node = element instanceof HtmlNode n ? n : null;
        boolean laidOut = node != null && layoutQuery != null;
        return interactionState.computedStyle(node, laidOut ? layoutQuery.metrics(node) : null, laidOut ? layoutQuery.moving(node) : null);
    }

    @Nullable
    @Override
    public Element getScrollingElement() {
        return getDocumentElement();
    }

    /**
     * 監視を始めた（観測者を足した、または観測者が新しい対象を足した）: 次のフレームで、レイアウトが変わらなくても観測者へ知らせる
     * （監視の最初の 1 回。Intersection Observer §3.2.5・Resize Observer §3.4）。
     */
    public void addLayoutObserver(LayoutObserver observer) {
        if (!layoutObservers.contains(observer)) layoutObservers.add(observer);
        layoutObserversAdded = true;
    }

    /** 最初の知らせを待つ観測者がいるか（{@link #addLayoutObserver} の後、まだ {@link #notifyLayoutObservers} していない）。 */
    public boolean layoutObserversAdded() {
        return layoutObserversAdded;
    }

    public void removeLayoutObserver(LayoutObserver observer) { layoutObservers.remove(observer); }

    private boolean deliveringLayoutObservers;
    private boolean layoutObserversAdded;

    private final List<io.github.bulixengine.core.dom.node.MutationObserverManager.HtmlMutationObserver> mutationObservers =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /** この文書を観測中の MutationObserver。文書と同じ寿命で、文書が捨てられれば一緒に解放される。 */
    public List<io.github.bulixengine.core.dom.node.MutationObserverManager.HtmlMutationObserver> mutationObservers() {
        return mutationObservers;
    }

    public void notifyLayoutObservers() {
        if (deliveringLayoutObservers) return;
        layoutObserversAdded = false;
        if (layoutObservers.isEmpty()) return;
        deliveringLayoutObservers = true;
        try {
            for (LayoutObserver observer : layoutObservers) {
                try {
                    window().runCallback(observer::layoutUpdated); // 観測者のコールバックごとに checkpoint
                } catch (RuntimeException e) { // 他の観測や描画は止めない
                    window().errors().report(io.github.bulixengine.host.ErrorReport.Source.OBSERVER, observer.kind(), e);
                }
            }
        } finally {
            deliveringLayoutObservers = false;
        }
    }

    /** DOM の操作で文書の中身が変わったときの知らせ先（持ち主のセッション）。 */
    @FunctionalInterface
    public interface DomChangeListener {
        /**
         * @param node          変わった節（子の並びの変化なら親）
         * @param attributeName 属性の変化ならその名前、子の並び・文字の変化なら null
         */
        void onDomChanged(HtmlNode node, @Nullable String attributeName);
    }

    private DomChangeListener domChangeListener;

    public void setDomChangeListener(@Nullable DomChangeListener listener) {
        this.domChangeListener = listener;
    }

    public boolean hasInertAttributes() {
        return inertAttrCount > 0;
    }

    public void noteInertAttribute(int delta) {
        inertAttrCount = Math.max(0, inertAttrCount + delta);
    }

    /** 不活性になった要素のフォーカス・ホバー・押下状態を解除する。 */
    public void clearInertFocusAndPointer() {
        HtmlNode focused = interactionState.focusedNode();
        if (focused != null && interactionState.isInert(focused)) {
            setFocusedElement(null, false);
        }
        interactionState.clearInertPointerStates();
    }

    /** 属性が変わった。規則が読む範囲だけを汚して、持ち主に知らせる。 */
    void attributeChanged(HtmlNode node, String name, @Nullable String oldValue, @Nullable String newValue) {
        if (reactions != null) reactions.attributeChanged(node, name, oldValue, newValue);
        sheets.nodeChanged(node);
        if ("inert".equals(name)) {
            if (oldValue == null && newValue != null) {
                inertAttrCount++;
                clearInertFocusAndPointer();
            } else if (oldValue != null && newValue == null) {
                inertAttrCount = Math.max(0, inertAttrCount - 1);
            }
        }
        interactionState.invalidateAttribute(node, name, oldValue, newValue);
        interactionState.changeLedger().append(node, ChangeKind.ATTR, name);
        DomChangeListener listener = domChangeListener;
        if (listener != null) listener.onDomChanged(node, name);
    }

    /** 子が増減した。兄弟の並びを読む規則が及ぶ範囲だけを汚して、持ち主に知らせる。 */
    void childListChanged(HtmlNode parent) {
        interactionState.invalidateChildList(parent);
        sheets.nodeChanged(parent);
        interactionState.changeLedger().append(parent, ChangeKind.CHILDREN);
        DomChangeListener listener = domChangeListener;
        if (listener != null) listener.onDomChanged(parent, null);
    }

    /** {@link DocumentLink#nodeChanged} から呼ばれる。再スタイルを台帳へ書き（算出スタイルを使い回させない）、持ち主に知らせる。 */
    void nodeChanged(HtmlNode node, @Nullable String attributeName) {
        interactionState.invalidateNode(node);
        sheets.nodeChanged(node);
        // 文字の節 → TEXT。属性名の無い要素の変更（内容の差し替え）は、箱の木には子の増減として効く → CHILDREN
        interactionState.changeLedger().append(node, node.nodeType == NodeType.TEXT ? ChangeKind.TEXT
                : attributeName == null ? ChangeKind.CHILDREN : ChangeKind.ATTR, attributeName);
        DomChangeListener listener = domChangeListener;
        if (listener != null) listener.onDomChanged(node, attributeName);
    }

    @Nullable @Override public Element getPointerLockElement() { return window == null ? null : (Element) window.pointerLock.element(); }

    @Override public void exitPointerLock() { if (window != null) window.pointerLock.release(); }

    @Nullable
    @Override
    public Element getActiveElement() {
        HtmlNode focused = interactionState.focusedNode();
        if (focused instanceof Element element) return element;
        Element body = getBody();
        if (body != null) return body;
        return getDocumentElement();
    }

    /**
     * フォーカス中の要素を更新し、焦点イベントを送る。
     *
     * @return 対話状態かフォーカス先が変わったとき true
     */
    public boolean setFocusedElement(@Nullable Element element, boolean focusVisible) {
        HtmlNode target = element instanceof HtmlNode node ? node : null;
        if (target != null && interactionState.isInert(target)) {
            HtmlNode old = interactionState.focusedNode();
            if (old != null && interactionState.isInert(old)) {
                return setFocusedElement(null, false);
            }
            return false;
        }
        HtmlNode oldActive = interactionState.focusedNode();
        if (oldActive == target) {
            return target != null && interactionState.setFocusedNode(target, focusVisible);
        }

        interactionState.setFocusedNode(target, focusVisible);

        if (oldActive != null) {
            oldActive.dispatchEvent(new CoreEvent.CoreFocusEvent("focusout", true, false, element));
            oldActive.dispatchEvent(new CoreEvent.CoreFocusEvent("blur", false, false, element));
        }

        if (target != null) {
            target.dispatchEvent(new CoreEvent.CoreFocusEvent("focusin", true, false, oldActive));
            target.dispatchEvent(new CoreEvent.CoreFocusEvent("focus", false, false, oldActive));
        }
        return true;
    }

    /** 索引に載っている節の数（明示した id を持つ接続中の節だけ。派生鍵の節は含まない）。 */
    public int indexedNodeCount() {
        int n = 0;
        for (List<HtmlNode> same : nodesById.values()) n += same.size();
        return n;
    }

    /** {@code subtree} の根と子孫を索引に載せる。 */
    void indexSubtree(HtmlNode subtree) {
        indexTree(subtree);
        if (DocumentSheets.containsOwner(subtree)) sheets.ownerChanged();
    }

    private void indexTree(HtmlNode subtree) {
        if (reactions != null) reactions.attached(subtree);
        if (subtree.attrs != null && subtree.attrs.containsKey("inert")) inertAttrCount++;
        index(subtree.getId(), subtree);
        for (HtmlNode child : subtree.children) {
            indexTree(child);
        }
    }

    /** {@code subtree} の根と子孫を索引から外す。 */
    void unindexSubtree(HtmlNode subtree) {
        unindexTree(subtree);
        if (DocumentSheets.containsOwner(subtree)) sheets.ownerChanged();
    }

    private void unindexTree(HtmlNode subtree) {
        if (reactions != null) reactions.detached(subtree);
        if (subtree.attrs != null && subtree.attrs.containsKey("inert")) {
            inertAttrCount = Math.max(0, inertAttrCount - 1);
        }
        unindex(subtree.getId(), subtree);
        for (HtmlNode child : subtree.children) {
            unindexTree(child);
        }
    }

    /** 接続中の節の {@code id} 属性が変わったときの付け替え。 */
    void reindexNode(HtmlNode node, String oldId, String newId) {
        unindex(oldId, node);
        index(newId, node);
    }

    private void index(String id, HtmlNode node) {
        if (id == null || id.isEmpty()) return;
        List<HtmlNode> sameId = nodesById.computeIfAbsent(id, key -> new ArrayList<>(1));
        if (!sameId.contains(node)) sameId.add(node);
    }

    private void unindex(String id, HtmlNode node) {
        if (id == null || id.isEmpty()) return;
        List<HtmlNode> sameId = nodesById.get(id);
        if (sameId == null) return;
        sameId.remove(node);
        if (sameId.isEmpty()) nodesById.remove(id);
    }

    /**
     * 索引から、{@code scope} の部分木にある最初の（文書順で先頭の）節を引く。
     * 索引の外で {@code id} が書き換わった節（属性表のイテレータ越しの削除など）は、ここで取り除く。
     */
    HtmlNode lookupIndexed(String id, boolean elementOnly, HtmlNode scope) {
        List<HtmlNode> sameId = nodesById.get(id);
        if (sameId == null) return null;
        sameId.removeIf(node -> !id.equals(node.getId()));
        HtmlNode first = null;
        for (HtmlNode node : sameId) {
            if (elementOnly && !(node instanceof Element)) continue;
            if (!scope.contains(node)) continue;
            if (first == null || (first.compareDocumentPosition(node) & Node.DOCUMENT_POSITION_PRECEDING) != 0) {
                first = node;
            }
        }
        if (sameId.isEmpty()) nodesById.remove(id);
        return first;
    }

    @Nullable
    @Override
    public Element getDocumentElement() {
        for (HtmlNode child : children) {
            if (child instanceof Element el) {
                if ("html".equalsIgnoreCase(el.getTagName())) return el;
            }
        }
        for (HtmlNode child : children) {
            if (child instanceof Element el) return el;
        }
        return null;
    }

    @Nullable
    @Override
    public Element getBody() {
        Element root = getDocumentElement();
        if (root == null) return null;
        for (Node child : root.getChildNodes()) {
            if (child instanceof Element el && "body".equalsIgnoreCase(el.getTagName())) {
                return el;
            }
        }
        return null;
    }

    @Nullable
    @Override
    public Element getHead() {
        Element root = getDocumentElement();
        if (root == null) return null;
        for (Node child : root.getChildNodes()) {
            if (child instanceof Element el && "head".equalsIgnoreCase(el.getTagName())) {
                return el;
            }
        }
        return null;
    }

    @Override
    public String getTitle() {
        Element head = getHead();
        if (head != null) {
            for (Node child : head.getChildNodes()) {
                if (child instanceof Element el && "title".equalsIgnoreCase(el.getTagName())) {
                    String text = el.getTextContent();
                    return text != null ? AsciiWhitespace.stripAndCollapse(text) : "";
                }
            }
        }
        return title;
    }

    @Override
    public void setTitle(String title) {
        this.title = title != null ? title : "";
        Element head = getHead();
        if (head != null) {
            for (Node child : head.getChildNodes()) {
                if (child instanceof Element el && "title".equalsIgnoreCase(el.getTagName())) {
                    el.setTextContent(this.title);
                    return;
                }
            }
            HtmlElement titleEl = HtmlElement.create("title");
            titleEl.setTextContent(this.title);
            head.appendChild(titleEl);
        }
    }

    @Override
    public Element createElement(String tagName) {
        HtmlElement el = HtmlElement.create(tagName);
        el.ownerDocument = this;
        return el;
    }

    @Override
    public Text createTextNode(String data) {
        HtmlText txt = new HtmlText(data);
        txt.ownerDocument = this;
        return txt;
    }

    @Override
    public Comment createComment(String data) {
        HtmlComment comment = new HtmlComment(data);
        comment.ownerDocument = this;
        return comment;
    }

    @Override
    public DocumentFragment createDocumentFragment() {
        HtmlDocumentFragment frag = new HtmlDocumentFragment();
        frag.ownerDocument = this;
        return frag;
    }

    @Nullable
    @Override
    public HtmlElement querySelector(String selectors) {
        return querySelectorImpl(selectors);
    }

    @Override
    public HTMLCollection getChildren() {
        return HtmlCollections.forChildren(this);
    }

    @Nullable
    @Override
    public Element getFirstElementChild() {
        return TreeOps.firstElementChild(this);
    }

    @Nullable
    @Override
    public Element getLastElementChild() {
        return TreeOps.lastElementChild(this);
    }

    @Override
    public int getChildElementCount() {
        return TreeOps.childElementCount(this);
    }

    @Override
    public void prepend(Node... nodes) {
        TreeOps.prepend(this, nodes);
    }

    @Override
    public void append(Node... nodes) {
        TreeOps.append(this, nodes);
    }

    @Override
    public void replaceChildren(Node... nodes) {
        TreeOps.replaceChildren(this, nodes);
    }

    private HtmlElement querySelectorImpl(String selectors) {
        return HtmlCollections.querySelector(this, selectors);
    }

    @Override
    public NodeList querySelectorAll(String selectors) {
        return HtmlCollections.querySelectorAll(this, selectors);
    }

    @Override
    public HTMLCollection getElementsByTagName(String qualifiedName) {
        return HtmlCollections.byTagName(this, qualifiedName);
    }

    @Override
    public HTMLCollection getElementsByClassName(String classNames) {
        return HtmlCollections.byClassName(this, classNames);
    }

    /**
     * WHATWG DOM Standard の {@link Comment} インターフェースを実装したクラス。
     */
    public static class HtmlComment extends HtmlNode implements Comment {

        public HtmlComment(String data) {
            super(NodeType.COMMENT, "#comment");
            this.text = data != null ? data : "";
        }

        @Override
        public String getData() {
            return text;
        }

        @Override
        public void setData(String data) {
            CharacterDataOps.replaceData(this, 0, text.length(), data);
        }

        @Override
        public int getLength() {
            return text.length();
        }

        @Override
        public String substringData(int offset, int count) {
            return CharacterDataOps.substringData(this, offset, count);
        }
    
        @Override
        public void appendData(String data) {
            CharacterDataOps.replaceData(this, text.length(), 0, data);
        }
    
        @Override
        public void insertData(int offset, String data) {
            CharacterDataOps.replaceData(this, offset, 0, data);
        }
    
        @Override
        public void deleteData(int offset, int count) {
            CharacterDataOps.replaceData(this, offset, count, "");
        }
    
        @Override
        public void replaceData(int offset, int count, String data) {
            CharacterDataOps.replaceData(this, offset, count, data);
        }
    
        @Override
        public void remove() {
            super.remove();
        }
    
        @Nullable
        @Override
        public io.github.bulixengine.web.Element getPreviousElementSibling() {
            return TreeOps.siblingElement(this, -1);
        }
    
        @Nullable
        @Override
        public io.github.bulixengine.web.Element getNextElementSibling() {
            return TreeOps.siblingElement(this, 1);
        }
    }

    /**
     * WHATWG DOM Standard の {@link DocumentFragment} インターフェースを実装したクラス。
     */
    public static class HtmlDocumentFragment extends HtmlNode implements DocumentFragment {

        public HtmlDocumentFragment() {
            super(NodeType.DOCUMENT_FRAGMENT, "#document-fragment");
        }

        @Override
        public HTMLCollection getChildren() {
            return HtmlCollections.forChildren(this);
        }

        @Nullable
        @Override
        public Element getFirstElementChild() {
            return TreeOps.firstElementChild(this);
        }

        @Nullable
        @Override
        public Element getLastElementChild() {
            return TreeOps.lastElementChild(this);
        }

        @Override
        public int getChildElementCount() {
            return TreeOps.childElementCount(this);
        }

        @Override
        public void prepend(Node... nodes) {
            TreeOps.prepend(this, nodes);
        }

        @Override
        public void append(Node... nodes) {
            TreeOps.append(this, nodes);
        }

        @Override
        public void replaceChildren(Node... nodes) {
            TreeOps.replaceChildren(this, nodes);
        }

        @Nullable
        @Override
        public HtmlElement querySelector(String selectors) {
            return HtmlCollections.querySelector(this, selectors);
        }

        @Override
        public NodeList querySelectorAll(String selectors) {
            return HtmlCollections.querySelectorAll(this, selectors);
        }
    }
}
