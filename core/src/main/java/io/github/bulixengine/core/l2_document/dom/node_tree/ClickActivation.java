package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreUIEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * クリックの既定の動作（HTML の activation behavior。BX-390）。的から根へ 1 度だけ上り、最も近い動く要素（部品・ラベル・{@code summary}・リンク）の動作を 1 つ行う。
 *
 * <p>クリックを自分で受ける中身（interactive content: 部品・ラベル・リンク・{@code details} ほか）の上のクリックは、それを囲むラベルと {@code summary} を動かさない。
 * 囲むリンクは動かす。規則は Chrome で測った表（{@code activation/chrome-clicks.txt}）と一致させる。</p>
 */
public final class ClickActivation {
    private ClickActivation() {}

    /** {@code target} のクリックの動作を {@code scope} の中で行う（{@code ctx} は利用者の操作の口。スクリプトの {@code click()} なら null）。 */
    static void run(EventScope scope, HtmlNode target, @Nullable DefaultActionContext ctx) {
        boolean taken = false; // 的と n の間に、クリックを自分で受ける中身があるか
        for (HtmlNode n = target; n != null; n = n.parent) {
            if (n.definition().formControl()) {
                if (n instanceof HtmlElement control && press(scope, control, ctx)) return;
            } else if (n instanceof HtmlElementKinds.Label label) {
                if (!taken && forward(scope, label, target, ctx)) return;
            } else if (isSummary(n)) {
                if (taken) continue;
                if (n.parent.hasAttribute("open")) n.parent.removeAttribute("open");
                else n.parent.setAttribute("open", "true");
                return;
            } else if (n.is(ElementRole.LINK) && n.hasAttribute("href")) {
                follow(scope, n, ctx);
                return;
            }
            taken |= isInteractive(n);
        }
    }

    /** 部品 {@code control} の押す動作（チェック・送信・リセット。HTML §4.10.5.1・§4.10.6）。動いたか。 */
    private static boolean press(EventScope scope, HtmlElement control, @Nullable DefaultActionContext ctx) {
        ControlKind kind = control.definition().control();
        if (kind == ControlKind.CHECKBOX || kind == ControlKind.RADIO) {
            boolean checked = control.hasAttribute("checked");
            if (checked && kind == ControlKind.RADIO) return true;
            control.captureFormDefaults();
            List<HtmlElement> others = kind == ControlKind.RADIO ? FormRules.uncheckOthers(control) : List.of();
            if (checked) control.removeAttribute("checked");
            else control.setAttribute("checked", "true");
            if (ctx != null) { // ホストへは、全て書き終えてから伝える
                for (HtmlElement other : others) ctx.checkedChanged(other, false);
                ctx.checkedChanged(control, !checked);
            }
            // 知らせるのは、文書の中にある部品だけ（HTML §4.10.5.1.15。外した部品は値だけが替わる）
            if (scope.shows(control) && scope.tell(control, new CoreUIEvent("input", true, false, 0))) scope.tell(control, new CoreUIEvent("change", true, false, 0));
            return true;
        }
        boolean submits = FormRules.isSubmitButton(control);
        HtmlElement form = submits || FormRules.isResetButton(control) ? FormRules.formOf(control) : null;
        if (form == null) return false;
        if (submits) FormController.requestSubmit(scope, form, control);
        else FormController.reset(scope, form);
        return true;
    }

    /**
     * ラベルのクリックを、部品のクリックにする（HTML §4.10.4。部品にフォーカスも移す）。部品の中のクリック（渡したクリックが上ってきたものを含む）と、文書から外した
     * ラベルは渡さない（Chrome と同じ）。ラベルの動作があったか。
     */
    private static boolean forward(EventScope scope, HtmlElementKinds.Label label, HtmlNode target, @Nullable DefaultActionContext ctx) {
        HtmlElement control = FormRules.labeledControl(label);
        if (control == null || control.contains(target) || !scope.shows(label)) return false;
        if (label.forwarding) return true;
        label.forwarding = true;
        try {
            if (control.definition().formControl() && scope.root() instanceof HtmlDocument document) document.setFocusedElement(control, false);
            if (ctx != null) ctx.dispatchClickTo(control); // どちらも、フォーカスの受け手がよその文書へ移した部品には届かない
            else control.click(scope);
        } finally {
            label.forwarding = false;
        }
        return true;
    }

    /** リンク {@code link} をたどる。頁の中のリンク（{@code #id}）は、文書のフラグメント識別子（{@code :target} の規則が読む）も変える。 */
    private static void follow(EventScope scope, HtmlNode link, @Nullable DefaultActionContext ctx) {
        String href = link.getAttribute("href");
        if (href.startsWith("#") && scope.root() instanceof HtmlDocument document) document.setTargetFragment(href);
        if (!href.isEmpty() && ctx != null) ctx.navigateTo(href);
    }

    /** {@code details} の最初の {@code summary} か（ほかの {@code summary} は開閉せず、フォーカスも受けない。HTML §4.11.2）。 */
    public static boolean isSummary(HtmlNode node) {
        if (!node.is(ElementRole.SUMMARY) || node.parent == null || !node.parent.is(ElementRole.DETAILS)) return false;
        for (HtmlNode c : node.parent.children) if (c.is(ElementRole.SUMMARY)) return c == node;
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
