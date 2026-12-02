package com.nishiyu.enderframelib.core.dom.node;

import com.nishiyu.enderframelib.core.dom.node.EventDispatcher.EventListenerEntry;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 節の欄とその手入れ（M5-3a で {@link HtmlNode} から出した。継ぐのは {@code HtmlNode} だけ）: 木の形（子の並び・親）・属性の表・
 * まれな欄、番号と鍵（{@link NodeNumbering}）・セレクタの足切り（{@link SelectorIndex}）の欄、つながっている文書への変化の知らせと
 * id 索引・番号の付け外し、属性の版。DOM の API は {@link HtmlNode}。公開の欄（{@code children}・{@code parent} など）を持つので
 * 型も公開にする（欄の数は {@code ClassShapeRatchetTest} が数える）。作れるのはパッケージの中だけ。
 */
@org.jetbrains.annotations.ApiStatus.Internal
public abstract class NodeState {

    public final NodeType nodeType;
    public final String tag;

    /**
     * attrs を真のデータソース（Single Source of Truth）とする。id の増減はドキュメントの索引に反映される。
     * テキスト・コメントの節は子を持てず、属性もほぼ持たない（鍵の {@code id} だけ）ので、共有の空の不変の表を指し、
     * 最初に書くときに作る（A16②: 節ごとに表 2 つ・64 バイトを確保していた）。書き込みは {@link #attrsForWrite()} を通す
     * （共有の空の表へ直接 {@code put} すると {@link UnsupportedOperationException}）。
     *
     * <p>欄（属性の表・子の並び・親・文字・文書・印）はこのパッケージの中だけが触り、外は下の読む口と書く口を通す（M5-4 ①。
     * 表現を替えられるようにするため。欄を公開に戻すと {@code ArchitectureHealthTest#domNodeFieldsStayHidden} が落とす）。</p>
     */
    Map<String, String> attrs;

    /** 書き込める属性の表（テキスト・コメントの節はここで初めて作る）。 */
    Map<String, String> attrsForWrite() {
        Map<String, String> a = attrs;
        if (a == NO_ATTRS) attrs = a = new AttributeMap(self());
        return a;
    }

    private static final Map<String, String> NO_ATTRS = Collections.emptyMap();
    private static final List<HtmlNode> NO_CHILDREN = Collections.emptyList();

    /** {@code on*} イベント属性を 1 つでも持つか（走査時の反復子確保を避けるための O(attrs) 無確保判定）。 */
    public boolean hasEventAttributes() {
        return attrs instanceof AttributeMap map && map.hasEventAttribute();
    }

    /**
     * 子の並び（要素・文書・断片は {@link ChildList}、文字・コメントの節は共有の空の並び）。子の増減は、接続中のドキュメントの
     * id 索引・番号・セレクタの索引に反映される。外へは読み取り専用で渡し（{@link #children()}）、変更は DOM の木の操作か
     * 下の構築の口を通す。
     */
    final List<HtmlNode> children;
    String text = "";
    HtmlNode parent = null;
    HtmlDocument ownerDocument = null;
    boolean isPseudoNode = false;

    // ---- 読む口（M5-4 ①） ----

    /** 親（子の並びに載らない仮想の節の親も含む）。無ければ null。 */
    public final HtmlNode parent() {
        return parent;
    }

    /** 子の並び（読み取り専用。変える操作は {@link UnsupportedOperationException}）。 */
    public final List<HtmlNode> children() {
        return children;
    }

    /** 文字・コメントの節の中身（要素では空か、描画が作る仮想の節が持つ文字）。 */
    public final String text() {
        return text;
    }

    /** 作られた文書（{@code createElement} などで結んだもの。親を辿らない。DOM の {@code ownerDocument} は {@link HtmlNode#getOwnerDocument}）。 */
    public final HtmlDocument ownerDocumentField() {
        return ownerDocument;
    }

    /** 描画が作る疑似要素（{@code ::before} など）の節か。 */
    public final boolean isPseudoNode() {
        return isPseudoNode;
    }

    /** 属性 {@code name} の値。無ければ {@code fallback}。 */
    public final String getAttributeOr(String name, String fallback) {
        String v = attrs.get(name);
        return v != null ? v : fallback;
    }

