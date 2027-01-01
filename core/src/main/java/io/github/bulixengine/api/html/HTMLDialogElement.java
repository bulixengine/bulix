package io.github.bulixengine.api.html;

import org.jetbrains.annotations.ApiStatus;

/** {@code <dialog>}（HTML §4.11.4 HTMLDialogElement）。モーダルで開くと Top Layer に載り、外側は不活性になる。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLDialogElement extends HTMLElement {

    /** 開いているか（{@code open} 属性を映す）。 */
    boolean isOpen();

    void setOpen(boolean open);

    /** 閉じたときの戻り値（{@code returnValue}）。 */
    String getReturnValue();

    void setReturnValue(String returnValue);

    /** モードレスで開く（{@code show()}）。 */
    void show();

    /** モーダルで開く（{@code showModal()}）。 */
    void showModal();

    /** 閉じる（{@code close()}）。閉じたら {@code close} を送る。 */
    void close();

    /** 戻り値を決めて閉じる（{@code close(returnValue)}）。 */
    void close(String returnValue);
}
