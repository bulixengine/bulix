package io.github.bulixengine.core.l2_document.dom.node_tree;

import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 知らせない構築の口（解析・複製・バインディング・描画の仮想の節。BX-221 ① で節の欄を隠したときに作った口を、BX-164B で {@link HtmlNode}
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

    // マークアップの字句。{{…}} を含めば、状態の値の束縛の雛形として節が覚える（NodeBinding）

    /** マークアップの文字 {@code data} の節。 */
    public static HtmlText text(String data) {
        HtmlText t = new HtmlText(data);
        NodeBinding.written(t, null, data);
        return t;
    }

    /** マークアップの属性を書く（id・class の索引は属性の表が保つ）。 */
    public static void putAttribute(HtmlNode node, String name, String value) {
        node.attrsForWrite().put(name, value);
        NodeBinding.written(node, name, value);
    }

    /** マークアップの文字の節に続きを足す（DOM の書き換えは {@code HtmlText#appendData}）。 */
    public static void appendText(HtmlNode node, String more) {
        node.text += more;
        NodeBinding.extended(node, null, more);
    }

    /** マークアップの属性の値の末尾に足す。 */
    public static void appendAttribute(HtmlNode node, String name, String more) {
        node.attrsForWrite().put(name, node.attrs.getOrDefault(name, "") + more);
        NodeBinding.extended(node, name, more);
    }

    /**
     * 生きている文書へ解析器が DOM の API で書いた字句を覚える（{@code document.write} のように、スクリプトの後の解析）: 属性 {@code name} の値、
     * {@code name} が null なら文字の節の末尾に足した分。
     */
    public static void wroteLive(HtmlNode node, String name, String text) {
        if (name != null) NodeBinding.written(node, name, text);
        else NodeBinding.extended(node, null, text);
    }

    /** 一覧の行の雛形 {@code template} の写し（値を写した後の字句も、書かれた字句へ戻す）。 */
    public static HtmlNode row(HtmlNode template) {
        return TreeOps.cloneForRow(template);
    }

    /** 属性を消す。消した値（無ければ null）。 */
    public static String deleteAttribute(HtmlNode node, String name) {
        return node.attrs.isEmpty() ? null : node.attrs.remove(name);
    }

    /** 部分木の節の文書を {@code doc} にする（木に載せずに）。 */
    public static void bindDocument(HtmlNode node, NodeDocument doc) {
        DocumentLink.bind(node, doc);
    }

    /** {@code content} を、文書 {@code doc}（無ければ null）の雛形の中身にする。中の画像は、雛形の外へ出るまで読まない（BX-397）。 */
    public static void markTemplate(HtmlNode content, @Nullable NodeDocument doc) {
        if (doc != null) DocumentLink.bind(content, doc);
        content.rare().template = true;
    }

    /** 文字かコメントの節 {@code node} の {@code [from, to)} だけを持つ、新しい節。 */
    public static HtmlNode partOf(HtmlNode node, int from, int to) {
        HtmlNode part = node.cloneNode(false);
        part.text = node.text.substring(from, to);
        return part;
    }

    /** 描画が作る疑似要素の節の印を付ける。 */
    public static void markPseudo(HtmlNode node) {
        node.isPseudoNode = true;
    }
}
