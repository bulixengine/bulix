package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** ドラッグ＆ドロップのイベント（HTML §6.11.3 Interface DragEvent。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface DragEvent extends MouseEvent {

    /** このイベントに紐付く {@link DataTransfer}（合成イベントで省略された場合は null）。 */
    @Nullable
    DataTransfer getDataTransfer();
}
