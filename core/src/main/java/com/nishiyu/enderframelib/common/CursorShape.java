package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.box.DomValues;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.paint.scene.SceneHit;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

import java.util.Locale;

/**
 * 窓のポインタの形（CSS の {@code cursor} のキーワード。計画書 §3.8 M6c ②）。窓のホストは確定したフレームでポインタの下の箱から決め
 * （{@link StandaloneHost#cursorAt}）、OS の形へ写す（{@link PlatformWindow#cursor}）。画像のカーソル（{@code url(...)}）は読まず、
 * 後ろの予備のキーワードを使う。
 */
public enum CursorShape {
    DEFAULT, NONE, POINTER, TEXT, VERTICAL_TEXT, WAIT, PROGRESS, CROSSHAIR, MOVE, NOT_ALLOWED, NO_DROP, HELP, CONTEXT_MENU,
    CELL, ALIAS, COPY, GRAB, GRABBING, ALL_SCROLL, ZOOM_IN, ZOOM_OUT, EW_RESIZE, NS_RESIZE, NESW_RESIZE, NWSE_RESIZE,
    COL_RESIZE, ROW_RESIZE;

    /**
     * 当たった箱 {@code hit}（null なら何も無い所）の形。{@code auto} は Chrome と同じく、選べる文字・文字を打てる欄の上で
     * {@link #TEXT}、ほかは {@link #DEFAULT}。
     */
    public static CursorShape at(SceneHit hit) {
        if (hit == null || hit.layer() == null) return DEFAULT;
        SceneLayer layer = hit.layer();
        Style st = layer.style != null ? layer.style.typed() : null;
        CursorShape declared = st != null ? parse(st.inheritedPaint.cursor) : null;
        if (declared != null) return declared;
        if (hit.run() != null && hit.text() != null && !hit.text().isBlank()) {
            return st != null && st.visual.userSelect == com.nishiyu.enderframelib.core.css.model.PropertyKeywords.UserSelect.NONE ? DEFAULT : TEXT;
        }
        return editable(layer) ? TEXT : DEFAULT;
    }

    /** {@code cursor} の値の最後のキーワード（{@code url(...)} の後ろの予備）。{@code auto}・読めない値は null。 */
    static CursorShape parse(String css) {
        if (css == null) return null;
        int comma = lastTopLevelComma(css);
        String k = css.substring(comma + 1).trim().toLowerCase(Locale.ROOT);
        return switch (k) {
            case "default" -> DEFAULT;
            case "none" -> NONE;
            case "pointer", "hand" -> POINTER;
            case "text" -> TEXT;
            case "vertical-text" -> VERTICAL_TEXT;
            case "wait" -> WAIT;
            case "progress" -> PROGRESS;
            case "crosshair" -> CROSSHAIR;
            case "move" -> MOVE;
            case "not-allowed" -> NOT_ALLOWED;
            case "no-drop" -> NO_DROP;
            case "help" -> HELP;
            case "context-menu" -> CONTEXT_MENU;
            case "cell" -> CELL;
            case "alias" -> ALIAS;
            case "copy" -> COPY;
            case "grab", "-webkit-grab" -> GRAB;
            case "grabbing", "-webkit-grabbing" -> GRABBING;
            case "all-scroll" -> ALL_SCROLL;
            case "zoom-in", "-webkit-zoom-in" -> ZOOM_IN;
            case "zoom-out", "-webkit-zoom-out" -> ZOOM_OUT;
            case "e-resize", "w-resize", "ew-resize" -> EW_RESIZE;
            case "n-resize", "s-resize", "ns-resize" -> NS_RESIZE;
            case "ne-resize", "sw-resize", "nesw-resize" -> NESW_RESIZE;
            case "nw-resize", "se-resize", "nwse-resize" -> NWSE_RESIZE;
            case "col-resize" -> COL_RESIZE;
            case "row-resize" -> ROW_RESIZE;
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
        if (ce != null && !"false".equalsIgnoreCase(ce.trim())) return true;
        return layer.node != null && ElementTraits.isTextControl(layer.node.tag, v.attr("type"));
    }
}
