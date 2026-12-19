package io.github.bulixengine.inspect;

import org.jetbrains.annotations.ApiStatus;

/** {@link Inspector#of} がビューの実装から診断を引く口（起動用の橋。実装のビューが持つ。利用者は使わない）。 */
@ApiStatus.Internal
public interface InspectableView {
    Inspector inspector();
}