    /** 属性の数。{@link #attributeName}・{@link #attributeValue} と合わせて、表を作らずに順に読む。 */
    public final int attributeCount() {
        return attrs.size();
    }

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
    public final Map<String, String> attributesCopy() {
        return new java.util.LinkedHashMap<>(attrs);
    }

    // ---- 構築の口（解析・複製・バインディング・描画の仮想の節。M5-4 ①） ----
    // DOM の操作（appendChild・setAttribute ほか）と違い、MutationObserver の記録と文書への変化の知らせを出さない。
    // id 索引・番号・セレクタの索引は子の並びと属性の表が保つ（以前の欄への直接の書き込みと同じ）。

    /** 子の並びを変える（文字・コメントの節は子を持てない）。 */
    final ChildList childList() {
        if (children instanceof ChildList c) return c;
        throw new UnsupportedOperationException("文字・コメントの節は子を持てない: " + nodeType);
    }

    /** {@code child} の親をこの節にして、子の並びの末尾へ足す（前の親の並びからは外さない。外すのは呼ぶ側）。 */
    public final void appendChildQuiet(HtmlNode child) {
        child.parent = self();
        childList().append(child);
    }

    /** {@code child} の親をこの節にして、子の並びの {@code index} へ足す。 */
    public final void insertChildQuiet(int index, HtmlNode child) {
        child.parent = self();
        childList().insert(index, child);
    }

    /** {@code kids} の親をこの節にして、子の並びの末尾へまとめて足す（{@code kids} は足す前に写す）。 */
    public final void appendChildrenQuiet(java.util.Collection<? extends HtmlNode> kids) {
        insertChildrenQuiet(children.size(), kids);
    }

    /** {@code kids} の親をこの節にして、子の並びの {@code index} へまとめて足す（{@code kids} は足す前に写す）。 */
    public final void insertChildrenQuiet(int index, java.util.Collection<? extends HtmlNode> kids) {
        List<HtmlNode> copy = new java.util.ArrayList<>(kids);
        for (HtmlNode k : copy) k.parent = self();
        childList().insertAll(index, copy);
    }

    /** {@code index} の子を並びから外して返す（子の親は残す。別の親へ移っていなければ外れた扱いにする）。 */
    public final HtmlNode removeChildQuiet(int index) {
        return childList().removeAt(index);
    }

    /** {@code child} を並びから外す（載っていなければ false）。子の親は残す。 */
    public final boolean removeChildQuiet(HtmlNode child) {
        return children instanceof ChildList c && c.removeNode(child);
    }

    /** {@code filter} に当たる子を並びから外す。 */
    public final boolean removeChildrenQuietIf(java.util.function.Predicate<? super HtmlNode> filter) {
        return children instanceof ChildList c && c.removeWhere(filter);
    }

    /** 子を全て並びから外す。 */
    public final void clearChildrenQuiet() {
        if (children instanceof ChildList c) c.removeEvery();
    }

    /** 親の並びから外し、親を消す。 */
    public final void detachQuiet() {
        HtmlNode p = parent;
        if (p != null) p.removeChildQuiet(self());
        parent = null;
    }

    /**
     * 親を結ぶだけで、親の子の並びには載せない（描画・展開が作る仮想の節と、並びへ載せる前に親を決める経路。
     * null で外す）。
     */
    public final void setParentQuiet(HtmlNode p) {
        parent = p;
    }

    /** 文字の中身を書く（知らせない。DOM の書き換えは {@code HtmlText#setData}・{@code setTextContent}）。 */
    public final void setTextQuiet(String t) {
        text = t;
    }

    /** 属性を書く（知らせない。id・class の索引は属性の表が保つ）。 */
    public final void putAttributeQuiet(String name, String value) {
        attrsForWrite().put(name, value);
    }

    /** 属性を消す（知らせない）。消した値（無ければ null）。 */
    public final String removeAttributeQuiet(String name) {
        return attrs.isEmpty() ? null : attrs.remove(name);
    }

    /** 作られた文書を結ぶ（親を辿らない欄）。 */
    public final void setOwnerDocumentQuiet(HtmlDocument doc) {
        ownerDocument = doc;
    }

