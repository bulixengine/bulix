package io.github.bulixengine.host;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * フォーカスのある要素が IME・仮想キーボードへ伝える助言（HTML §6.8 の {@code inputmode}・{@code enterkeyhint}・{@code autocapitalize}・
 * {@code autocorrect}・{@code spellcheck}。BX-361D）。値は {@code HTMLElement} の同名のプロパティと同じ（既知の値に限り、無ければ空）。
 * ホストはこれで入力の種類・Enter キーの表示・大文字化・訂正・綴りの検査を切り替えてよい（エンジンは綴りの検査器を持たない）。
 *
 * @param inputMode      {@code inputmode}（{@code numeric}・{@code email} ほか。既定は空）
 * @param enterKeyHint   {@code enterkeyhint}（{@code send}・{@code search} ほか。既定は空）
 * @param autocapitalize {@code autocapitalize}（{@code none}・{@code sentences}・{@code words}・{@code characters}。既定は空）
 * @param autocorrect    自動の訂正をしてよいか
 * @param spellcheck     綴りを検査してよいか
 */
@ApiStatus.AvailableSince("2.0")
public record TextInputHints(String inputMode, String enterKeyHint, String autocapitalize, boolean autocorrect, boolean spellcheck) {

    /** 助言の無い既定。 */
    public static final TextInputHints DEFAULT = new TextInputHints("", "", "", true, true);

    public TextInputHints {
        Objects.requireNonNull(inputMode, "inputMode");
        Objects.requireNonNull(enterKeyHint, "enterKeyHint");
        Objects.requireNonNull(autocapitalize, "autocapitalize");
    }
}
