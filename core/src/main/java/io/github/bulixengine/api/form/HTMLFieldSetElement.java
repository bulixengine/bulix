package io.github.bulixengine.api.form;

import io.github.bulixengine.api.html.HTMLElement;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@code <fieldset>}（HTML §4.10.15 HTMLFieldSetElement。制約の検証 §4.10.20.3 の口を持つ）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLFieldSetElement extends HTMLElement {

    /** 名前（{@code name} 属性を映す）。 */
    String getName();

    void setName(String name);

    /** 無効か（{@code disabled} 属性を映す）。 */
    boolean isDisabled();

    void setDisabled(boolean disabled);

    /** 属する form（{@code form}）。無ければ null。 */
    @Nullable
    HTMLFormElement getForm();

    /** 検証に加わるか（{@code willValidate}）。 */
    boolean isWillValidate();

    /** 制約の状態（{@code validity}）。 */
    ValidityState getValidity();

    /** 満たさないときに見せる文（{@code validationMessage}）。満たせば空。 */
    String getValidationMessage();

    /** 制約を満たすか（{@code checkValidity}）。満たさなければ {@code invalid} を送る。 */
    boolean checkValidity();

    /** {@link #checkValidity} に加え、利用者へ知らせる（{@code reportValidity}）。 */
    boolean reportValidity();

    /** 独自の誤りの文を決める（{@code setCustomValidity}。空で消す）。 */
    void setCustomValidity(String error);
}
