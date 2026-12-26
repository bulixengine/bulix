package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.Event;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * 生きている文書が、持ち主のビューに頼む事（M6a-10）: DOM の変更と {@code :target} の変化の知らせ・インラインの属性のアクション・レイアウト結果の問い・
 * 資源の読み口。どれも空の既定を持つ。
 *
 * <p>文書からビューへの道はこれ（{@link HtmlDocument#owner(DocumentOwner)}）と対話状態（{@link HtmlDocument#setInteractionState}）の 2 つだけで、
 * 寿命の終わり（{@link HtmlDocument#endLifetime}）に文書が両方を外す。利用者が前の文書の要素を持ち続けても、ビューの状態には届かない。</p>
 */
public interface DocumentOwner {
    /** ビューに入っていない文書。 */
    DocumentOwner NONE = new DocumentOwner() { };

    /**
     * DOM の操作で文書の中身が変わった。
     *
     * @param node          変わった節（子の並びの変化なら親）
     * @param attributeName 属性の変化ならその名前、子の並び・文字の変化なら null
     */
    default void domChanged(HtmlNode node, @Nullable String attributeName) {
    }

    /**
     * フォーカスのある要素から、フォーカスが離れる（まだ離れていない。{@code focusout} と {@code blur} の前）。その要素で続いていた入力（IME の変換）を終えるので、
     * 頁のコードが動く。
     */
    default void focusLeaves() {
    }

    /** ビューが見えるか（Page Visibility。ビューに入っていない文書は見えない）。 */
    default boolean visible() {
        return false;
    }

    /** {@code :target} の要素が変わった。 */
    default void targetChanged() {
    }

    /**
     * {@code onclick="アクション名"} のような属性ハンドラを動かす。イベントの伝播が終わり、{@code preventDefault} されていなければ、伝播経路の節の
     * {@code on*} 属性のアクション名が順に渡る。アクション名の意味は文書の外（描画やネットワーク）が決めるので、DOM の側は名前と宣言を渡すだけにする。
     */
    default void runInlineAction(HtmlNode node, Event event, String action) {
    }

    /** レイアウト結果の読み口。無ければ CSSOM View は 0 を返す。 */
    @Nullable
    default LayoutQuery layoutQuery() {
        return null;
    }

    /** {@code <link rel=stylesheet>} の中身を読む関数。無ければ {@code <link>} はシートを持たない。 */
    @Nullable
    default Function<String, String> resourceText() {
        return null;
    }
}
