package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/**
 * {@link Extension#install} が登録に使う口。{@code install} が戻った後に使うと {@link IllegalStateException}。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ExtensionContext {

    /** 独自要素の定義（{@code define("game-avatar")…register()}）。 */
    ElementDefinitions elements();

    /** {@code data-*} 属性に結ぶ要素の振る舞い。 */
    AttributeBehaviors behaviors();

    /** 利用者の層（user origin）に置く既定の CSS。 */
    ExtensionStyles styles();

    /** ビューの利用者と振る舞いへ渡すホストの値（{@code view.extensions().require(type)} で引く）。 */
    ExtensionServices services();

    /** 独自の URL のスキームの資源（{@code item:…} の画像ほか）の解決。 */
    @ApiStatus.AvailableSince("2.0")
    ExtensionResources resources();
}
