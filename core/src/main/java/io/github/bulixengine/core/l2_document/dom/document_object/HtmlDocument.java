package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentOwner;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentState;
import io.github.bulixengine.core.l2_document.dom.document_context.LayoutQuery;
import io.github.bulixengine.core.l2_document.dom.document_context.NodeServices;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.ListenerTarget;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.Microtasks;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.FocusOps;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.TopLayerOps;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.html_elements.GlobalAttributes;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlCollections;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlDocumentFragment;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlComment;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.TreeOps;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlRange;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.LivePositions;
import io.github.bulixengine.core.l2_document.dom.resource_loading.ImageLoad;
import io.github.bulixengine.core.l2_document.dom.resource_loading.ResourceLoads;
import io.github.bulixengine.core.l2_document.dom.tree_observers.LayoutObservers;
import io.github.bulixengine.core.l2_document.dom.tree_observers.MutationRecorder;
import io.github.bulixengine.core.l2_document.dom.tree_observers.Observations;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.dom_types.AsciiWhitespace;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.api.dom.Comment;
import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.dom.DocumentFragment;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.HTMLCollection;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.Text;
import io.github.bulixengine.core.l1_base.primitives.Leases;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * WHATWG DOM Standard の {@code Document} インターフェースを実装したクラス。
 *
 * <p>文書に接続している節の {@code id} 属性を索引（{@code nodesById}）に持ち、線形探索なしで引き当てられる。
 * 索引の更新は {@link HtmlNode} の子の増減と {@code id} 属性の変更が行うので、
 * {@code children} / {@code attrs} を直接触る経路でも索引は古くならない。</p>
 */
public class HtmlDocument extends HtmlNode implements DocumentContext {

    /** id 属性 → その id を持つ接続中の節（文書順は問わず、引くときに最初のものを選ぶ）。 */
    private final Map<String, List<HtmlNode>> nodesById = new HashMap<>();
    private String title = "";
    private DocumentState interactionState = NodeServices.get().newDocumentState();
    /** この文書が入っているビュー（入っていなければ {@link DocumentOwner#NONE}）。 */
    private DocumentOwner owner = DocumentOwner.NONE;
    /** 文書が生きている間だけ要素が持つ中身（{@link HtmlElement#hostDrawer}）。寿命の終わりに切れる。 */
    private final Leases lent = new Leases("終わった文書");
    /** 文書内に {@code inert} 属性を持つ要素がいくつあるか（0 なら不活性判定の高速経路を通れる）。 */
    private int inertAttrCount = 0;

    /** この文書を持つビューを結ぶ（寿命の終わりに文書が自分で外す）。 */
    public void owner(DocumentOwner owner) {
        this.owner = Objects.requireNonNull(owner, "owner");
        ResourceLoads loads = ResourceLoads.ifUsed(this);
        if (loads != null) loads.queue();
    }

    @Override public DocumentOwner owner() { return owner; }

    @Override public Leases lent() { return lent; }

    /**
     * この文書の独自要素の展開の規則（{@link CustomTagExpander}。{@code innerHTML}・{@code outerHTML} の断片と、この文書の Window の
     * {@code DOMParser} が読む）。ビューは自分の拡張の、エンジンの {@code DOMParser} は既定の拡張の規則を結ぶ（BX-365E。以前は断片の解析を
     * プロセスに 1 つの static の口で差し替えていた）。
     */
    private Map<String, TagMacro> tagMacros = Map.of();

    public Map<String, TagMacro> tagMacros() { return tagMacros; }

    public void tagMacros(Map<String, TagMacro> macros) { this.tagMacros = Map.copyOf(macros); }

    public HtmlDocument() {
        super(NodeType.ROOT, "root");
    }

    @Override public HtmlNode asNode() { return this; }

    @Override protected HtmlNode emptyCopy() { return new HtmlDocument(); }

    /** 文書へ伝わったイベントは Window へ続く（{@code load} を除く。HTML §8.1.8.2。まだ誰も読んでいない Window には受け手も無い）。 */
    @Nullable @Override public ListenerTarget eventParent(Event event) { return "load".equals(event.getType()) ? null : window; }

    @Override public double nowMs() { return interactionState.nowMs(); }

    @Override public Microtasks microtasks() { return window().microtasks(); }

