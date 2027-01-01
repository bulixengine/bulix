package io.github.bulixengine.api.html;

import io.github.bulixengine.api.cssom.CSSStyleSheet;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@code <link>}（HTML §4.2.4 HTMLLinkElement と CSSOM §6.1.3 の LinkStyle）。{@code rel=stylesheet} の中身はビューの資源の解決で読む。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLLinkElement extends HTMLElement {

    /** 参照先（{@code href} 属性を映す）。 */
    String getHref();

    void setHref(String href);

    /** 関係（{@code rel} 属性を映す）。 */
    String getRel();

    void setRel(String rel);

    /** 当てる媒体の条件（{@code media} 属性を映す）。 */
    String getMedia();

    void setMedia(String media);

    /** 無効か（{@code disabled} 属性を映す。無効な {@code rel=stylesheet} は当てない）。 */
    boolean isDisabled();

    void setDisabled(boolean disabled);

    /** 読めたシート（{@code sheet}。{@code rel=stylesheet} でない・読めない・接続していなければ null）。 */
    @Nullable
    CSSStyleSheet getSheet();
}
