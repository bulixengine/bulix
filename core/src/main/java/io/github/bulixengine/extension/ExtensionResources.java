package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/**
 * 独自の URL のスキームの資源を解決する口（{@link ExtensionContext#resources}）。{@code <img src="item:diamond">}・CSS の {@code url(item:…)}・
 * Markdown の {@code ![](item:…)}・{@link ElementSpec#image} の参照先が同じ口を通る。
 */
@ApiStatus.AvailableSince("2.0")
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
}