    /** 描画が作る疑似要素の節の印を付ける。 */
    public final void markPseudoNode() {
        isPseudoNode = true;
    }

    /**
     * まれにしか使わない欄（A16②: 節 1 つの大きさを 112 → 80 バイトにするため、使うときだけ作る）。
     * イベントリスナー・木の根の番号の空間・スクロール内容の鍵のキャッシュ・インライン style の解析結果。
     */
    static final class Rare {
        List<EventListenerEntry> eventListeners;
        NodeIds rootIds;
        String scrollContentKeyBase, scrollContentKeyCache;
        Object inlineStyleCache;
    }

    private Rare rare;

    Rare rare() {
        Rare r = rare;
        return r != null ? r : (rare = new Rare());
    }

    /** インライン {@code style} 属性の解析済みキャッシュ（{@link #attrVersion()} に紐づく）。無ければ null。 */
    public Object inlineStyleCache() {
        Rare r = rare;
        return r != null ? r.inlineStyleCache : null;
    }

    public void setInlineStyleCache(Object cache) {
        if (cache == null && rare == null) return;
        rare().inlineStyleCache = cache;
    }

    // ---- 番号（NodeNumbering が振る） ----
    /** 木の番号の空間上の番号。まだ振られていなければ -1。 */
    int nodeId = -1;
    /** {@link #nodeId} を振った番号の空間。 */
    NodeIds ids;
    /** 明示 id の無い節の鍵（{@code ~番号}）。番号を振り直したら捨てる。 */
    String derivedKey;
    /** 子の並びに載っている節か。疑似要素・匿名等の仮想節は親の子の並びに載らず番号を持たない。 */
    boolean listed;
    /** 同じ木の中で移動している最中（外れても番号を手放さない）。 */
    boolean movingInTree;
    /**
     * 親の子の並びの中の位置（載っていなければ -1）。{@link ChildList} が変更のたびに保つので、前後の兄弟・挿入位置を
     * O(1) で引ける（以前は {@code DocumentArena} のオフヒープの兄弟の列に写して二重に持っていた）。
     */
    int siblingIndex = -1;
    /**
     * 親の子の並びの中で、この節より前にある数える要素（{@link #countsAsSiblingElement}）の数（M5-11）。変更の後に読むとき
     * {@link ChildList#elementPosition} が古い所から数え直す（子を順に照合すれば全体で兄弟の数に比例）。{@code :first-child}・
     * {@code :nth-child(An+B)}・{@code :nth-last-child} を兄弟の数に依らず解く。
     */
    int elementIndex;

    // ---- セレクタの足切り（SelectorIndex が保つ） ----
    /** class 属性の語のハッシュ（{@link String#hashCode}。M5-6 で辞書の番号から替えた）。 */
    int[] classHashes;
    /** タグ・id・class の Bloom。 */
    long selfBloom;
    /** 自分と子の並びに載った子孫の {@link #selfBloom} の和の上位集合。 */
    long subtreeBloom;

    /** この節が木の根のときだけ持つ番号の空間（文書は最初の子が付いたとき、断片は鍵を問われたときに作る）。 */
    NodeIds rootIds() {
        Rare r = rare;
        return r != null ? r.rootIds : null;
    }

    NodeIds ensureRootIds() {
        Rare r = rare();
        return r.rootIds != null ? r.rootIds : (r.rootIds = new NodeIds());
    }

    /** イベントリスナーの並び（無ければ {@code create} のときだけ作り、それ以外は null）。 */
    List<EventListenerEntry> eventListeners(boolean create) {
        Rare r = create ? rare() : rare;
        if (r == null) return null;
        if (r.eventListeners == null && create) r.eventListeners = new CopyOnWriteArrayList<>();
        return r.eventListeners;
    }

    NodeState(NodeType type, String tag) {
        this.nodeType = type;
        this.tag = tag != null ? tag : "";
        boolean leaf = type == NodeType.TEXT || type == NodeType.COMMENT;
        this.attrs = leaf ? NO_ATTRS : new AttributeMap(self());
        this.children = leaf ? NO_CHILDREN : new ChildList(self());
    }

