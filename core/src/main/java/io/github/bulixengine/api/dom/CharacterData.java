package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;

/** 文字を持つ節（DOM Standard §4.10 CharacterData）。{@link Text}・{@link Comment} の上位。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CharacterData extends Node, ChildNode, NonDocumentTypeChildNode {

    /** 文字（{@code data}）。 */
    String getData();

    void setData(String data);

    /** 文字の長さ（UTF-16 の単位。{@code length}）。 */
    int getLength();

    /**
     * {@code offset} から {@code count} 単位の文字（{@code substringData}）。
     *
     * @throws DOMException {@code offset} が長さを超える（{@code IndexSizeError}）
     */
    String substringData(int offset, int count);

    void appendData(String data);

    /** @throws DOMException {@code offset} が長さを超える（{@code IndexSizeError}） */
    void insertData(int offset, String data);

    /** @throws DOMException {@code offset} が長さを超える（{@code IndexSizeError}） */
    void deleteData(int offset, int count);

    /** @throws DOMException {@code offset} が長さを超える（{@code IndexSizeError}） */
    void replaceData(int offset, int count, String data);
}
