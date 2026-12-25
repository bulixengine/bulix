package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.FormData;
import io.github.bulixengine.web.HTMLInputElement;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * form の検証・送信・リセット（HTML §4.10.20.3・§4.10.21・§4.10.22）。どの部品が form のものか・無効か・送信ボタンかは {@link FormRules} に、送る値と
 * 初めの値への戻し方は部品の種類ごとの口（{@link HtmlElementKinds.Control}）に聞く（M6a-13）。
 */
public final class FormController {

    private FormController() {
    }

    /** {@code target}（form なら、その全ての部品）を検証する（{@link #validate(List, Predicate, boolean)}）。 */
    static boolean validate(HtmlElement target, boolean report) {
        EventScope scope = EventScope.of(target);
        return target instanceof HtmlElementKinds.Form form
                ? validate(FormRules.controlsOf(form), c -> scope.owns(c) && FormRules.formOf(c) == form, report)
                : validate(List.of(target), scope::owns, report);
    }

    /**
     * {@code controls} のうち制約を満たさない全てへ {@code invalid} を送る。{@code report} なら、{@code invalid} を止められなかった最初の部品へ
     * フォーカスする。受け手がよそへ移した部品（{@code asked} でなくなったもの）は飛ばす。全て満たすか（検証に加わらない部品は常に満たす）。
     */
    private static boolean validate(List<HtmlElement> controls, Predicate<HtmlElement> asked, boolean report) {
        List<HtmlElement> invalid = new ArrayList<>(), unhandled = new ArrayList<>();
        for (HtmlElement c : controls) if (c.isWillValidate() && !c.getValidity().isValid()) invalid.add(c);
        for (HtmlElement c : invalid) {
            if (!asked.test(c)) continue;
            CoreEvent event = new CoreEvent("invalid", false, true);
            EventScope.of(c).tell(c, event);
            if (!event.isDefaultPrevented()) unhandled.add(c);
        }
        if (report) unhandled.stream().filter(asked).findFirst().ifPresent(HtmlElement::focus);
        return invalid.isEmpty();
    }

    /**
     * {@code submitter}（無ければ null）で送る: 断る（何も始める前）→ 検証 → {@code submit} → 中身を集めて {@code formdata}。文書につながっていない form は送れず、
     * 途中で文書から出たら、そこでやめる（HTML §4.10.21.3 の cannot navigate）。
     *
     * @throws DOMException {@code submitter} が送信ボタンでない（標準の {@code TypeError} の代わりの {@code NotSupportedError}）・この form のものでない
     *                      （{@code NotFoundError}）
     */
    static void requestSubmit(HtmlElement form, @Nullable HtmlElement submitter) {
        if (!(form instanceof HtmlElementKinds.Form f)) return;
        if (submitter != null) {
            if (!FormRules.isSubmitButton(submitter)) throw new DOMException("The submitter is not a submit button.", "NotSupportedError");
            if (FormRules.formOf(submitter) != form) {
                throw new DOMException("The submitter is not associated with this form.", "NotFoundError", DOMException.NOT_FOUND_ERR);
            }
        }
        if (f.submitting || !form.isConnected()) return;
        EventScope scope = EventScope.of(form);
        f.submitting = true;
        try {
            if (!validate(form, true)) return;
            CoreEvent.CoreSubmitEvent submit = new CoreEvent.CoreSubmitEvent(submitter);
            if (scope.send(form, submit) && !submit.isDefaultPrevented()) scope.send(form, new CoreEvent.CoreFormDataEvent(entriesOf(form, submitter)));
        } finally {
            f.submitting = false;
        }
    }

    /**
     * 欄 {@code field} の Enter による送信（HTML §4.10.21.2）: 持ち主の form の最初の送信ボタンを {@code press} で押す（無効なら、押しても何も起きない）。
     * 送信ボタンが無ければ、文字を打つ欄が 1 つまでの form だけを送る。
     */
    public static void submitImplicitly(HtmlNode field, Consumer<HtmlElement> press) {
        HtmlElement form = FormRules.formOf(field);
        if (form == null) return;
        int typed = 0;
        for (HtmlElement c : FormRules.controlsOf(form)) {
            if (FormRules.isSubmitButton(c)) {
                press.accept(c);
                return;
            }
            if (c instanceof HTMLInputElement i && FormRules.isTypedInto(i)) typed++;
        }
        if (typed <= 1) requestSubmit(form, null);
    }

    /**
     * 部品を初めの値に戻す（HTML §4.10.21.5）。知らせるのは {@code reset} だけで、止められたら何もしない。戻すのは、受け手が済んだ時の form の部品で、その間に
     * 頁のコードは動かない（{@code input} と {@code change} は利用者の入力の知らせで、リセットでは送らない。以前は部品ごとに送り、受け手がよそへ移した部品の値も消した）。
     */
    static void reset(HtmlElement form) {
        if (!(form instanceof HtmlElementKinds.Form f) || f.resetting) return;
        f.resetting = true;
        try {
            CoreEvent reset = new CoreEvent("reset", true, true);
            if (!EventScope.of(form).tell(form, reset) || reset.isDefaultPrevented()) return;
            for (HtmlElement c : FormRules.controlsOf(form)) ((HtmlElementKinds.Control) c).resetState();
        } finally {
            f.resetting = false;
        }
    }

    /** 送る中身（entry list。HTML §4.10.22.4）: 無効な部品・{@code datalist} の中・押したのでないボタンのほかを、木の順に。 */
    private static FormData entriesOf(HtmlElement form, @Nullable HtmlElement submitter) {
        FormData data = new FormData();
        for (HtmlElement c : FormRules.controlsOf(form)) {
            if (!FormRules.isDisabled(c) && !FormRules.insideDatalist(c)) ((HtmlElementKinds.Control) c).appendEntries(data, c == submitter);
        }
        return data;
    }
}