    /** 自分（{@code NodeState} を継ぐのは {@link HtmlNode} だけ）。 */
    final HtmlNode self() {
        return (HtmlNode) this;
    }

    /**
     * この節が属する部分木の所有者。祖先へ向かって最初の {@code data-owner} 属性が決め、
     * 無ければ文書の既定、文書に接続していない木は {@link Ownership#CLIENT}。
     */
    public Ownership ownership() {
        for (HtmlNode current = self(); current != null; current = current.parent) {
            Ownership declared = current.attrs != null ? Ownership.parse(current.attrs.get(Ownership.ATTRIBUTE)) : null;
            if (declared != null) return declared;
        }
        HtmlDocument document = findDocument();
        return document != null ? document.getDefaultOwnership() : Ownership.CLIENT;
    }

    HtmlDocument findDocument() {
        if (this instanceof HtmlDocument doc) return doc;
        if (ownerDocument != null) return ownerDocument;
        for (HtmlNode cur = self(); cur != null; cur = cur.parent) {
            if (cur instanceof HtmlDocument doc) return doc;
            if (cur.ownerDocument != null) return cur.ownerDocument;
        }
        return null;
    }

    /**
     * DOM の操作（{@code setAttribute}・{@code appendChild}・{@code textContent} など）で、この節が変わったことを
     * つながっている文書に知らせる。文書は対話状態に汚れの印を付け、持ち主のセッションに再描画を求める。
     * サーバーの変異もクライアントのスクリプトも同じ入口を通るので、どちらから変えても同じ無効化になる。
     *
     * @param attributeName 属性の変化ならその名前、子の並び・文字の変化なら null
     */
    void notifyDomChanged(@Nullable String attributeName) {
        HtmlDocument doc = connectedDocument();
        if (doc != null) doc.nodeChanged(self(), attributeName);
    }

    /** 子の挿入・削除を知らせる。断片の挿入は子の数に依らず 1 回で知らせる（M5-7）。 */
    void notifyChildListChanged() {
        HtmlDocument doc = connectedDocument();
        if (doc != null) doc.childListChanged(self());
    }

    void notifyAttributeChanged(String name, @Nullable String oldValue, @Nullable String newValue) {
        HtmlDocument doc = connectedDocument();
        if (doc != null) doc.attributeChanged(self(), name, oldValue, newValue);
    }

    /** この節が属する木の根が {@link HtmlDocument} ならそれ。切り離された木では null。 */
    HtmlDocument connectedDocument() {
        HtmlNode top = self();
        while (top.parent != null) top = top.parent;
        return top instanceof HtmlDocument doc ? doc : null;
    }

    /** {@code child} の部分木が、この節の子として加わった。接続中なら id 索引に載せ、番号とセレクタの索引を保つ。 */
    void childAttached(HtmlNode child) {
        if (child == null) return;
        child.listed = true;
        HtmlDocument doc = connectedDocument();
        if (doc != null) doc.indexSubtree(child);
        SelectorIndex.attached(self(), child);
        NodeNumbering.attached(self(), child);
    }

    /** {@code child} の部分木が、この節の子から外れた。接続中なら id 索引から外し、番号を返す。 */
    void childDetached(HtmlNode child) {
        if (child == null) return;
        child.listed = false;
        HtmlDocument doc = connectedDocument();
        if (doc != null) doc.unindexSubtree(child);
        NodeNumbering.detached(child);
    }

    /** 子の並びを根へ向かって辿った先。仮想の節は自分が根。 */
    HtmlNode treeTop() {
        HtmlNode top = self();
        while (top.parent != null && top.listed) top = top.parent;
        return top;
    }

