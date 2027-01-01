package io.github.bulixengine.core.l2_document.dom.focus_and_activation;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.form_controls.ControlState;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormController;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreUIEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * クリックの既定の動作（HTML の activation behavior。BX-390）。的から根へ 1 度だけ上り、最も近い動く要素（部品・ラベル・{@code summary}・リンク）の動作を 1 つ行う。
 *
 * <p>クリックを自分で受ける中身（interactive content: 部品・ラベル・リンク・{@code details} ほか）の上のクリックは、それを囲むラベルと {@code summary} を動かさない。
 * 囲むリンクは動かす。規則は Chrome で測った表（{@code chrome_comparison/activation/chrome-clicks.txt}）と一致させる。</p>
 */
public final class ClickActivation {
    /** 部品へクリックを渡している途中のラベル（互いを指すラベルで回り続けない）。 */
    private static final NodeSlot<Boolean> FORWARDING = NodeSlot.lasting();
    /** {@code click()} の途中の要素（自分への再帰の {@code click()} を止める。HTML §6.4.4 の click in progress flag）。 */
    private static final NodeSlot<Boolean> CLICKING = NodeSlot.lasting();

    private ClickActivation() {}

    /** {@code scope} の中で行う {@code element.click()}（ラベルが部品へ渡すクリックは、ラベルの操作の続き）。 */
    public static void click(EventScope scope, HtmlNode element) {
        if (CLICKING.get(element) != null || element.definition().formControl() && FormRules.isDisabled(element)) return;
        CLICKING.set(element, true);
        try {
            scope.tell(element, new CoreEvent.CoreMouseEvent("click", true, true, 0, 0, 0, 0, 0,
                    false, false, false, false, (short) 0, (short) 0, null), StandardDefaultActions::scripted);
        } finally {
            CLICKING.remove(element);
        }
    }

    /** {@code target} のクリックの動作を {@code scope} の中で行う（{@code ctx} は利用者の操作の口。スクリプトの {@code click()} なら null）。 */
    static void run(EventScope scope, HtmlNode target, @Nullable DefaultActionContext ctx) {
        boolean taken = false; // 的と n の間に、クリックを自分で受ける中身があるか
        for (HtmlNode n = target; n != null; n = n.parent()) {
            if (n.definition().formControl()) {
                if (press(scope, n, ctx)) return;
            } else if (n.is(ElementRole.LABEL)) {
                if (!taken && forward(scope, n, target, ctx)) return;
            } else if (isSummary(n)) {
                if (taken) continue;
                if (n.parent().hasAttribute("open")) n.parent().removeAttribute("open");
                else n.parent().setAttribute("open", "true");
                return;
            } else if (n.is(ElementRole.LINK) && n.hasAttribute("href")) {
                follow(scope, n, ctx);
                return;
            }
            taken |= isInteractive(n);
        }
    }

    /** 部品 {@code control} の押す動作（チェック・送信・リセット。HTML §4.10.5.1・§4.10.6）。動いたか。 */
    private static boolean press(EventScope scope, HtmlNode control, @Nullable DefaultActionContext ctx) {
        ControlKind kind = control.definition().control();
        if (kind == ControlKind.CHECKBOX || kind == ControlKind.RADIO) {
            boolean checked = control.hasAttribute("checked");
            if (checked && kind == ControlKind.RADIO) return true;
            ControlState.capture(control);
            List<HtmlNode> others = kind == ControlKind.RADIO ? FormRules.uncheckOthers(control) : List.of();
            if (checked) control.removeAttribute("checked");
            else control.setAttribute("checked", "true");
            if (ctx != null) { // ホストへは、全て書き終えてから伝える
                for (HtmlNode other : others) ctx.checkedChanged(other, false);
                ctx.checkedChanged(control, !checked);
            }
            // 知らせるのは、文書の中にある部品だけ（HTML §4.10.5.1.15。外した部品は値だけが替わる）
            if (scope.shows(control) && scope.tell(control, new CoreUIEvent("input", true, false, 0))) scope.tell(control, new CoreUIEvent("change", true, false, 0));
            return true;
        }
        boolean submits = FormRules.isSubmitButton(control);
        HtmlNode form = submits || FormRules.isResetButton(control) ? FormRules.formOf(control) : null;
        if (form == null) return false;
        if (submits) FormController.requestSubmit(scope, form, control);
        else FormController.reset(scope, form);
        return true;
    }

    /**
     * ラベルのクリックを、部品のクリックにする（HTML §4.10.4。部品にフォーカスも移す）。部品の中のクリック（渡したクリックが上ってきたものを含む）と、文書から外した
     * ラベルは渡さない（Chrome と同じ）。ラベルの動作があったか。
     */
    private static boolean forward(EventScope scope, HtmlNode label, HtmlNode target, @Nullable DefaultActionContext ctx) {
        HtmlNode control = FormRules.labeledControl(label);
        if (control == null || control.contains(target) || !scope.shows(label)) return false;
        if (FORWARDING.get(label) != null) return true;
        FORWARDING.set(label, true);
        try {
            if (control.definition().formControl() && scope.root() instanceof DocumentContext document) document.setFocusedElement((Element) control, false);
            if (ctx != null) ctx.dispatchClickTo(control); // どちらも、フォーカスの受け手がよその文書へ移した部品には届かない
            else click(scope, control);
        } finally {
            FORWARDING.remove(label);
        }
        return true;
    }

    /** リンク {@code link} をたどる。頁の中のリンク（{@code #id}）は、文書のフラグメント識別子（{@code :target} の規則が読む）も変える。 */
    private static void follow(EventScope scope, HtmlNode link, @Nullable DefaultActionContext ctx) {
        String href = link.getAttribute("href");
        if (href.startsWith("#") && scope.root() instanceof DocumentContext document) document.setTargetFragment(href);
        if (!href.isEmpty() && ctx != null) ctx.navigateTo(href);
    }

    /** {@code details} の最初の {@code summary} か（ほかの {@code summary} は開閉せず、フォーカスも受けない。HTML §4.11.2）。 */
    public static boolean isSummary(HtmlNode node) {
        if (!node.is(ElementRole.SUMMARY) || node.parent() == null || !node.parent().is(ElementRole.DETAILS)) return false;
        for (HtmlNode c : node.parent().children()) if (c.is(ElementRole.SUMMARY)) return c == node;
        return false;
    }

    /** クリックを自分で受ける中身か（interactive content。HTML §3.2.5.2.7）。 */
    private static boolean isInteractive(HtmlNode node) {
        if (node.definition().formControl()) return true;
        return switch (node.definition().role()) {
            case LABEL, DETAILS, IFRAME -> true;
            case IMG -> node.hasAttribute("usemap");
            default -> node.definition().mediaPlayer() && node.hasAttribute("controls");
        };
    }
}
