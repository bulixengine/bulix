package io.github.bulixengine.host;

import io.github.bulixengine.platform.window.CursorShape;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 進行中のドラッグ＆ドロップの状態（{@link ViewInput#drag()}。PUBLIC_API_DESIGN の M6f-3F）。
 *
 * @param source        ドラッグ元の要素のハンドル（選択文字ドラッグなどで要素が無い場合は null）
 * @param types         運んでいるデータの形式名（不変。ファイル項目があれば {@code "Files"} を含む）
 * @param dropEffect    現在のドロップ効果（{@code "none"}・{@code "copy"}・{@code "link"}・{@code "move"}）
 * @param effectAllowed ドラッグ元が許可した効果
 * @param cursor        現在のドロップ効果に対応するカーソル形状
 */
@ApiStatus.AvailableSince("2.0")
public record DragState(
        @Nullable ElementHandle source,
        List<String> types,
        String dropEffect,
        String effectAllowed,
        CursorShape cursor) {
    public DragState {
        types = List.copyOf(Objects.requireNonNull(types, "types"));
        Objects.requireNonNull(dropEffect, "dropEffect");
        Objects.requireNonNull(effectAllowed, "effectAllowed");
        Objects.requireNonNull(cursor, "cursor");
    }
}
