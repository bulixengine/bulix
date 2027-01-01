package io.github.bulixengine.api.transfer;

import io.github.bulixengine.api.dom.Element;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/** ドラッグ＆ドロップで運ぶデータと効果（HTML §6.11.3 Interface DataTransfer。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface DataTransfer {

    /** 現在のドロップ効果（{@code "none"}・{@code "copy"}・{@code "link"}・{@code "move"}）。 */
    String getDropEffect();

    /** ドロップ効果を設定する（上記 4 値以外への代入は無視）。 */
    void setDropEffect(String dropEffect);

    /** 許可されたドロップ効果（{@code "none"}・{@code "copy"}・{@code "copyLink"}・{@code "copyMove"}・{@code "link"}・{@code "linkMove"}・{@code "move"}・{@code "all"}・{@code "uninitialized"}）。 */
    String getEffectAllowed();

    /** 許可されたドロップ効果を設定する（読み書き段階かつ {@code "uninitialized"} 以外の既知値のみ有効）。 */
    void setEffectAllowed(String effectAllowed);

    /** 項目の生きた一覧（{@code [SameObject]} {@code items}）。 */
    DataTransferItemList getItems();

    /** ドラッグ像の要素とポインターからの相対位置を設定する（読み書き段階のみ有効）。 */
    void setDragImage(Element image, int x, int y);

    /** 含まれる形式名の不変一覧（{@code types}。ファイル項目があれば末尾に {@code "Files"}）。 */
    List<String> getTypes();

    /** 指定形式の文字列データを返す（保護・切断段階や未登録時は {@code ""}。{@code "url"} はコメント行を除いた最初の非空行）。 */
    String getData(String format);

    /** 指定形式の文字列データを設定する（読み書き段階のみ有効）。 */
    void setData(String format, String data);

    /** すべての文字列項目を削除する（ファイル項目は残す。読み書き段階のみ有効）。 */
    void clearData();

    /** 指定形式の文字列項目を削除する（読み書き段階のみ有効）。 */
    void clearData(String format);

    /** ファイル項目の生きた一覧（{@code [SameObject]} {@code files}。保護・切断段階では長さ 0）。 */
    FileList getFiles();
}
