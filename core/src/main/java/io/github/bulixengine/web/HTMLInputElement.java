package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@code <input>}（HTML §4.10.5 HTMLInputElement。制約の検証 §4.10.20.3 の口を持つ）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLInputElement extends HTMLElement {

    /** 名前（{@code name} 属性を映す）。 */
    String getName();

    void setName(String name);

    /** 無効か（{@code disabled} 属性を映す）。 */
    boolean isDisabled();

    void setDisabled(boolean disabled);

    /** 値（{@code value}）。このエンジンは編集した値を {@code value} 属性に書くので、属性と同じ値（対応表の「Java の表記差」）。 */
    String getValue();

    void setValue(String value);

    /** 種類（{@code type}。小文字にした属性。無い・知らない値は {@code "text"}）。 */
    String getType();

    void setType(String type);

    /** 選んだか（{@code checked}。{@code checked} 属性を映す）。 */
    boolean isChecked();

    void setChecked(boolean checked);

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