    @Nullable @Override public EventScope.InlineRunner inlineRunner() { return owner == DocumentOwner.NONE ? null : owner; }

    @Override public boolean windowListens(String type) { return window != null && window.listens(type); }

    /** この文書の Window（初めて読まれたときに作る。BX-361A）。 */
    private DomWindow window;
    private boolean ended;
    /** 寿命の終わりの {@code pagehide} を送り終えた（ここからは、まだ持ち主がいても見えない）。 */
    private boolean gone;
    /** この文書で始まる操作の範囲。寿命が終わると替わる: 途中の操作はそこで止まり、終わった文書の節へ頁が新しく始める操作は動く。 */
    private EventScope events = new EventScope(this);

    @Override public EventScope events() { return events; }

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
    public io.github.bulixengine.api.dom.Window getDefaultView() {
        return window();
    }

    /**
     * 文書の寿命を終える（ビューを閉じた・別の文書を読み込んだ）: Window へ {@code pagehide} を送り、タイマーの口を外す（範囲を渡さずに作った
     * 購読はこの知らせで外れる）。終わりにビューへの道（持ち主と対話状態）を外し、以後は自分だけの文書になる（BX-382。フォーカスは無くなり、レイアウトの
     * 問いは 0 を返し、書き換えてもビューには届かない）。2 度目からは何もしない。
     */
    public void endLifetime() {
        if (ended) return;
        ended = true;
        events.end();
        events = new EventScope(this);
        try {
            DomWindow w = window;
            if (w != null) w.firePageHide();
            if (reactions != null) reactions.end();
        } finally {
            owner = DocumentOwner.NONE;
            ResourceLoads loads = ResourceLoads.ifUsed(this);
            if (loads != null) loads.end();
            LayoutObservers.end(this);
            lent.close();
            setInteractionState(null);
        }
    }

    @Override public boolean ended() { return ended; }

    // ---- Page Visibility（BX-376）

    @Override
    public boolean isHidden() {
        return gone || !owner.visible();
    }

    @Override
    public String getVisibilityState() {
        return isHidden() ? "hidden" : "visible";
    }

    /** 見えるかが変わった（変わった後に呼ぶ）。 */
    public void visibilityChanged() {
        events.tell(this, CoreEvent.trusted("visibilitychange", true, false));
    }

    /** {@code pagehide} の後: 見えていた文書は見えなくなる（HTML §7.4.2.2 の「visibility state を hidden にする」）。 */
    void leave() {
        boolean was = isHidden();
        gone = true;
        if (!was) visibilityChanged();
    }

    /** 拡張の要素の振る舞い（BX-363A。{@link ElementReactions#install} が結ぶ。表が空なら null）。 */
    ElementReactions reactions;

    // ---- Range / Selection

    /** 生きた範囲と文字の印と、文書の選択。 */
    private final LivePositions positions = new LivePositions(this);

    @Override public LivePositions positions() { return positions; }

    @Override
    public io.github.bulixengine.api.selection.Range createRange() {
        return new HtmlRange(this);
    }

    /** 描いていない選択の変化があるか（編集の選択は木を変えないので、フレームを頼む合図をここに置く。BX-374）。 */
    private boolean selectionChange;

