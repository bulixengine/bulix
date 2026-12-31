package io.github.bulixengine.core.l2_document.box_tree.box_types;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

/**
 * ポップオーバーの暗黙のアンカーの入力の写し（Engine v3 BX-179。CSS Anchor Positioning 1 §2.4 の implicit anchor element）。
 * 呼び出し元の {@code popovertarget}（{@link #invokes}）と、ポップオーバー自身の {@code id}（{@link #id}）。属性はスタイルに現れないので
 * 入力側が写し（{@code BoxNode#popover}）、レイアウトは生きた DOM を読まない（属性だけの変化も箱の作り直しとして届く）。
 * {@link #popover} は {@code popover} 属性を持つか（Top Layer に入れる要素。{@code ::backdrop} を持てる。BX-278）。
 */
public record PopoverLink(String invokes, String id, boolean popover) {

    /** 呼び出し元かポップオーバーなら写し、どちらでもなければ null。 */
    public static PopoverLink of(HtmlNode n) {
        if (n.nodeType != NodeType.ELEMENT) return null;
        String target = n.getAttribute("popovertarget");
        boolean popover = n.hasAttribute("popover");
        if (target == null && !popover) return null;
        String id = popover ? n.getAttribute("id") : null;
        return new PopoverLink(target == null ? null : target.trim(), id == null ? null : id.trim(), popover);
    }
}
