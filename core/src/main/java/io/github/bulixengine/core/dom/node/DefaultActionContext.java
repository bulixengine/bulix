package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.core.dom.node.HtmlNode;

/** {@link StandardDefaultActions} が既定動作の結果をホスト（Minecraft の画面・単体ビューア）へ伝える口。 */
public interface DefaultActionContext {
    /** クリックで欄のチェックが変わった（{@code checked} 属性はもう書いてある）。 */
    void checkedChanged(HtmlNode node, boolean checked);

    /** 別要素への合成クリックの再帰ディスパッチ。 */
    void dispatchClickTo(HtmlNode target);

    /** a[href] などのナビゲーション実行。 */
    void navigateTo(String href);

    /** フォームのアクション実行 (onsubmit, onreset 等)。 */
    void executeFormAction(HtmlNode form, String eventType);

    /** フォーカス移動。 */
    default void setFocus(HtmlNode node) {}

    /** ホイールスクロール。 */
    default void scroll(double deltaX, double deltaY) {}
}
