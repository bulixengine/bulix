package io.github.bulixengine.core.l5_host.user_input.drag_and_drop;

import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/** {@code InputFacts}・{@code ViewInput#drag()} が読むドラッグの今の状態の写しと、効果に合うカーソル。 */
public record DragSnapshot(boolean active, @Nullable HtmlNode source, List<String> types,
                    String dropEffect, String effectAllowed, CursorShape cursor) {
    static final DragSnapshot NONE = new DragSnapshot(false, null, List.of(), "none", "uninitialized", CursorShape.DEFAULT);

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
