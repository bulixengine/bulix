package io.github.bulixengine.api.transfer;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@link DataTransfer#getItems()} の一覧（HTML §6.11.3 Interface DataTransferItemList。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface DataTransferItemList extends Iterable<DataTransferItem> {

    /** 項目数（{@code length}。切断時は 0）。 */
    int getLength();

    /** {@code index} 番目の項目（範囲外は null）。 */
    @Nullable
    DataTransferItem item(int index);

    /**
     * 文字列項目を追加する（{@code add(data, type)}）。読み書き段階以外では null。
     * 同じ正規化済み {@code type} の文字列項目が既にあれば {@code NotSupportedError} の {@link io.github.bulixengine.api.dom.DOMException DOMException}。
     */
    @Nullable
    DataTransferItem add(String data, String type);

    /** ファイル項目を追加する（{@code add(file)}）。読み書き段階以外や null では null。 */
    @Nullable
    DataTransferItem add(File data);

    /**
     * {@code index} 番目の項目を削除して無効化する（{@code remove(index)}）。
     * 読み書き段階以外では {@code InvalidStateError} の {@link io.github.bulixengine.api.dom.DOMException DOMException}。
     */
    void remove(int index);

    /** すべての項目（ファイル項目を含む）を削除して無効化する（{@code clear()}）。読み書き段階のみ有効。 */
    void clear();
}
