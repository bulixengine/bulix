package io.github.bulixengine.spi.element;

import java.util.Map;
import org.jetbrains.annotations.ApiStatus;

/** 画像として描く独自要素の参照先（{@link ElementSpec#image}）。 */
@ApiStatus.AvailableSince("2.0")
@FunctionalInterface
public interface ImageReference {

    /**
     * 要素の画像の参照先。返した文字列をビューの画像の解決（{@code View.Builder#images}）へ渡す。
     *
     * @param attributes 要素の属性（名前は小文字。読み取りだけ）
     * @param src        CSS の {@code content: url()}・{@code src} 属性から決めた既定の参照先（無ければ空文字）
     */
    String resolve(Map<String, String> attributes, String src);
}
