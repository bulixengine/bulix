package io.github.bulixengine.api.form;

import io.github.bulixengine.api.html.HTMLElement;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@code <form>}（HTML §4.10.3 HTMLFormElement）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLFormElement extends HTMLElement {

    /** 持ち主がこの form である部品（{@code form} 属性で外から入るものも）が全て制約を満たすか（{@code checkValidity}）。満たさない部品へ {@code invalid} を送る。 */
    boolean checkValidity();

    /** {@link #checkValidity} に加え、最初の満たさない部品を利用者へ知らせる（{@code reportValidity}）。 */
    boolean reportValidity();

    /** 送信を頼む（{@code requestSubmit()}。検証と {@code submit} イベントを経る）。文書につながっていない form と、この form の送信の途中では、何もしない。 */
    void requestSubmit();

    /**
     * {@code submitter} の送信ボタンで送信を頼む（{@code requestSubmit(submitter)}）。
     *
     * @throws io.github.bulixengine.api.dom.DOMException 送信ボタンでない（{@code TypeError} の代わりの {@code NotSupportedError}）・この form のボタンでない（{@code NotFoundError}）
     */
    void requestSubmit(@Nullable HTMLElement submitter);

    /** 持ち主がこの form である部品を初めの値に戻す（{@code reset}。{@code select} は {@code selected} 属性の選択へ）。送るのは {@code reset} だけで、止めれば戻さない。その途中では、何もしない。 */
    void reset();
}
