package io.github.bulixengine.internal;

import io.github.bulixengine.inspect.Inspector;
import org.jetbrains.annotations.ApiStatus;

/**
 * {@link Inspector#of} がビューの実装から診断を引く口（起動用の橋。実装のビューが持つ。利用者は使わない）。モジュールの外へ出さない接続用の
 * パッケージ {@code internal} に置く（M6f-7H-4）。
 */
@ApiStatus.Internal
public interface InspectableView {
    Inspector inspector();
}
