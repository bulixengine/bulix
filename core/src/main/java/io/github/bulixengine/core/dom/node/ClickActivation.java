package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.core.dom.element.ControlKind;
import io.github.bulixengine.core.dom.element.ElementRole;
import org.jetbrains.annotations.Nullable;

/**
 * クリックの既定の動作（HTML の activation behavior。M6a-15）。的から根へ 1 度だけ上り、最も近い動く要素（部品・ラベル・{@code summary}・リンク）の動作を 1 つ行う。
 *
 * <p>クリックを自分で受ける中身（interactive content: 部品・ラベル・リンク・{@code details} ほか）の上のクリックは、それを囲むラベルと {@code summary} を動かさない。
 * 囲むリンクは動かす。規則は Chrome で測った表（{@code activation/chrome-clicks.txt}）と一致させる。</p>
 */
public final class ClickActivation {
    private ClickActivation() {}

    /** {@code target} のクリックの動作を行う（{@code ctx} は利用者の操作の口。スクリプトの {@code click()} なら null）。 */
    static void run(HtmlNode target, @Nullable DefaultActionContext ctx) {
        boolean taken = false; // 的と n の間に、クリックを自分で受ける中身があるか
        for (HtmlNode n = target; n != null; n = n.parent) {
            if (n.definition().formControl()) {
                if (n instanceof HtmlElement control && press(control, ctx)) return;
            } else if (n instanceof HtmlElementKinds.Label label) {
                if (!taken && forward(label, target, ctx)) return;
            } else if (isSummary(n)) {
                if (taken) continue;
                if (n.parent.hasAttribute("open")) n.parent.removeAttribute("open");
                else n.parent.setAttribute("open", "true");
                return;
            } else if (n.is(ElementRole.LINK) && n.hasAttribute("href")) {
                follow(n, ctx);
                return;
            }
            taken |= isInteractive(n);
        }
    }

    /** 部品 {@code control} の押す動作（チェック・送信・リセット。HTML §4.10.5.1・§4.10.6）。動いたか。 */
    private static boolean press(HtmlElement control, @Nullable DefaultActionContext ctx) {
        ControlKind kind = control.definition().control();
        if (kind == ControlKind.CHECKBOX || kind == ControlKind.RADIO) {
            boolean checked = control.hasAttribute("checked");
            if (checked && kind == ControlKind.RADIO) return true;
            control.captureFormDefaults();
            if (kind == ControlKind.RADIO) {
                for (HtmlElement other : FormRules.uncheckOthers(control)) if (ctx != null) ctx.checkedChanged(other, false);
            }
            if (checked) control.removeAttribute("checked");
            else control.setAttribute("checked", "true");
            if (ctx != null) ctx.checkedChanged(control, !checked);
            EventScope scope = EventScope.of(control);
            if (scope.tell(control, new CoreUIEvent("input", true, false, 0))) scope.tell(control, new CoreUIEvent("change", true, false, 0));
            return true;
        }
        boolean submits = FormRules.isSubmitButton(control);
        HtmlElement form = submits || FormRules.isResetButton(control) ? FormRules.formOf(control) : null;
        if (form == null) return false;
        if (submits) form.requestSubmit(control);
        else form.reset();
        return true;
    }

    /**
     * ラベルのクリックを、部品のクリックにする（HTML §4.10.4。部品にフォーカスも移す）。部品の中のクリック（渡したクリックが上ってきたものを含む）は渡さない。
     * ラベルの動作があったか。
     */
    private static boolean forward(HtmlElementKinds.Label label, HtmlNode target, @Nullable DefaultActionContext ctx) {
        HtmlElement control = FormRules.labeledControl(label);
        if (control == null || control.contains(target)) return false;
        if (label.forwarding) return true;
        label.forwarding = true;
        try {
            EventScope scope = EventScope.of(label);
            if (control.definition().formControl()) control.focus();
            if (!scope.owns(control)) return true; // フォーカスの受け手が、よその文書へ移した
            if (ctx != null) ctx.dispatchClickTo(control);
            else control.click();
        } finally {
            label.forwarding = false;
        }
        return true;
    }

    /** リンク {@code link} をたどる。頁の中のリンク（{@code #id}）は、文書のフラグメント識別子（{@code :target} の規則が読む）も変える。 */
    private static void follow(HtmlNode link, @Nullable DefaultActionContext ctx) {
        String href = link.getAttribute("href");
        if (href.startsWith("#") && link.getOwnerDocument() instanceof HtmlDocument document) document.setTargetFragment(href);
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
