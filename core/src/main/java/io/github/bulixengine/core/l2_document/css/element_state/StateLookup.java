package io.github.bulixengine.core.l2_document.css.element_state;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * 任意の DOM ノードに対する現在の {@link ElementState} を返す関数。
 */
@FunctionalInterface
public interface StateLookup {
    ElementState stateOf(HtmlNode node);

    /** {@code node} をコンテナとして見たときの種類・寸法・カスタムプロパティ。算出スタイルが無ければ null。 */
    default ContainerBox containerOf(HtmlNode node) {
        return null;
    }

    /**
     * {@code from} から祖先へたどって、最初の（寸法の問い合わせに答えられる）コンテナ。
     * {@code cqw} などのコンテナ単位の基準になる。無ければ {@link ContainerBox#NONE_SIZE}。
     */
    default ContainerBox nearestSizeContainer(HtmlNode from) {
        for (HtmlNode cur = from; cur != null; cur = cur.parent()) {
            ContainerBox box = containerOf(cur);
            if (box != null && box.isSizeContainer()) return box;
        }
        return ContainerBox.NONE_SIZE;
    }

    /**
     * {@code :scope} の指す節（DOM §4.2.6 の scoping root）。{@code querySelector}・{@code matches}・{@code closest} では問いを始めた節、規則の照合では
     * null（文書の根の要素）。
     */
    default HtmlNode scopingRoot() {
        return null;
    }

    /**
     * 兄弟を対象にする {@code :has()} の、1 回のスタイル計算の間だけの作業域（BX-334）。箱の木の組み立ての中だけ値を返し、それ以外（単発の照合・
     * {@code querySelector} など）は null（作業域なしで照合する）。
     */
    default SiblingHasScan siblingHasScan() {
        return null;
    }
}
