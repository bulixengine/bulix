package com.nishiyu.enderframelib.core.dom.node;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/**
 * 知らせない構築の口（解析・複製・バインディング・描画の仮想の節。M5-4 ① で節の欄を隠したときに作った口を、M5-3b で {@link HtmlNode}
 * から役割の型として出した。計画書 §1.4 決定 L）。
 *
 * <p>DOM の操作（{@code appendChild}・{@code setAttribute} ほか）と違い、MutationObserver の記録と文書への変化の知らせを出さない。
 * id 索引・番号・セレクタの索引は子の並び（{@link ChildList}）と属性の表（{@link AttributeMap}）が保つ。呼ぶ所で「知らせない」ことが
 * 型の名前で分かるように、節のメソッドにはしない。</p>
 */
@org.jetbrains.annotations.ApiStatus.Internal
public final class NodeBuild {

    private NodeBuild() {}

    /** {@code child} の親を {@code parent} にして、子の並びの末尾へ足す（前の親の並びからは外さない。外すのは呼ぶ側）。 */
    public static void appendChild(HtmlNode parent, HtmlNode child) {
        child.parent = parent;
        parent.childList().append(child);
    }

    /** {@code child} の親を {@code parent} にして、子の並びの {@code index} へ足す。 */
    public static void insertChild(HtmlNode parent, int index, HtmlNode child) {
        child.parent = parent;
        parent.childList().insert(index, child);
    }

    /** {@code kids} の親を {@code parent} にして、子の並びの末尾へまとめて足す（{@code kids} は足す前に写す）。 */
    public static void appendChildren(HtmlNode parent, Collection<? extends HtmlNode> kids) {
        insertChildren(parent, parent.children.size(), kids);
    }

    /** {@code kids} の親を {@code parent} にして、子の並びの {@code index} へまとめて足す（{@code kids} は足す前に写す）。 */
    public static void insertChildren(HtmlNode parent, int index, Collection<? extends HtmlNode> kids) {
        List<HtmlNode> copy = new ArrayList<>(kids);
        for (HtmlNode k : copy) k.parent = parent;
        parent.childList().insertAll(index, copy);
    }

    /** {@code index} の子を並びから外して返す（子の親は残す。別の親へ移っていなければ外れた扱いにする）。 */
    public static HtmlNode removeChild(HtmlNode parent, int index) {
        return parent.childList().removeAt(index);
    }

    /** {@code child} を並びから外す（載っていなければ false）。子の親は残す。 */
    public static boolean removeChild(HtmlNode parent, HtmlNode child) {
        return parent.children instanceof ChildList c && c.removeNode(child);
    }

    /** {@code filter} に当たる子を並びから外す。 */
    public static boolean removeChildrenIf(HtmlNode parent, Predicate<? super HtmlNode> filter) {
        return parent.children instanceof ChildList c && c.removeWhere(filter);
    }

    /** 子を全て並びから外す。 */
    public static void clearChildren(HtmlNode parent) {
        if (parent.children instanceof ChildList c) c.removeEvery();
    }

    /** 親の並びから外し、親を消す。 */
    public static void unlink(HtmlNode node) {
        HtmlNode p = node.parent;
        if (p != null) removeChild(p, node);
        node.parent = null;
    }

    /** 親を結ぶだけで、親の子の並びには載せない（描画・展開が作る仮想の節と、並びへ載せる前に親を決める経路。null で外す）。 */
    public static void linkParent(HtmlNode node, HtmlNode parent) {
        node.parent = parent;
    }

    /** 文字の中身を書く（DOM の書き換えは {@code HtmlText#setData}・{@code setTextContent}）。 */
    public static void writeText(HtmlNode node, String text) {
        node.text = text;
    }

    /** 属性を書く（id・class の索引は属性の表が保つ）。 */
    public static void putAttribute(HtmlNode node, String name, String value) {
        node.attrsForWrite().put(name, value);
    }

    /** 属性を消す。消した値（無ければ null）。 */
    public static String deleteAttribute(HtmlNode node, String name) {
        return node.attrs.isEmpty() ? null : node.attrs.remove(name);
    }

    /** 作られた文書を結ぶ（親を辿らない欄）。 */
    public static void bindDocument(HtmlNode node, HtmlDocument doc) {
        node.ownerDocument = doc;
    }

    /** 描画が作る疑似要素の節の印を付ける。 */
    public static void markPseudo(HtmlNode node) {
        node.isPseudoNode = true;
    }
}
