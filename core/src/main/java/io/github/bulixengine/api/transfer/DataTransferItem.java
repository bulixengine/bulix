package io.github.bulixengine.api.transfer;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** ドラッグデータストアの 1 項目（HTML §6.11.3 Interface DataTransferItem。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface DataTransferItem {

    /** 項目の種別（{@code "string"}・{@code "file"}。無効化された項目は {@code ""}）。 */
    String getKind();

    /** 項目の型（小文字の MIME 型・形式文字列。無効化された項目は {@code ""}）。 */
    String getType();

    /**
     * 文字列項目の値を非同期（マイクロタスク）で {@code callback} へ渡す（{@code getAsString}）。
     * 保護・無効段階やファイル項目、{@code callback == null} では何もしない。
     */
    void getAsString(@Nullable FunctionStringCallback callback);

    /**
     * ファイル項目の {@link File} を返す（{@code getAsFile}）。
     * 保護・無効段階や文字列項目では null。
     */
    @Nullable
    File getAsFile();
}
