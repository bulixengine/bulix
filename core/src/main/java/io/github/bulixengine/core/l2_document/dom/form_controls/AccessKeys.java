package io.github.bulixengine.core.l2_document.dom.form_controls;

import io.github.bulixengine.api.event.KeyboardEvent;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * {@code accesskey}（HTML §6.7.2。BX-361D）: 要素に割り当てたキーを修飾キー（Alt）と押すと、その要素を押す（押す動作の無い要素はフォーカスする）。
 * 割り当てるキーは属性の値を ASCII の空白で分けた最初の 1 文字の値。同じキーの要素が複数あれば木の順で最初の要素（Chrome と同じ）。
 * 信頼されたキーの押下だけが効く（入力の口 {@code InputRouter} が {@code keydown} の後に引く。{@code dispatchEvent} で送った合成の
 * {@code keydown} では動かない）。状態は持たない（押すたびに木を辿る。キーの押下 1 回の費用で、フレームには載らない）。
 */
public final class AccessKeys {
    private AccessKeys() {}

    /** {@code accessKeyLabel} に書く修飾キーの名前。 */
    public static final String MODIFIER_LABEL = "Alt";

    /** 要素に割り当てたキー（小文字にした符号位置）。割り当てが無ければ -1。 */
    public static int assignedKey(HtmlNode el) {
        String v = el.getAttribute("accesskey");
        if (v == null) return -1;
        for (String token : v.trim().split("[ \\t\\n\\f\\r]+")) {
            if (!token.isEmpty() && token.codePointCount(0, token.length()) == 1) return Character.toLowerCase(token.codePointAt(0));
        }
        return -1;
    }

    /** キーの押下 {@code ke} が accesskey の組み合わせなら、押したキー（小文字の符号位置）。違えば -1。 */
    public static int pressedKey(KeyboardEvent ke) {
        if (!ke.isAltKey() || ke.isCtrlKey() || ke.isMetaKey()) return -1;
        String key = ke.getKey();
        if (key != null && key.codePointCount(0, key.length()) == 1) return Character.toLowerCase(key.codePointAt(0));
        String code = ke.getCode();
        if (code != null && code.length() == 4 && code.startsWith("Key")) return Character.toLowerCase(code.charAt(3));
        if (code != null && code.length() == 6 && code.startsWith("Digit")) return code.charAt(5);
        return -1;
    }

    /** {@code root} の木で、キー {@code key} を割り当てた最初の使える要素（隠した・無効・不活性の要素と、その中は除く）。 */
    @Nullable
    public static HtmlNode find(HtmlNode root, int key) {
        if (root.hasAttribute("hidden") || root.hasAttribute("inert")) return null;
        if (root.nodeType == NodeType.ELEMENT && assignedKey(root) == key && !FormRules.isDisabled(root)) return root;
        for (HtmlNode child : root.children()) {
            HtmlNode hit = find(child, key);
            if (hit != null) return hit;
        }
        return null;
    }

    /** 押す動作（クリックの既定動作）を持つ要素か: ボタン・リンク・文字の欄でない入力・summary・label。 */
    public static boolean hasActivationBehavior(HtmlNode el) {
        if (el.is(ElementRole.BUTTON) || el.is(ElementRole.SUMMARY) || el.is(ElementRole.LABEL)) return true;
        if (el.is(ElementRole.INPUT)) {
            String type = el.getAttribute("type");
            String t = type == null ? "text" : type.toLowerCase(Locale.ROOT);
            return switch (t) {
                case "checkbox", "radio", "submit", "reset", "button", "image", "file", "color" -> true;
                default -> false;
            };
        }
        return (el.tag.equals("a") || el.tag.equals("area")) && el.hasAttribute("href");
    }
}
