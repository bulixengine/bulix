package io.github.bulixengine.api.form;

import io.github.bulixengine.api.html.HTMLElement;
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

    /**
     * 選択の始め（{@code selectionStart}。UTF-16 の単位。選択が無ければキャレットの位置）。まだ触っていない欄では値の末尾。
     * 利用者が選び直しても {@code setSelectionRange} で変えても、欄へ {@code selectionchange}（範囲を選んだときは {@code select} も）が届く。
     * 選択の口の無い種類（{@code text}・{@code search}・{@code url}・{@code tel}・{@code password} のほか）では null。
     */
    @Nullable
    Integer getSelectionStart();

    /**
     * 選択の始めを替える（終わりより後ろなら終わりも合わせる）。
     *
     * @throws io.github.bulixengine.api.dom.DOMException 選択の口の無い種類（{@code InvalidStateError}）
     */
    void setSelectionStart(int start);

    /** 選択の終わり（{@code selectionEnd}）。選択の口の無い種類（{@code text}・{@code search}・{@code url}・{@code tel}・{@code password} のほか）では null。 */
    @Nullable
    Integer getSelectionEnd();

    /**
     * 選択の終わりを替える。
     *
     * @throws io.github.bulixengine.api.dom.DOMException 選択の口の無い種類（{@code InvalidStateError}）
     */
    void setSelectionEnd(int end);

    /** 選択の向き（{@code selectionDirection}。{@code "forward"}・{@code "backward"}・{@code "none"}）。選択の口の無い種類（{@code text}・{@code search}・{@code url}・{@code tel}・{@code password} のほか）では null。 */
    @Nullable
    String getSelectionDirection();

    /**
     * 選択の向きを替える。
     *
     * @throws io.github.bulixengine.api.dom.DOMException 選択の口の無い種類（{@code InvalidStateError}）
     */
    void setSelectionDirection(String direction);

    /** 選択を替える（{@code setSelectionRange}。値の長さを越えた分は収める。向きは {@code "none"}）。フォーカスは動かさない。 */
    void setSelectionRange(int start, int end);

    /** 向きも決めて選択を替える（{@code "forward"}・{@code "backward"}・{@code "none"}）。 */
    void setSelectionRange(int start, int end, String direction);

    /** 今の選択を {@code replacement} に置き換える（{@code setRangeText}。{@code input} は送らない）。 */
    void setRangeText(String replacement);

    /** {@code start}〜{@code end} を {@code replacement} に置き換え、選択は同じ文字に付いたままにする。 */
    void setRangeText(String replacement, int start, int end);

    /**
     * {@code start}〜{@code end} を {@code replacement} に置き換え、選択を {@code selectionMode} のとおりにする
     * （{@code "select"} 入れた文字を選ぶ・{@code "start"} 前へ・{@code "end"} 後ろへ・{@code "preserve"} 保つ）。
     *
     * @throws io.github.bulixengine.api.dom.DOMException {@code start} が {@code end} より後ろ（{@code IndexSizeError}）
     */
    void setRangeText(String replacement, int start, int end, String selectionMode);

    /** 全て選ぶ（{@code select()}）。 */
    void select();
}
