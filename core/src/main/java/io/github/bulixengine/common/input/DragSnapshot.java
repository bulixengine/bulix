package io.github.bulixengine.common.input;

import io.github.bulixengine.core.dom.node.DragDataStore;
import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.core.dom.node.HtmlNode;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/** {@code InputFacts}・{@code ViewInput#drag()} が読むドラッグの今の状態の写しと、効果からカーソル・編集欄の既定を決める規則（ビューの中と外のドラッグが使う）。 */
public record DragSnapshot(boolean active, @Nullable HtmlNode source, List<String> types,
                    String dropEffect, String effectAllowed, CursorShape cursor) {
    static final DragSnapshot NONE = new DragSnapshot(false, null, List.of(), "none", "uninitialized", CursorShape.DEFAULT);

    static String editableDefaultFor(DragDataStore st, boolean fromEditable, boolean ctrlDown) {
        if (fromEditable && !ctrlDown && DragDataStore.isEffectAllowed(st.effectAllowed(), "move")) return "move";
        if (DragDataStore.isEffectAllowed(st.effectAllowed(), "copy")) return "copy";
        if (DragDataStore.isEffectAllowed(st.effectAllowed(), "move")) return "move";
        return "none";
    }

    static CursorShape cursorFor(String dropEffect) {
        if (dropEffect == null) return CursorShape.NO_DROP;
        return switch (dropEffect) {
            case "copy" -> CursorShape.COPY;
            case "link" -> CursorShape.ALIAS;
            case "move" -> CursorShape.MOVE;
            default -> CursorShape.NO_DROP;
        };
    }
}
