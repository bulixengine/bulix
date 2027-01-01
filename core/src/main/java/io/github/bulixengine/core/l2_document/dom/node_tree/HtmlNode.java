package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.dom_types.NodeLists;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRegistry;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.ListenerTarget;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.NodeList;
import io.github.bulixengine.api.event.AddEventListenerOptions;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.event.EventListenerOptions;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.EventDispatcher.EventListenerEntry;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * DOM ツリーの基礎となるノードクラス（WHATWG DOM の {@link Node}。事前検証を伴う木の操作と ChildNode ミックスイン）。
 *
 * <p>木の形の正本は子の並び（{@link #children}）と {@link #parent} だけ。節に付く他の情報は役割ごとに分けた（BX-198）:
 * 番号は {@link NodeNumbering}（空間は {@link NodeIds}）、セレクタの足切りは {@link SelectorIndex}、
 * 属性の上の便利な操作は {@link NodeAttributes}、イベントは {@link EventScope}、木の変更（挿入・削除・ChildNode）・文書順・複製は {@link TreeOps}。
 * つながっている文書への変化の知らせと子の付け外しの手入れは {@link DocumentLink}、まれにしか使わない欄は {@link NodeRare}。
 * 知らせない構築の口は {@link NodeBuild}。このクラスは節の欄（木の形・番号と鍵・セレクタの足切り・属性の版）と、
 * それを読む口・DOM の API の入口だけを持つ（BX-164B: BX-164A で行数を合わせるために挟んだ上位の {@code NodeState} を戻し、振る舞いを部品へ出した。
 * 計画書 §1.4 決定 L）。</p>
 *
 * <p>欄（属性の表・子の並び・親・文字・文書・印）はこのパッケージの中だけが触り、外は下の読む口と {@link NodeBuild} を通す（BX-221 ①。表現を
 * 替えられるようにするため。欄を公開に戻すと {@code EngineStateGuardTest#domNodeFieldsStayHidden} が落とす）。</p>
 */
@org.jetbrains.annotations.ApiStatus.Internal
public class HtmlNode implements Node, ListenerTarget {

    /** 派生鍵の接頭辞。作者の id にまず現れない文字で始める。 */
    public static final char DERIVED_KEY_PREFIX = '~';
    /** テキスト節の派生鍵の接頭辞（{@code ~t番号}）。描画では文字の節だけ位置を持たないので、鍵から区別できるようにする。 */
    public static final String DERIVED_TEXT_KEY_PREFIX = "~t";

    /**
     * @throws java.lang.IllegalArgumentException 要素の種類なのに {@link Element} でない（要素は {@code HtmlElement.create} で作る）
     */
    public HtmlNode(NodeType type, String tag) {
        if (type == NodeType.ELEMENT && !(this instanceof Element)) {
            throw new IllegalArgumentException("要素は HtmlElement.create で作る: " + tag);
        }
        this.nodeType = type;
        this.tag = tag != null ? tag : "";
        boolean leaf = type == NodeType.TEXT || type == NodeType.COMMENT;
        this.attrs = leaf ? NO_ATTRS : new AttributeMap(this);
        this.children = leaf ? NO_CHILDREN : new ChildList(this);
        SelectorIndex.init(this);
        if (this instanceof NodeDocument self) this.ownerDocument = self; // 文書の節の文書は自分
    }

    public final NodeType nodeType;
    public final String tag;

    /**
     * 属性の表（id の増減は文書の索引へ届く）。テキスト・コメントの節は共有の空の不変の表を指し、最初に書くときに作る
     * （BX-136②。書き込みは {@link #attrsForWrite()} を通す）。
     */
    Map<String, String> attrs;
    /** 子の並び（要素・文書・断片は {@link ChildList}、文字・コメントの節は共有の空の並び）。外へは読み取り専用で渡す。 */
    final List<HtmlNode> children;
    String text = "";
    HtmlNode parent = null;
    NodeDocument ownerDocument = null;
    boolean isPseudoNode = false;
    /** まれにしか使わない欄（使うときだけ作る。BX-136②）。 */
    NodeRare rare;

    // 番号（NodeNumbering が振る）: 番号の空間上の番号（未だなら -1）と世代・振った空間・明示 id の無い節の鍵（~番号）・子の並びに載っているか・
    // 同じ木の中で移っている最中か（外れても番号を手放さない）。文書から外れた後も、番号・世代・空間は残る（戻れば取り戻す）
    int nodeId = -1;
    int numberGeneration;
    NodeIds ids;
    String derivedKey;
    boolean listed;
    boolean movingInTree;
    /** 親の子の並びの中の位置（載っていなければ -1。{@link ChildList} が保つので前後の兄弟・挿入位置を O(1) で引ける）。 */
    int siblingIndex = -1;
    /** 親の子の並びの中で、この節より前にある数える要素の数（BX-265。読むとき {@link ChildList#elementPosition} が古い所から数え直す）。 */
    int elementIndex;

    // セレクタの足切り（SelectorIndex が保つ）: class の語のハッシュ・タグと id と class の Bloom・自分と子孫の Bloom の和の上位集合
    int[] classHashes;
    long selfBloom;
    long subtreeBloom;

    /** 状態の値の束縛（自分にも子孫にも無ければ null。{@link NodeBinding}）。 */
    NodeBinding binding;

    private static final Map<String, String> NO_ATTRS = Collections.emptyMap();
    private static final List<HtmlNode> NO_CHILDREN = Collections.emptyList();

    // ---- 読む口（BX-221 ①） ----

    /** 親（子の並びに載らない仮想の節の親も含む）。無ければ null。 */
    public final HtmlNode parent() { return parent; }

    /**
     * 節の要素の定義（BX-323C・決定 DM。要素の名前と {@code input} の {@code type} で {@link ElementRegistry} から引く）。文字の節は
     * {@code StandardElements#TEXT}、文書の根は {@code StandardElements#DOCUMENT}、他の節は {@code StandardElements#GENERIC}。
     * 論理の側（既定の操作・フォーム・フォーカス・セレクタ）が読む。箱は作るときに 1 度だけ引いて写す（{@code BoxNode#def}）。
     */
    public final io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition definition() {
        return switch (nodeType) {
            case ELEMENT -> ElementRegistry.of(tag, attrs.get("type"));
            case TEXT -> io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements.TEXT;
            case ROOT -> io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements.DOCUMENT;
            case COMMENT, DOCUMENT_FRAGMENT -> io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements.GENERIC;
        };
    }

    /** 節の要素の役割（{@link #definition} の {@code role}）が {@code role} か。 */
    public final boolean is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole role) {
        return definition().role() == role;
    }

    /** 子の並び（読み取り専用。変える操作は {@code UnsupportedOperationException}）。 */
    public final List<HtmlNode> children() { return children; }

    /** 文字・コメントの節の中身（要素では空か、描画が作る仮想の節が持つ文字）。 */
    public final String text() { return text; }

    /** 節の文書（{@link DocumentLink#bind}。文書自身は自分。親の並びに載らない仮想の節は持たない。DOM の {@code ownerDocument} は {@link #getOwnerDocument}）。 */
    public final NodeDocument nodeDocument() { return ownerDocument; }

    /** 描画が作る疑似要素（{@code ::before} など）の節か。 */
    public final boolean isPseudoNode() { return isPseudoNode; }

    /** 属性 {@code name} の値。無ければ {@code fallback}。 */
    public final String getAttributeOr(String name, String fallback) {
        String v = getAttribute(name);
        return v != null ? v : fallback;
    }

    /** 属性の数。{@link #attributeName}・{@link #attributeValue} と合わせて、表を作らずに順に読む。 */
    public final int attributeCount() { return attrs.size(); }

    /** {@code i} 番目（書いた順）の属性の名前。 */
    public final String attributeName(int i) {
        if (attrs instanceof AttributeMap m) return m.nameAt(i);
        throw new IndexOutOfBoundsException(i);
    }

    /** {@code i} 番目（書いた順）の属性の値。 */
    public final String attributeValue(int i) {
        if (attrs instanceof AttributeMap m) return m.valueAt(i);
        throw new IndexOutOfBoundsException(i);
    }

    /** 属性の写し（書いた順。書き換えても節に効かない）。 */
    public final Map<String, String> attributesCopy() { return new java.util.LinkedHashMap<>(attrs); }

    /** 書き込める属性の表（テキスト・コメントの節はここで初めて作る。共有の空の表へ直接 {@code put} すると例外）。 */
    Map<String, String> attrsForWrite() {
        Map<String, String> a = attrs;
        if (a == NO_ATTRS) attrs = a = new AttributeMap(this);
        return a;
    }

    /** 子の並びを変える口（文字・コメントの節は子を持てない。知らせない構築の口は {@link NodeBuild}）。 */
    final ChildList childList() {
        if (children instanceof ChildList c) return c;
        throw new UnsupportedOperationException("文字・コメントの節は子を持てない: " + nodeType);
    }

    // ---- 木の中の位置・番号と鍵・属性の版 ----


    /** 子の並びを根へ向かって辿った先。仮想の節は自分が根。 */
    HtmlNode treeTop() {
        HtmlNode top = this;
        while (top.parent != null && top.listed) top = top.parent;
        return top;
    }

    /** 親の子の並びの中の位置（O(1)）。子の並びに載っていなければ -1。 */
    public int indexInParent() {
        HtmlNode p = parent;
        if (p == null || !listed) return -1;
        int i = siblingIndex;
        return i >= 0 && i < p.children.size() && p.children.get(i) == this ? i : p.children.indexOf(this);
    }

    /** 兄弟の中の位置の規則で数える要素か（要素で、{@code template} でも疑似要素でもない。{@code :nth-*} の数え方）。 */
    public final boolean countsAsSiblingElement() {
        return nodeType == NodeType.ELEMENT && !"template".equals(tag) && !isPseudoNode;
    }

    /**
     * 親の子の並びの中の、数える要素の中での位置（0 始まり。O(1)）。数える要素でない・並びに載っていないなら -1
     * （{@code fromEnd} なら末尾から数えた 0 始まりの位置）。
     */
    public final int siblingElementPosition(boolean fromEnd) {
        HtmlNode p = parent;
        if (p == null || !listed || !countsAsSiblingElement() || indexInParent() < 0) return -1;
        return ((ChildList) p.children).elementPosition(this, fromEnd);
    }

    /** 番号を持っているか（番号を振らずに調べる）。 */
    public boolean hasNodeId() { return NodeNumbering.numberedIn(this, ids); }

    /** 番号。無ければ（切り離された木でも）ここで木ごと番号を振る。 */
    public int nodeId() { return NodeNumbering.idOf(this); }

    /**
     * 描画項目の整数鍵に使う節の番号。文書に繋がっていない節（描画が作る仮想の節・疑似要素の文字など）は、節ごとに別の木の
     * 空間で同じ番号（1）が振られて鍵が衝突するので 0（文字列の ID から鍵を導く）を返す。
     */
    public int paintHandle() {
        int id = nodeId(); // 番号を振った空間は今の木の根の空間（O(1)。BX-323D: 以前は根まで辿った）
        return ids != null && ids.document ? id : 0;
    }

    /** {@link #nodeId()} を振った番号の空間。 */
    public NodeIds nodeIds() {
        nodeId();
        return ids;
    }

    /** 描画・ネットワークで節を指す鍵: 明示した {@code id} か、番号から導く {@code ~番号}（属性に書き込まない。{@link #getId()} は作者の id だけ）。 */
    public String key() { return NodeNumbering.key(this); }

    /** 静的領域の大きさ（{@link #sealNodeIds} で閉じた番号の数）。木の根に対して呼ぶ。 */
    public int staticNodeCount() {
        nodeId();
        return ids.staticCount();
    }

    /** ネットワーク越しに受け取った番号で、この木の番号を振り直す（{@code idOf} が負を返す節には空いている番号を振る）。 */
    public void restoreNodeIds(ToIntFunction<HtmlNode> idOf, int staticCount) { NodeNumbering.restore(this, idOf, staticCount); }

    /** 文書のパースが終わった。番号を行きがけ順に振り直し、静的領域として閉じる（サーバーとクライアントで鍵が揃う）。 */
    public void sealNodeIds() { NodeNumbering.seal(this); }

    /**
     * {@code style} 属性を解いた宣言の組（CSS の側が置く。解いた字句を持ち、属性の値の文字列と {@code ==} で比べて使う。BX-285）。無ければ null。
     */
    public Object inlineStyle() {
        NodeRare r = rare;
        return r != null ? r.inlineStyle : null;
    }

    public void setInlineStyle(Object parsed) {
        if (parsed == null && rare == null) return;
        rare().inlineStyle = parsed;
    }

    /**
     * 外の部品がこの要素に結んだ値（無ければ null）。要素と同じ寿命で、複製には写さない（3D の窓 {@code <viewport-3d>} の状態と、板の要素が持つ世界への道）。
     */
    public Object attachment() {
        NodeRare r = rare;
        return r != null ? r.attachment : null;
    }

    public void attachment(Object value) { rare().attachment = value; }

    /** まれな欄（無ければ作る）。 */
    NodeRare rare() {
        NodeRare r = rare;
        return r != null ? r : (rare = new NodeRare());
    }

    /** 状態の値の束縛（自分にも子孫にも無ければ null）。 */
    @Nullable public final NodeBinding binding() { return binding; }

    // ---- 種類ごとの節が決める所（要素の層が上書きする） ----

    /** 属性 {@code name} の値を {@code value}（消したなら null）に書いた後の、種類ごとの手入れ。記録と文書への知らせより先に呼ぶ。 */
    protected void attributeWritten(String name, @Nullable String value) { }

    /** 節の文書が {@code document} に決まった（作った後に初めてか、別の文書から移った。どの文書のものでもない複製では null）。 */
    protected void documentEntered(@Nullable NodeDocument document) { }

    /** 中身を子でなく雛形の断片に持つ節（{@code <template>}）か。 */
    public boolean isTemplateElement() { return false; }

    /** 雛形の中身の断片（{@code <template>} でないか、まだ作っていなければ null）。 */
    @Nullable protected HtmlNode templateContent() { return null; }

    /** 中身を置く節（{@code <template>} は中身の断片で、無ければ作る。ほかは自分）。 */
    public HtmlNode contentContainer() { return this; }

    /** 自分と同じ種類・タグ（文字・コメントは中身も）の、子と属性の無い節（複製の始まり）。 */
    protected HtmlNode emptyCopy() { return new HtmlNode(nodeType, tag); }

    // ---- DOM の API（Node・ChildNode・EventTarget） ----

    @Override public short getNodeType() { return nodeType.domType(); }

    @Override public String getNodeName() { return this instanceof Element el ? el.getTagName() : nodeType.domName(tag); }

    @Nullable @Override public Document getOwnerDocument() { return DocumentLink.ownerDocument(this); }

    @Nullable @Override public Node getParentNode() { return parent; }

    @Nullable @Override public Element getParentElement() { return parent instanceof Element el ? el : null; }

    @Override public NodeList getChildNodes() { return new NodeLists.LiveChildNodeList(() -> children); }

    @Nullable @Override public Node getFirstChild() { return children.isEmpty() ? null : children.get(0); }

    @Nullable @Override public Node getLastChild() { return children.isEmpty() ? null : children.get(children.size() - 1); }

    /** 前の兄弟（子の並びが保つ位置から O(1) で引く。並びに載っていなければ null）。 */
    @Nullable @Override public Node getPreviousSibling() {
        int i = indexInParent();
        return i > 0 ? parent.children.get(i - 1) : null;
    }

    /** 次の兄弟（子の並びが保つ位置から O(1) で引く。並びに載っていなければ null）。 */
    @Nullable @Override public Node getNextSibling() {
        int i = indexInParent();
        return i >= 0 && i + 1 < parent.children.size() ? parent.children.get(i + 1) : null;
    }

    @Override public boolean hasChildNodes() { return !children.isEmpty(); }

    @Override public boolean isConnected() { return DocumentLink.isConnected(this); }

    @Nullable @Override public String getTextContent() { return NodeText.textContent(this); }

    @Override public void setTextContent(@Nullable String textContent) { NodeText.setTextContent(this, textContent); }

    /**
     * {@link #setTextContent} と同じ結果の文字にするが、要素の子が空でない Text 1 つだけのときは、その Text の文字を
     * 書き換えるだけにする（Text 節を作り直さない。{@link NodeText#updateTextContent}）。
     */
    public void updateTextContent(@Nullable String textContent) { NodeText.updateTextContent(this, textContent); }

    @Override public Node appendChild(Node node) { return insertBefore(node, null); }

    @Override public Node insertBefore(Node node, @Nullable Node child) { return TreeOps.insertBefore(this, node, child); }

    @Override public Node removeChild(Node child) { return TreeOps.removeChild(this, child); }

    @Override public Node replaceChild(Node node, Node child) { return TreeOps.replaceChild(this, node, child); }

    @Override public boolean contains(@Nullable Node other) { return TreeOps.contains(this, other); }

    @Override public short compareDocumentPosition(Node other) { return TreeOps.compareDocumentPosition(this, other); }

    @Override public Node getRootNode() { return TreeOps.root(this); }

    @Override public HtmlNode cloneNode(boolean deep) { return TreeOps.cloneNode(this, deep); }

    @Override public HtmlNode cloneNode() { return cloneNode(false); }

    public void remove() {
        if (parent != null) parent.removeChild(this);
    }

    /** 利用者の編集が、これからこの節を外す（中の文字の印は、その分だけ縮む。{@code TextMark}）。 */
    public void taken() {
        if (ownerDocument != null) ownerDocument.positions().taken(this);
    }

    /**
     * 子の並びを {@code next}（今の子と、どこにも付いていない節）にする: 残る子は付いたまま順だけが替わり、消えた子だけが外れ、増えた子だけが加わる
     * （一覧の行。{@link TreeOps#arrange}）。
     */
    public void arrangeChildren(List<HtmlNode> next) { TreeOps.arrange(this, next); }

    public void before(Node... nodes) { TreeOps.before(this, nodes); }

    public void after(Node... nodes) { TreeOps.after(this, nodes); }

    public void replaceWith(Node... nodes) { TreeOps.replaceWith(this, nodes); }

    // ---- 属性・クラス・スタイル・検索・innerHTML ----

    public String getId() { return attrs.getOrDefault("id", ""); }

    public void setId(@Nullable String id) { NodeAttributes.setId(this, id); }

    public List<String> getClasses() { return NodeAttributes.classes(this); }

    public boolean hasClass(String className) { return SelectorIndex.hasClass(this, className); }

    public void addClass(String... classNames) { NodeAttributes.addClass(this, classNames); }

    public void removeClass(String... classNames) { NodeAttributes.removeClass(this, classNames); }

    public boolean toggleClass(String className) { return NodeAttributes.toggleClass(this, className); }

    public String getAttribute(String name) {
        String v = attrs.get(name);
        return v != null || name == null ? v : attrs.get(NodeAttributes.lower(name)); // 名前は小文字で持つ（NodeAttributes#lower）
    }

    public void setAttribute(String name, String value) { NodeAttributes.set(this, name, value); }

    public void removeAttribute(String name) { NodeAttributes.remove(this, name); }

    /** 利用者が欄に入れた値を書く（属性の変化としては知らせない。{@link NodeAttributes#enterValue}）。 */
    public void enterValue(String value) { NodeAttributes.enterValue(this, value); }

    public boolean toggleAttribute(String name) { return toggleAttribute(name, !hasAttribute(name)); }

    public boolean toggleAttribute(String name, boolean force) { return NodeAttributes.toggle(this, name, force); }

    public boolean hasAttribute(String name) { return name != null && (attrs.containsKey(name) || attrs.containsKey(NodeAttributes.lower(name))); }

    public boolean hasAttributes() { return !attrs.isEmpty(); }

    public List<String> getAttributeNames() { return new ArrayList<>(attrs.keySet()); }

    public void setStyleProperty(String property, String value) { NodeAttributes.setStyleProperty(this, property, value); }

    /** インライン {@code style} 属性に宣言された値を返す。未宣言なら {@code null}。 */
    public @Nullable String getStyleProperty(String property) { return NodeAttributes.styleProperty(this, property); }

    @Nullable public HtmlNode getElementById(String targetId) { return TreeOps.lookupById(this, targetId, true); }

    /**
     * {@code id} 属性が一致する節を、種類を問わず引く。テキスト・擬似要素・匿名ボックスの節は
     * 描画とネットワークが使う合成 ID（{@code gen_N_txt} など）を持ち、{@link #getElementById} には現れない。
     * ドキュメントに接続していれば索引から引き、切り離された木では部分木を走査する。
     */
    public HtmlNode getNodeById(String targetId) { return TreeOps.lookupById(this, targetId, false); }

    /** この木の、{@code id} 属性が一致する要素の全て（文書順）。文書に接続していなければ null（索引が無い）。 */
    public @Nullable List<HtmlNode> elementsById(String id) { return TreeOps.elementsById(this, id); }

    @Nullable public HtmlNode querySelector(String selector) {
        return NodeQueries.get().querySelector(this, selector);
    }

    public NodeList querySelectorAll(String selector) {
        return new NodeLists.StaticNodeList(NodeQueries.get().querySelectorAll(this, selector));
    }

    public void prependChild(HtmlNode child) {
        if (child == null) return;
        insertBefore(child, getFirstChild());
    }

    @Override public void addEventListener(String type, EventListener listener, AddEventListenerOptions options) {
        if (type != null && !type.isEmpty() && listener != null) rare().listeners().add(this, type, listener, options);
    }

    @Override public void removeEventListener(String type, EventListener listener, EventListenerOptions options) {
        if (rare != null && rare.listeners != null) rare.listeners.remove(type, listener, options);
    }

    /** 頁のコードがイベントを送る入口。クリックなら、押す動作も行う（{@link #scriptedAction}）。 */
    @Override public boolean dispatchEvent(Event event) {
        if (event == null) return false;
        CoreEvent.sentByPage(event);
        EventScope.of(this).tell(this, event, scriptedAction());
        return !event.isDefaultPrevented();
    }

    /** 頁のコードが送ったイベントの既定の動作（要素が決める。要素でない節は、親の要素のもの。無ければ null）。 */
    @Nullable protected EventScope.DefaultAction scriptedAction() { return parent != null ? parent.scriptedAction() : null; }

    @Nullable @Override public ListenerTarget eventParent(Event event) { return parent; }

    @Nullable @Override public String inlineAction(String type) { return attrs instanceof AttributeMap a ? a.inlineAction(type) : null; }

    @Override public List<EventListenerEntry> getEventListenersSnapshot() { return rare == null || rare.listeners == null ? List.of() : rare.listeners.snapshot(); }

    /** 自分か祖先が種類 {@code type} の受け手を持つか（既定動作の無い事象を、受け手が無いときに作らずに済ませる。確保しない）。 */
    public boolean isListenedFor(String type) { return EventScope.listened(this, type); }
}