    @Override
    public void selectionChanged() {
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

    @Override public io.github.bulixengine.api.selection.Selection getSelection() { return positions.selection(); }

    // ==========================================
    // :target と :defined の元になる文書の状態
    // ==========================================

    /** 文書の URL のフラグメント識別子（{@code #} の後ろ）。空ならターゲットは無い。 */
    private String targetFragment = "";
    /** {@code customElements.define} で登録した、ハイフンを含む要素名（小文字）。 */
    private final java.util.Set<String> definedCustomElements = new java.util.HashSet<>();

    /** フラグメント識別子を変える（{@code <a href="#id">} の既定動作が呼ぶ）。変わったら持ち主へ知らせる（{@code :target} の規則を解き直す）。 */
    @Override
    public void setTargetFragment(@Nullable String fragment) {
        String next = fragment == null ? "" : fragment;
        if (next.startsWith("#")) next = next.substring(1);
        if (next.equals(targetFragment)) return;
        targetFragment = next;
        HtmlNode target = getTargetElement();
        if (target != null) revealUntilFound(target); // 見つけるまで隠した祖先を見せてから :target を当てる
        owner.targetChanged();
    }

    /** {@code node} の祖先の {@code hidden=until-found} を見せる（{@code beforematch} を送る。見せたら true。BX-361D）。 */
    public boolean revealUntilFound(HtmlNode node) { return GlobalAttributes.revealUntilFound(node); }

    /** フラグメント識別子に一致する id を持つ最初の要素。無ければ null。 */
    @Nullable
    public HtmlNode getTargetElement() {
        if (targetFragment.isEmpty()) return null;
        List<HtmlNode> sameId = nodesById.get(targetFragment);
        return sameId == null || sameId.isEmpty() ? null : sameId.getFirst();
    }

    /** 文書のスタイルシートの源（採用したシートと {@code <style>}・{@code <link>}。BX-361D）。 */
    private final DocumentSheets sheets = new DocumentSheets(this);

    @Nullable @Override public CSSStyleSheet sheetOf(HtmlNode owner) { return sheets.sheetOf(owner); }

    /**
     * 文書の CSS の並び（木の {@code <style>}・{@code <link>} を文書順に、その後ろに採用したシート。BX-409）。中身が変わらない間は同じ実体で、読み手は
     * {@code ==} で比べてよい。{@code resolver} は {@code <link>} の中身を読む。
     */
    public List<PageSheet> pageSheets(@Nullable java.util.function.Function<String, String> resolver) { return sheets.pageSheets(resolver); }

    @Override public List<io.github.bulixengine.api.cssom.CSSStyleSheet> getAdoptedStyleSheets() { return sheets.adopted(); }

    @Override public void setAdoptedStyleSheets(List<io.github.bulixengine.api.cssom.CSSStyleSheet> s) { sheets.setAdopted(s); }

    @Override public io.github.bulixengine.api.cssom.StyleSheetList getStyleSheets() { return sheets.styleSheets(); }

    /** 読み込んだ文書の最初の {@code autofocus} へフォーカスする（何もフォーカスしていなければ。BX-361D）。 */
    public void focusAutofocus() { TopLayerOps.focusAutofocus(this); }

    /** 採用したか {@code <style>}・{@code <link>} のシート {@code sheet} の規則が替わった。 */
    void sheetChanged(DomStyleSheet sheet) { sheets.sheetChanged(sheet); }

    /** シートの源が変わった（持ち主に次のフレームを頼む）。 */
    void sheetSourcesChanged() {
        owner.domChanged(this, null);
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
    @Override
    public DocumentState interactionState() {
        return interactionState;
    }

    public void setInteractionState(DocumentState interactionState) {
        this.interactionState = interactionState != null ? interactionState : NodeServices.get().newDocumentState();
    }

    // ==========================================
    // CSSOM View（レイアウト結果の読み取り）
    // ==========================================

    /** レイアウト結果の読み口。ビューに入っていなければ CSSOM View は 0 を返す。 */
    @Nullable
    @Override
    public LayoutQuery layoutQuery() {
        return owner.layoutQuery();
    }

    /** 要素の算出スタイル（{@code Window#getComputedStyle} の中身）。 */
    @Override
    public CSSStyleDeclaration computedStyle(Element element) {
        HtmlNode node = element instanceof HtmlNode n ? n : null;
        LayoutQuery q = node != null ? owner.layoutQuery() : null;
        if (q != null) q.settle(); // 読む前に、まだ組んでいない変更を組む
        return interactionState.computedStyle(node, q);
    }

    @Nullable
    @Override
    public Element getScrollingElement() {
        return getDocumentElement();
    }

    /** 変更の記録（この文書の節に {@code MutationObserver} が付いたことが無ければ null。登録は節が持つ。BX-386）。 */
    @Nullable private MutationRecorder mutations;

    @Nullable @Override public NodeDocument.Mutations mutations() { return mutations; }

    @Override public void watchMutations() { if (mutations == null) mutations = new MutationRecorder(this); }

    @Override public void entered(HtmlNode node) { Observations.entered(this, node); }

    @Override
    public void leftTemplate() {
        ResourceLoads loads = ResourceLoads.ifUsed(this);
        if (loads != null) loads.leftTemplate();
    }

    @Override public void requestPointerLock(HtmlNode element) { window().pointerLock.request(element); }

    @Override public void expandTags(HtmlNode root) { CustomTagExpander.expandMacros(root, tagMacros); }

    public boolean hasInertAttributes() {
        return inertAttrCount > 0;
    }

    public void noteInertAttribute(int delta) {
        inertAttrCount = Math.max(0, inertAttrCount + delta);
    }

    /** 属性が変わった。要素の振る舞いへ知らせ、規則が読む範囲だけを汚して、持ち主に知らせる。 */
    @Override
    public void attributeChanged(HtmlNode node, String name, @Nullable String oldValue, @Nullable String newValue) {
        if (reactions != null) reactions.attributeChanged(node, name, oldValue, newValue);
        attributeWritten(node, name, oldValue, newValue);
    }

    /** 属性の表の値が替わった（属性の変化と、利用者が欄に入れた値）。規則が読む範囲だけを汚して、持ち主に知らせる。 */
    @Override
    public void attributeWritten(HtmlNode node, String name, @Nullable String oldValue, @Nullable String newValue) {
        sheets.nodeChanged(node);
        boolean inert = "inert".equals(name) && (oldValue == null) != (newValue == null);
        if (inert) noteInertAttribute(newValue != null ? 1 : -1);
        interactionState.invalidateAttribute(node, name, oldValue, newValue);
        interactionState.changeLedger().append(node, ChangeKind.ATTR, name);
        owner.domChanged(node, name);
        if (inert && newValue != null) FocusOps.leaveInert(this); // 頁のコード（blur）は、書き終えてから動かす
    }

    /** 属性に依らずに欄の検証の状態が変わった（{@code setCustomValidity}）。状態を読む規則が及ぶ範囲だけを汚して、持ち主に知らせる。 */
    @Override
    public void validityChanged(HtmlNode field) {
        interactionState.invalidateValidity(field);
        owner.domChanged(field, null);
    }

    /** 子が増減した。兄弟の並びを読む規則が及ぶ範囲だけを汚して、持ち主に知らせる。 */
    @Override
    public void childListChanged(HtmlNode parent) {
        interactionState.invalidateChildList(parent);
        sheets.nodeChanged(parent);
        interactionState.changeLedger().append(parent, ChangeKind.CHILDREN);
        owner.domChanged(parent, null);
    }

    /**
     * 外した部分木 {@code subtree} が同じ番号で戻った。外れていた間の変更は台帳に載っていないので、前に組んだ箱を使わせない（BX-386）。
     */
    @Override
    public void returned(HtmlNode subtree) {
        interactionState.changeLedger().append(subtree, ChangeKind.RETURNED);
    }

    /** {@code DocumentLink#nodeChanged} から呼ばれる。再スタイルを台帳へ書き（算出スタイルを使い回させない）、持ち主に知らせる。 */
    @Override
    public void nodeChanged(HtmlNode node, @Nullable String attributeName) {
        interactionState.invalidateNode(node);
        sheets.nodeChanged(node);
        // 文字の節 → TEXT。属性名の無い要素の変更（内容の差し替え）は、箱の木には子の増減として効く → CHILDREN
        interactionState.changeLedger().append(node, node.nodeType == NodeType.TEXT ? ChangeKind.TEXT
                : attributeName == null ? ChangeKind.CHILDREN : ChangeKind.ATTR, attributeName);
        owner.domChanged(node, attributeName);
    }

    @Nullable @Override public Element getPointerLockElement() { return window == null ? null : (Element) window.pointerLock.element(); }

    @Override public void exitPointerLock() { if (window != null) window.pointerLock.release(); }

    @Nullable
    @Override
    public Element elementFromPoint(double x, double y) {
        LayoutQuery query = layoutQuery();
        if (query == null || !(x >= 0 && y >= 0 && x < query.viewportWidth() && y < query.viewportHeight())) return null;
        HtmlNode at = query.nodeAt(x, y);
        while (at != null && !(at instanceof Element)) at = at.parent();
        return at instanceof Element e ? e : getDocumentElement();
    }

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
     * フォーカス中の要素を更新し、焦点イベントを送る（{@link FocusOps#move}）。
     *
     * @return 対話状態かフォーカス先が変わったとき true
     */
    @Override
    public boolean setFocusedElement(@Nullable Element element, boolean focusVisible) {
        return FocusOps.move(this, element instanceof HtmlNode node ? node : null, focusVisible, null);
    }

    /** 索引に載っている節の数（明示した id を持つ接続中の節だけ。派生鍵の節は含まない）。 */
    public int indexedNodeCount() {
        int n = 0;
        for (List<HtmlNode> same : nodesById.values()) n += same.size();
        return n;
    }

    @Override
    public void added(HtmlNode parent, HtmlNode child) {
        indexTree(child);
        if (DocumentSheets.containsOwner(child)) sheets.ownerChanged();
    }

    private void indexTree(HtmlNode subtree) {
        if (reactions != null) reactions.attached(subtree);
        if (subtree.hasAttribute("inert")) inertAttrCount++;
        index(subtree.getId(), subtree);
        if (subtree instanceof ImageLoad.Holder h) h.imageLoad().connectionChanged(this);
        for (HtmlNode child : subtree.children()) {
            indexTree(child);
        }
    }

    @Override
    public void removed(HtmlNode parent, HtmlNode child) {
        unindexTree(child);
        if (DocumentSheets.containsOwner(child)) sheets.ownerChanged();
        if (window != null) window.pointerLock.removed(child);
        interactionState.removed(parent, child);
    }

    /** 部品を含む部分木か {@code legend} の出入り（{@code child} が null なら、残る子の並べ替え）は、部品の状態を替えうる（BX-388）。 */
    @Override
    public void settled(HtmlNode parent, @Nullable HtmlNode child) {
        if (child == null || FormRules.mayHoldControls(child)) interactionState.invalidateMoved(parent, child);
    }

    private void unindexTree(HtmlNode subtree) {
        if (reactions != null) reactions.detached(subtree);
        if (subtree.hasAttribute("inert")) {
            inertAttrCount = Math.max(0, inertAttrCount - 1);
        }
        unindex(subtree.getId(), subtree);
        if (subtree instanceof ImageLoad.Holder h) h.imageLoad().connectionChanged(this);
        for (HtmlNode child : subtree.children()) {
            unindexTree(child);
        }
    }

    /** 接続中の節の {@code id} 属性が変わったときの付け替え。 */
    @Override
    public void reindexNode(HtmlNode node, String oldId, String newId) {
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

    /** 索引から、{@code id} 属性が {@code id} の要素の全てを引く（順は決まらない。変えてよい写し）。 */
    @Override
    public List<HtmlNode> indexedElements(String id) {
        List<HtmlNode> out = new ArrayList<>(1);
        for (HtmlNode node : nodesById.getOrDefault(id, List.of())) if (node.nodeType == NodeType.ELEMENT && id.equals(node.getId())) out.add(node);
        return out;
    }

    /**
     * 索引から、{@code scope} の部分木にある最初の（文書順で先頭の）節を引く。
     * 索引の外で {@code id} が書き換わった節（属性表のイテレータ越しの削除など）は、ここで取り除く。
     */
    @Override
    public HtmlNode lookupIndexed(String id, boolean elementOnly, HtmlNode scope) {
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
        for (HtmlNode child : children()) {
            if (child instanceof Element el) {
                if ("html".equalsIgnoreCase(el.getTagName())) return el;
            }
        }
        for (HtmlNode child : children()) {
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
        return own(HtmlElement.create(tagName));
    }

    @Override
    public Text createTextNode(String data) {
        return own(new HtmlText(data));
    }

    @Override
    public Comment createComment(String data) {
        return own(new HtmlComment(data));
    }

    @Override
    public DocumentFragment createDocumentFragment() {
        return own(new HtmlDocumentFragment());
    }

    /** 作ったばかりの節 {@code node} を、この文書のものにする。 */
    private <T extends HtmlNode> T own(T node) {
        NodeBuild.bindDocument(node, this);
        return node;
    }

    @Nullable
    @Override
    public HtmlElement querySelector(String selectors) { return (HtmlElement) super.querySelector(selectors); }

    @Nullable
    @Override
    public HtmlElement getElementById(String id) { return (HtmlElement) super.getElementById(id); }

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

    @Override
    public HTMLCollection getElementsByTagName(String qualifiedName) {
        return HtmlCollections.byTagName(this, qualifiedName);
    }

    @Override
    public HTMLCollection getElementsByClassName(String classNames) {
        return HtmlCollections.byClassName(this, classNames);
    }
}
