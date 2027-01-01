package io.github.bulixengine.api.transfer;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@link File} の順序付き一覧（File API §5 Interface FileList。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface FileList extends Iterable<File> {

    /** 件数（{@code length}）。 */
    int getLength();

    /** {@code index} 番目の {@link File}（範囲外は null）。 */
    @Nullable
    File item(int index);
}