    /** 描画が作る仮想の節か（{@code parent} は持つが親の子の並びには載らない節とその子孫）。番号は振らない。 */
    public boolean isVirtualNode() {
        HtmlNode top = parent != null && listed ? treeTop() : self();
        return top.parent != null && !top.listed;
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
     * 親の子の並びの中の、数える要素の中での位置（0 始まり。O(1)）と、親の数える子の数。数える要素でない・並びに載っていないなら -1
     * （{@code fromEnd} なら末尾から数えた 0 始まりの位置）。
     */
    public final int siblingElementPosition(boolean fromEnd) {
        HtmlNode p = parent;
        if (p == null || !listed || !countsAsSiblingElement() || indexInParent() < 0) return -1;
        return ((ChildList) p.children).elementPosition(self(), fromEnd);
    }

    /** 番号を持っているか（番号を振らずに調べる）。 */
    public boolean hasNodeId() {
        return NodeNumbering.numberedIn(self(), ids);
    }

    /** class / id 属性が変わった。セレクタの索引を作り直す。 */
    void identityAttributeChanged() {
        SelectorIndex.identityChanged(self());
    }

    /** 番号。無ければ（切り離された木でも）ここで木ごと番号を振る。 */
    public int nodeId() {
        return NodeNumbering.idOf(self());
    }

    /**
     * 描画項目の整数鍵に使う節の番号。文書に繋がっていない節（描画が作る仮想の節・疑似要素の文字など）は、節ごとに別の木の
     * 空間で同じ番号（1）が振られて鍵が衝突するので 0（文字列の ID から鍵を導く）を返す。
     */
    public int paintHandle() {
        return treeTop() instanceof HtmlDocument ? nodeId() : 0;
    }

    /** {@link #nodeId()} を振った番号の空間。 */
    public NodeIds nodeIds() {
        nodeId();
        return ids;
    }

    /**
     * 描画・ネットワークで節を指す鍵。明示した {@code id} があればそれ、無ければ番号から導く {@code ~番号}。
     * 文字列を属性に書き込まない（{@link #getId()} は作者が書いた id だけを返す）。
     */
    public String key() {
        return NodeNumbering.key(self());
    }

    /** {@link #key()} に {@code "_scrollc"} を付けたスクロール内容ノード用 ID をキャッシュして返す。 */
    public String scrollContentKey() {
        return NodeNumbering.scrollContentKey(self());
    }

    /** 静的領域の大きさ（{@link #sealNodeIds} で閉じた番号の数）。木の根に対して呼ぶ。 */
    public int staticNodeCount() {
        nodeId();
        return ids.staticCount();
    }

    /**
     * ネットワーク越しに受け取った番号で、この木の番号を振り直す（サーバーの鍵とクライアントの鍵を揃える）。
     * {@code idOf} が負を返す節には、空いている番号を新しく振る。
     */
    public void restoreNodeIds(java.util.function.ToIntFunction<HtmlNode> idOf, int staticCount) {
        NodeNumbering.restore(self(), idOf, staticCount);
    }

    /** 文書のパースが終わった。番号を行きがけ順に振り直し、静的領域として閉じる（サーバーとクライアントで鍵が揃う）。 */
    public void sealNodeIds() {
        NodeNumbering.seal(self());
    }

    /** 自分の {@code id} 属性が変わった。接続中なら id 索引を付け替える。 */
    void idAttributeChanged(String oldId, String newId) {
        HtmlDocument doc = connectedDocument();
        if (doc != null && self() != doc) doc.reindexNode(self(), oldId, newId);
    }

    /** 属性の版（自分）と、木の根に置く非スタイル属性の版。 */
    int attrVersion, nonStyleAttrVer;

    /** 数値バインディングの直接書き込み値を持つ節の重ね先（無ければ null）。 */
    private InlineStyleOverlay inlineOverlay;

    /** 数値バインディングの直接書き込み値の重ね先（無ければ null）。 */
    public final InlineStyleOverlay inlineOverlay() {
        return inlineOverlay;
    }

    /** 直接書き込み値の重ね先を結ぶ（null で外す）。 */
    public final void setInlineOverlay(InlineStyleOverlay overlay) {
        inlineOverlay = overlay;
    }

    /** 直接書き込み値が変わった。属性は変わらないが、属性に依存する算出結果の使い回しは捨てさせる。 */
    public void touchInlineOverlay() {
        attrVersion++;
        this.treeTop().nonStyleAttrVer++;
    }

    /** 属性を書き換えるたびに増える版番号（属性に依存する算出結果の使い回しの目印）。 */
    public int attrVersion() {
        return attrVersion;
    }
}
