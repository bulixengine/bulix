package io.github.bulixengine.spi;

import io.github.bulixengine.spi.element.AttributeBehaviors;
import io.github.bulixengine.spi.element.ElementDefinitions;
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

    /**
     * ビューが終わるときに {@code release} を 1 度動かす（この拡張がビューのために開いた接続・スレッド・購読を放す所）。
     *
     * <ul>
     *   <li>文書を外し、振る舞いを切り離し、描画器と画像を閉じた後、{@code View#close} が戻る前に、閉じるスレッドで動く。</li>
     *   <li>後に頼んだものから順に動く（後に入れた拡張が先）。1 つが投げても残りは動き、例外は {@code View#close} が投げる。</li>
     *   <li>後の拡張の失敗などでビューを作れなかったときも動く。</li>
     *   <li>{@code BulixEngine#newDOMParser} はタグの展開だけを使うので、登録を終えた直後に動く。</li>
     * </ul>
     */
    void onClose(Runnable release);
}
