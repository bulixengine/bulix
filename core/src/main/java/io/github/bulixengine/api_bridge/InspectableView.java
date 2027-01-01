package io.github.bulixengine.api_bridge;

import io.github.bulixengine.api.devtools.Inspector;
import org.jetbrains.annotations.ApiStatus;

/**
 * {@link Inspector#of} がビューの実装から診断を引く口（起動用の橋。実装のビューが持つ。利用者は使わない）。モジュールの外へ出さない接続用の
 * パッケージ {@code api_bridge} に置く（BX-367D）。
 */
@ApiStatus.Internal
public interface InspectableView {
    Inspector inspector();
}
