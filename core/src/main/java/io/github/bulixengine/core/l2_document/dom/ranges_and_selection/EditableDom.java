package io.github.bulixengine.core.l2_document.dom.ranges_and_selection;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * {@code contenteditable} 属性と編集の根（editing host）の判定（HTML §6.6。BX-361E）。
 *
 * <p>{@code contentEditable} IDL 属性・{@code isContentEditable}・{@code :read-write}・Tab 順・入力の振り分けが
 * 全てこの 1 つの規則を参照する。値は ASCII の大小を無視して照合し、前後の空白は除かない。</p>
 */
public final class EditableDom {
    private EditableDom() {}

    /** 要素自身の {@code contenteditable} 属性の状態。 */
    public enum State {
        INHERIT,
        TRUE,
        PLAINTEXT_ONLY,
        FALSE
    }

    /** 要素自身の {@code contenteditable} 属性の状態（要素でなければ {@link State#INHERIT}）。 */
    public static State ownState(@Nullable HtmlNode node) {
        if (node == null || node.nodeType != NodeType.ELEMENT) return State.INHERIT;
        return parseState(node.getAttribute("contenteditable"));
    }

    /** 属性値（null は属性なし）を {@link State} に写す。不正な値は {@link State#INHERIT}。 */
    public static State parseState(@Nullable String raw) {
        if (raw == null) return State.INHERIT;
        String lower = raw.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "", "true" -> State.TRUE;
            case "plaintext-only" -> State.PLAINTEXT_ONLY;
            case "false" -> State.FALSE;
            default -> State.INHERIT;
        };
    }

    /** {@code HTMLElement#getContentEditable()}: {@code "true"} / {@code "false"} / {@code "plaintext-only"} / {@code "inherit"}。 */
    public static String contentEditable(HtmlNode el) {
        return switch (ownState(el)) {
            case TRUE -> "true";
            case PLAINTEXT_ONLY -> "plaintext-only";
            case FALSE -> "false";
            case INHERIT -> "inherit";
        };
    }

    /** {@code HTMLElement#setContentEditable(String)}: 不正な値は {@code SyntaxError}。 */
    public static void writeContentEditable(HtmlNode el, @Nullable String value) {
        if (value == null) {
            el.removeAttribute("contenteditable");
            return;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        switch (lower) {
            case "inherit" -> el.removeAttribute("contenteditable");
            case "true" -> el.setAttribute("contenteditable", "true");
            case "false" -> el.setAttribute("contenteditable", "false");
            case "plaintext-only" -> el.setAttribute("contenteditable", "plaintext-only");
            default -> throw new DOMException(
                    "The value provided ('" + value + "') is not one of 'true', 'false', 'plaintext-only', or 'inherit'.",
                    "SyntaxError");
        }
    }

    /** 節が編集できる状態か（自身または祖先が {@code true} / {@code plaintext-only} で、間に {@code false} が無い）。 */
    public static boolean isContentEditable(@Nullable HtmlNode node) {
        if (node == null) return false;
        HtmlNode start = node.nodeType == NodeType.ELEMENT ? node : node.parent();
        for (HtmlNode cur = start; cur != null; cur = cur.parent()) {
            State st = ownState(cur);
            if (st == State.TRUE || st == State.PLAINTEXT_ONLY) return true;
            if (st == State.FALSE) return false;
        }
        return false;
    }

    /**
     * 要素が編集の根（editing host）か: 自身の状態が {@code true} / {@code plaintext-only} であり、
     * 親が編集できない（HTML §6.6.1。入れ子の {@code contenteditable="true"} は外側の編集の根の一部）。
     */
    public static boolean isEditingHost(@Nullable HtmlNode node) {
        State st = ownState(node);
        if (st != State.TRUE && st != State.PLAINTEXT_ONLY) return false;
        return !isContentEditable(node.parent());
    }

    /** 節の編集モードが {@code plaintext-only} か（編集の根または最も近い明示指定が {@code plaintext-only}）。 */
    public static boolean isPlaintextOnly(@Nullable HtmlNode node) {
        if (node == null) return false;
        HtmlNode start = node.nodeType == NodeType.ELEMENT ? node : node.parent();
        for (HtmlNode cur = start; cur != null; cur = cur.parent()) {
            State st = ownState(cur);
            if (st == State.PLAINTEXT_ONLY) return true;
            if (st == State.TRUE || st == State.FALSE) return false;
        }
        return false;
    }
}
