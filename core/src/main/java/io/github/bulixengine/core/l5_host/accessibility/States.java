package io.github.bulixengine.core.l5_host.accessibility;

import io.github.bulixengine.api.accessibility.AccessibilityNode.Live;
import io.github.bulixengine.api.accessibility.AccessibilityNode.Toggle;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import org.jetbrains.annotations.Nullable;

/**
 * 節の状態（BX-222A）。持たない状態は null・0・NaN。
 *
 * @param flags 真偽の状態のビット
 */
record States(int flags, @Nullable Toggle checked, @Nullable Toggle pressed, @Nullable Boolean selected, @Nullable Boolean expanded, int level,
              ControlValues.Range range, @Nullable AccessibilityRole popup, @Nullable Live live, String roleDescription) {
    static final int DISABLED = 1, REQUIRED = 1 << 1, INVALID = 1 << 2, READ_ONLY = 1 << 3, FOCUSABLE = 1 << 4, FOCUSED = 1 << 5, MULTILINE = 1 << 6,
            MULTISELECTABLE = 1 << 7, MODAL = 1 << 8, BUSY = 1 << 9, PASSWORD = 1 << 11;
    /** 変わったら、変わった所だけでなく全体を読む知らせ（{@code aria-atomic}）。公開の節には出さない。 */
    static final int ATOMIC = 1 << 10;

    /** 状態の無い節（文字ほか）。 */
    static final States NONE = new States(0, null, null, null, null, 0, ControlValues.Range.NONE, null, null, "");

    boolean has(int flag) {
        return (flags & flag) != 0;
    }
}
