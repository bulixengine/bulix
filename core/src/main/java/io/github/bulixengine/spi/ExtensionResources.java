package io.github.bulixengine.spi;

import io.github.bulixengine.spi.font.HostFont;
import io.github.bulixengine.spi.image.ImageSource;
import org.jetbrains.annotations.ApiStatus;

/**
 * 独自の URL のスキームの資源と、字形をホストが描く書体を解決する口（{@link ExtensionContext#resources}）。{@code <img src="item:diamond">}・
 * CSS の {@code url(item:…)}・Markdown の {@code ![](item:…)}・{@link io.github.bulixengine.spi.element.ElementSpec#image ElementSpec#image} の参照先が同じ口を通る。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ExtensionResources {

    /**
     * スキーム {@code scheme}（{@code item} なら {@code item:…}。大文字と小文字は区別しない）の画像を {@code source} で引く。そのスキームの
     * URL はこの口だけが答える（{@code null} を返したら画像は無い。エンジンの既定の読み方〈クラスパス・ローカルのファイル・HTTP〉へは回さない）。
     * 登録の無いスキームの URL は、どの拡張にも、ファイルにもネットワークにも届かない。
     *
     * @throws IllegalArgumentException スキームの名前が URL のスキームの形でない（英字で始まり英数字と {@code + - .}）か、エンジンが読む
     *                                  標準のスキーム（{@code http}・{@code https}・{@code data}・{@code file}・{@code classpath} ほか）
     * @throws IllegalStateException    同じスキームを他の拡張（またはこの拡張）が登録した
     */
    void register(String scheme, ImageSource source);

    /**
     * 字形をホストが描く書体（{@link HostFont}）を {@code font-family} の名前で引く口を足す（BX-365F）。エンジンは要素の {@code font-family}
     * の並びを前から見て、総称でない名前ごとに、ビューの {@code @font-face} に無ければこの口に聞き（小文字・引用符なしの名前。null なら
     * 無い）、それも無ければシステムとビューの書体を探す。最初に見つかったものを使う。口は拡張を入れた順に聞き、最初に答えたものを使う。
     * 答えは名前ごとに覚え、{@code view.invalidate().fonts()} で忘れる。
     */
    @ApiStatus.AvailableSince("2.0")
    void fonts(java.util.function.Function<String, ? extends HostFont> byFamily);
}
