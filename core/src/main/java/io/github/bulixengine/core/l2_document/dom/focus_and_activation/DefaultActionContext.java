package io.github.bulixengine.core.l2_document.dom.focus_and_activation;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/** {@link StandardDefaultActions} が既定動作の結果をホスト（Minecraft の画面・単体ビューア）へ伝える口。 */
public interface DefaultActionContext {
    /** クリックで欄のチェックが変わった（{@code checked} 属性はもう書いてある）。 */
    void checkedChanged(HtmlNode node, boolean checked);

    /** 別要素への合成クリックの再帰ディスパッチ。 */
    void dispatchClickTo(HtmlNode target);

    /** a[href] などのナビゲーション実行。 */
    void navigateTo(String href);
}
