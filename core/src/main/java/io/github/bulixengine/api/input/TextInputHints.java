package io.github.bulixengine.api.input;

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
 * @param password       値を伏せる欄（{@code <input type="password">}）か。真なら、ホストは IME と予測を切り、打った文字を覚えさせない（{@code autocorrect} と
 *                       {@code spellcheck} は偽になる。エンジンの窓は IME を外す。BX-410）
 */
@ApiStatus.AvailableSince("2.0")
public record TextInputHints(String inputMode, String enterKeyHint, String autocapitalize, boolean autocorrect, boolean spellcheck,
        boolean password) {

    /** 助言の無い既定。 */
    public static final TextInputHints DEFAULT = new TextInputHints("", "", "", true, true, false);

    public TextInputHints {
        Objects.requireNonNull(inputMode, "inputMode");
        Objects.requireNonNull(enterKeyHint, "enterKeyHint");
        Objects.requireNonNull(autocapitalize, "autocapitalize");
    }

    /** 値を伏せない欄の助言。 */
    public TextInputHints(String inputMode, String enterKeyHint, String autocapitalize, boolean autocorrect, boolean spellcheck) {
        this(inputMode, enterKeyHint, autocapitalize, autocorrect, spellcheck, false);
    }
}
