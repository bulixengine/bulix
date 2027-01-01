package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.EventHost;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * 節から見た文書（DOM §4.4 の node document）: 節の木は、変わったことをこの口だけへ知らせる。範囲・観測者・スタイル・画像・フォーカスのどれが聞いているかは
 * 知らない。実装は木の根でもある文書の節 1 つ（{@code document_object} の {@code HtmlDocument}）。
 *
 * <p>「節の文書」（{@link DocumentLink#find}。木から外れても残る）へ知らせるものと、「つながっている文書」（{@link DocumentLink#connected}）へ知らせるものがある。
 * 後の方は、文書の見た目に効く変化だけ。</p>
 */
public interface NodeDocument extends Document, EventHost {

    /** 木の根の節としての自分。 */
    HtmlNode asNode();

    /** この文書で始まる操作の範囲（続きのイベントと既定の動作の、届いてよい所。BX-391）。 */
    EventScope events();

    /** {@code on*} 属性の動作を動かす所（文書がビューに入っていなければ null）。 */
    @Nullable EventScope.InlineRunner inlineRunner();

    /** 文書の外の {@code Window} が種類 {@code type} のリスナーを持つか（配送の経路は Window まで続く。確保しない）。 */
    boolean windowListens(String type);

    // ---- 節の文書へ: 位置・記録・出入り

    /** 生きた範囲と文字の印へ、木と文字の動きを伝える所。 */
    Positions positions();

    /** 変更の記録を積む所（この文書の節に {@code MutationObserver} が付いたことが無ければ null。呼び手は、記録の材料を作る前に確かめる）。 */
    @Nullable Mutations mutations();

    /** まれな欄を持つ節 {@code node} の文書が、この文書になった（付いている観測者を、知らせる相手に加える）。 */
    void entered(HtmlNode node);

    /** 雛形（{@code <template>} の中身）に在った節が、雛形の外へ出たかもしれない（眠っていた画像を読む）。 */
    void leftTemplate();

    // ---- つながっている文書へ: 文書の状態

    /** 属性が変わった。 */
    void attributeChanged(HtmlNode node, String name, @Nullable String oldValue, @Nullable String newValue);

    /** 利用者が欄に値を入れた（属性の表は替わるが、属性の変化としては知らせない）。 */
    void attributeWritten(HtmlNode node, String name, @Nullable String oldValue, @Nullable String newValue);

    /** 子が増減した（子の数に依らず 1 度）。 */
    void childListChanged(HtmlNode parent);

    /** 文字か、属性の無い内容が変わった。 */
    void nodeChanged(HtmlNode node, @Nullable String attributeName);

    /** 部分木 {@code child} が {@code parent} の下に加わった（{@code id} の索引に載せる）。 */
    void added(HtmlNode parent, HtmlNode child);

    /** 前に外した部分木が、同じ番号で戻った。 */
    void returned(HtmlNode subtree);

    /** 部分木 {@code child} が {@code parent} の下から外れた（節のために持つものを、ここで全て外す）。 */
    void removed(HtmlNode parent, HtmlNode child);

    /** 出入りの手入れが済んだ（{@code child} が null なら、残る子の順だけが替わった）。フォームの部品の状態を読み直す。 */
    void settled(HtmlNode parent, @Nullable HtmlNode child);

    // ---- id の索引

    /** 接続中の節の {@code id} が替わった。 */
    void reindexNode(HtmlNode node, @Nullable String oldId, @Nullable String newId);

    /** {@code id} が {@code id} の要素の全て（順は決まらない。変えてよい写し）。 */
    List<HtmlNode> indexedElements(String id);

    /** {@code scope} の部分木にある、{@code id} が {@code id} の最初の節。 */
    @Nullable HtmlNode lookupIndexed(String id, boolean elementOnly, HtmlNode scope);

    /** 生きた位置（DOM の範囲と、編集の文字の印）を直す口。どれも、変わる文書の中の全ての位置に届く。 */
    interface Positions {
        /** {@code parent} の {@code index} から {@code count} 個の子が加わった。 */
        void inserted(HtmlNode parent, int index, int count);

        /** {@code parent} の {@code index} 番目の子 {@code removed} を、これから外す。 */
        void removing(HtmlNode removed, HtmlNode parent, int index);

        /** 子の並びの {@code [from, end)} が、{@code next} の {@code [from, nextEnd)} に替わる。{@code stay} は残る子で、順が替わる。 */
        void arranging(HtmlNode parent, List<HtmlNode> now, int from, int end, List<HtmlNode> next, int nextEnd, Set<HtmlNode> stay);

        /** 文字の節 {@code node} の {@code [from, to)} が {@code s} に替わった（{@code was} は前の全体）。 */
        void replaced(HtmlNode node, String was, int from, int to, String s);

        /** {@code node} が {@code offset} で分かれ、後ろの分の {@code rest} がすぐ後ろに入った。 */
        void split(HtmlNode node, int offset, HtmlNode rest);

        /** 編集が {@code node} の {@code start} から後ろを、{@code to} の {@code at} へ移した。 */
        void moved(HtmlNode node, int start, HtmlNode to, int at);

        /** 編集が {@code node} の文字の全てを、{@code to} の {@code at} から後ろへまとめた。 */
        void joined(HtmlNode node, HtmlNode to, int at);

        /** 利用者の編集が、これから {@code node} の {@code [from, to)} を消す。 */
        void taken(HtmlNode node, int from, int to);

        /** 利用者の編集が、これから部分木 {@code subtree} を外す。 */
        void taken(HtmlNode subtree);

        /** {@code node} が別の文書の節になる。 */
        void left(HtmlNode node);
    }

    /** {@code MutationRecord} を積む口（DOM §4.3.2 queue a mutation record）。 */
    interface Mutations {
        void childList(HtmlNode target, List<? extends Node> added, List<? extends Node> removed, @Nullable Node before, @Nullable Node after);

        void attributes(HtmlNode target, String name, @Nullable String oldValue);

        void characterData(HtmlNode target, @Nullable String oldValue);

        /** {@code child} が {@code parent} の下から外れた（祖先の観測を、外れた部分木へ次の通知まで付ける）。 */
        void detached(HtmlNode parent, HtmlNode child);
    }
}
