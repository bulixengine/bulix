package io.github.bulixengine.api.html;

import io.github.bulixengine.api.cssom.CSSStyleSheet;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@code <style>}（HTML §4.2.6 HTMLStyleElement と CSSOM §6.1.3 の LinkStyle）。中身・属性の変化は次のフレームで当たる。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLStyleElement extends HTMLElement {

    /** 当てる媒体の条件（{@code media} 属性を映す。空はいつも当てる）。 */
    String getMedia();

    void setMedia(String media);

    /** シートを無効にしたか（{@code disabled}。シートの {@link CSSStyleSheet#isDisabled()} と同じ。シートが無ければ偽）。 */
    boolean isDisabled();

    void setDisabled(boolean disabled);

    /** 中身のシート（{@code sheet}。文書に接続していない・CSS でない {@code type} なら null）。 */
    @Nullable
    CSSStyleSheet getSheet();
}
