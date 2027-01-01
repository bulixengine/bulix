package io.github.bulixengine.core.l2_document.dom.focus_and_activation;

import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * クリックの既定の動作。行うのは {@link EventScope} だけで、文書と的は渡されたものを使う（BX-391）。利用者のクリック（{@link #click}）は、外側の popover も閉じる。
 * 頁のコードが送ったクリック（{@link #scripted}）は閉じない（Chrome と同じ）。ほかの種類のイベントに既定の動作は無く、キーとホイールの動作は入力の口が行う。
 */
public final class StandardDefaultActions {
    private StandardDefaultActions() {}

    /** 頁のコードが送ったイベント（{@code dispatchEvent}・{@code click()}）の既定の動作。 */
    public static void scripted(EventScope scope, HtmlNode target, Event event) {
        if (event.getType().equalsIgnoreCase("click") && !FormRules.insideDisabledControl(target)) activate(scope, target, invoked(scope, target), null);
    }

    /** 利用者のクリックの既定の動作（{@code context} は結果をホストへ伝える口）。 */
    public static EventScope.DefaultAction click(DefaultActionContext context) {
        return (scope, target, event) -> {
            Invoked popover = invoked(scope, target);
            TopLayerOps.lightDismiss(scope, popover != null ? popover.element : null, open -> event.composedPath().contains(open));
            activate(scope, target, popover, context);
        };
    }

    /** 無効な部品かその中が押された: 部品は何もしないが、外側の popover は閉じる。 */
    public static void pressedDisabled(EventScope scope, HtmlNode target) {
        TopLayerOps.lightDismiss(scope, null, open -> open.contains(target));
    }

    /** {@code Esc}: いちばん手前の popover かモーダル dialog を閉じる。閉じるもの（{@code cancel} で断ったものも）があったか。 */
    public static boolean dismissTopmost(EventScope scope) { return TopLayerOps.dismissTopmost(scope); }

    private static void activate(EventScope scope, HtmlNode target, @Nullable Invoked popover, @Nullable DefaultActionContext context) {
        if (popover == null) {
            ClickActivation.run(scope, target, context);
            return;
        }
        switch (popover.action) {
            case "show" -> TopLayerOps.showOrHidePopover(popover.element, true);
            case "hide" -> TopLayerOps.showOrHidePopover(popover.element, false);
            default -> TopLayerOps.togglePopover(popover.element);
        }
    }

    /** ボタンが開閉する popover（HTML §6.12 の {@code popovertarget}）と、{@code popovertargetaction}。 */
    private record Invoked(HtmlNode element, String action) {}

    /** {@code target} か祖先のボタンが開閉する popover（ボタンか popover が文書に無ければ null）。 */
    @Nullable
    private static Invoked invoked(EventScope scope, HtmlNode target) {
        for (HtmlNode cur = target; cur != null; cur = cur.parent()) {
            if (!cur.hasAttribute("popovertarget") || !(cur.is(ElementRole.BUTTON) || cur.is(ElementRole.INPUT))) continue;
            HtmlNode e = scope.shows(cur) ? scope.root().getElementById(cur.getAttribute("popovertarget")) : null;
            return e != null && e.hasAttribute("popover")
                    ? new Invoked(e, cur.getAttributeOr("popovertargetaction", "toggle").toLowerCase(Locale.ROOT)) : null;
        }
        return null;
    }
}
