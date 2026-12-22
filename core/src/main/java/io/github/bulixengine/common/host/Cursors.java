package io.github.bulixengine.common.host;

import io.github.bulixengine.core.box.DomValues;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.paint.scene.SceneHit;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.platform.window.CursorShape;

import java.util.Locale;

/**
 * 当たった箱のポインタの形（{@link CursorShape}。M6c ②）を CSS の {@code cursor} と箱の種類から決める（M6f-7A で装置の契約の
 * 列挙から分けた。{@link StandaloneHost#cursorAt} が使う）。
 */
final class Cursors {
    private Cursors() {}

    /**
     * 当たった箱 {@code hit}（null なら何も無い所）の形。{@code auto} は Chrome と同じく、選べる文字・文字を打てる欄の上で
     * {@link CursorShape#TEXT}、ほかは {@link CursorShape#DEFAULT}。
     */
    static CursorShape at(SceneHit hit) {
        if (hit == null || hit.layer() == null) return CursorShape.DEFAULT;
        SceneLayer layer = hit.layer();
        Style st = layer.style != null ? layer.style.typed() : null;
        CursorShape declared = st != null ? parse(st.inheritedPaint.cursor) : null;
        if (declared != null) return declared;
        if (hit.run() != null && hit.text() != null && !hit.text().isBlank()) {
            return st != null && st.visual.userSelect == io.github.bulixengine.core.css.model.PropertyKeywords.UserSelect.NONE ? CursorShape.DEFAULT : CursorShape.TEXT;
        }
        return editable(layer) ? CursorShape.TEXT : CursorShape.DEFAULT;
    }

    /** {@code cursor} の値の最後のキーワード（{@code url(...)} の後ろの予備）。{@code auto}・読めない値は null。 */
    static CursorShape parse(String css) {
        if (css == null) return null;
        int comma = lastTopLevelComma(css);
        String k = css.substring(comma + 1).trim().toLowerCase(Locale.ROOT);
        return switch (k) {
            case "default" -> CursorShape.DEFAULT;
            case "none" -> CursorShape.NONE;
            case "pointer", "hand" -> CursorShape.POINTER;
            case "text" -> CursorShape.TEXT;
            case "vertical-text" -> CursorShape.VERTICAL_TEXT;
            case "wait" -> CursorShape.WAIT;
            case "progress" -> CursorShape.PROGRESS;
            case "crosshair" -> CursorShape.CROSSHAIR;
            case "move" -> CursorShape.MOVE;
            case "not-allowed" -> CursorShape.NOT_ALLOWED;
            case "no-drop" -> CursorShape.NO_DROP;
            case "help" -> CursorShape.HELP;
            case "context-menu" -> CursorShape.CONTEXT_MENU;
            case "cell" -> CursorShape.CELL;
            case "alias" -> CursorShape.ALIAS;
            case "copy" -> CursorShape.COPY;
            case "grab", "-webkit-grab" -> CursorShape.GRAB;
            case "grabbing", "-webkit-grabbing" -> CursorShape.GRABBING;
            case "all-scroll" -> CursorShape.ALL_SCROLL;
            case "zoom-in", "-webkit-zoom-in" -> CursorShape.ZOOM_IN;
            case "zoom-out", "-webkit-zoom-out" -> CursorShape.ZOOM_OUT;
            case "e-resize", "w-resize", "ew-resize" -> CursorShape.EW_RESIZE;
            case "n-resize", "s-resize", "ns-resize" -> CursorShape.NS_RESIZE;
            case "ne-resize", "sw-resize", "nesw-resize" -> CursorShape.NESW_RESIZE;
            case "nw-resize", "se-resize", "nwse-resize" -> CursorShape.NWSE_RESIZE;
            case "col-resize" -> CursorShape.COL_RESIZE;
            case "row-resize" -> CursorShape.ROW_RESIZE;
            default -> null;
        };
    }

    /** 括弧と引用符の外にある最後のカンマの位置（無ければ -1）。 */
    private static int lastTopLevelComma(String css) {
        int depth = 0, last = -1;
        char quote = 0;
        for (int i = 0; i < css.length(); i++) {
            char c = css.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth = Math.max(0, depth - 1);
            } else if (c == ',' && depth == 0) {
                last = i;
            }
        }
        return last;
    }

    /** 文字を打てる欄（{@code textarea}・文字の {@code input}・{@code contenteditable}）か。属性は箱の写し（{@link DomValues}）から読む。 */
    private static boolean editable(SceneLayer layer) {
        DomValues v = layer.values();
        String ce = v.attr("contenteditable");
        if (ce != null) {
            String lower = ce.toLowerCase(Locale.ROOT);
            if (lower.isEmpty() || lower.equals("true") || lower.equals("plaintext-only")) return true;
            if (lower.equals("false")) return false;
        }
        return layer.node != null && layer.def.textEntry();
    }
}
