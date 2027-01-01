package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;

/** 文字の節（DOM Standard §4.11 Text）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Text extends CharacterData {

    /**
     * {@code offset} で 2 つの節に分け、後ろの節を返す（{@code splitText}）。両方とも兄弟として木に残る。
     *
     * @throws DOMException {@code offset} が長さを超える（{@code IndexSizeError}）
     */
    Text splitText(int offset);

    /** 隣り合う文字の節の文字を連ねたもの（{@code wholeText}）。 */
    String getWholeText();
}
