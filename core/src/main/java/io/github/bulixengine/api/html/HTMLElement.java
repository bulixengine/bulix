package io.github.bulixengine.api.html;

import io.github.bulixengine.api.dom.Element;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * HTML の要素（HTML §3.2.8 HTMLElement と CSSOM View §7.2 の拡張）。このエンジンの要素は全てこの型を実装し、種類の決まった要素
 * （{@code input}・{@code video} ほか）はその型（{@link io.github.bulixengine.api.form.HTMLInputElement HTMLInputElement}・{@link HTMLVideoElement} ほか）を実装する。型は
 * {@code createElement}・HTML の解析・複製・照会のどれで得ても同じ。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLElement extends Element {

    /** 最も近い位置指定（{@code position} が static 以外）の祖先（{@code offsetParent}）。無ければ null。 */
    @Nullable
    Element getOffsetParent();

    /** {@link #getOffsetParent()} の padding edge から border edge までの距離（{@code offsetTop}）。 */
    int getOffsetTop();

    int getOffsetLeft();

    /** border box の幅（{@code offsetWidth}。px を四捨五入）。 */
    int getOffsetWidth();

    int getOffsetHeight();

    // ---- グローバル属性の反映（HTML §3.2.6・§2.6.1。BX-361D） ----

    /** 助言の文（{@code title} 属性を映す。ポインターを留めるとツールチップに出る）。 */
    String getTitle();

    void setTitle(String title);

    /** 言語（{@code lang} 属性を映す。書体の選択・ハイフネーション・{@code :lang()} に効く）。 */
    String getLang();

    void setLang(String lang);

    /** 翻訳してよいか（{@code translate}。祖先から継ぎ、既定は真）。 */
    boolean isTranslate();

    void setTranslate(boolean translate);

    /** 文字の向き（{@code dir}。{@code ltr}・{@code rtl}・{@code auto} に限り、ほかは空）。 */
    String getDir();

    void setDir(String dir);

    /**
     * 隠しているか（{@code hidden}）: 見つけるまで隠す状態なら文字列 {@code "until-found"}、隠していれば {@link Boolean#TRUE}、
     * 無ければ {@link Boolean#FALSE}。
     */
    Object getHidden();

    void setHidden(boolean hidden);

    /** 文字列で書く（{@code "until-found"} はその状態、空は外す、ほかは隠す）。 */
    void setHidden(String hidden);

    /** 不活性にするか（{@code inert} 属性を映す。モーダルの外かどうかは含まない）。 */
    boolean isInert();

    void setInert(boolean inert);

    /** 割り当てたキー（{@code accesskey} 属性を映す）。 */
    String getAccessKey();

    void setAccessKey(String accessKey);

    /** 割り当てたキーの組み合わせ（{@code accessKeyLabel}。例 {@code Alt+S}）。割り当てが無ければ空。 */
    String getAccessKeyLabel();

    /** 読み込みの後にフォーカスするか（{@code autofocus} 属性を映す）。 */
    boolean isAutofocus();

    void setAutofocus(boolean autofocus);

    /** Tab の順（{@code tabindex}。無い・不正なら既定でフォーカスを受ける要素は 0、ほかは -1）。 */
    int getTabIndex();

    void setTabIndex(int tabIndex);

    /** 綴りの検査をしてよいか（{@code spellcheck}。祖先から継ぎ、既定は真。検査器はホストが持つ）。 */
    boolean isSpellcheck();

    void setSpellcheck(boolean spellcheck);

    /** 大文字化の助言（{@code autocapitalize}。{@code none}・{@code sentences}・{@code words}・{@code characters}、既定は空）。 */
    String getAutocapitalize();

    void setAutocapitalize(String autocapitalize);

    /** 自動の訂正をしてよいか（{@code autocorrect}。{@code off} で偽。既定は真）。 */
    boolean isAutocorrect();

    void setAutocorrect(boolean autocorrect);

    /** 入力の種類の助言（{@code inputmode}。仮想キーボードの種類。既知の値に限り、ほかは空）。 */
    String getInputMode();

    void setInputMode(String inputMode);

    /** Enter キーの表示の助言（{@code enterkeyhint}。既知の値に限り、ほかは空）。 */
    String getEnterKeyHint();

    void setEnterKeyHint(String enterKeyHint);

    /** ポップオーバーの種類（{@code popover}。{@code auto}・{@code manual}・{@code hint}、無ければ null）。 */
    @Nullable
    String getPopover();

    void setPopover(@Nullable String popover);

    /** ポップオーバーを開く（{@code showPopover()}）。 */
    void showPopover();

    /** ポップオーバーを閉じる（{@code hidePopover()}）。 */
    void hidePopover();

    /** ポップオーバーを開閉する（{@code togglePopover()}）。戻りは呼んだ後に開いているか。 */
    boolean togglePopover();

    /** {@code force} に開く・閉じる（{@code togglePopover(force)}）。 */
    boolean togglePopover(boolean force);

    /** 暗号の使い捨ての値（{@code nonce}）。 */
    String getNonce();

    void setNonce(String nonce);

    // ---- 編集可能性（HTML §6.6。BX-361E） ----

    /** 編集モード（{@code contentEditable}: {@code "true"} / {@code "false"} / {@code "plaintext-only"} / {@code "inherit"}）。 */
    String getContentEditable();

    /** 編集モードを設定する（不正な値は {@code SyntaxError} の {@link io.github.bulixengine.api.dom.DOMException DOMException}）。 */
    void setContentEditable(String contentEditable);

    /** 継承を含めて編集できる状態か（{@code isContentEditable}）。 */
    boolean isContentEditable();

    // ---- ドラッグ可能性（HTML §6.11.4。BX-361F） ----

    /** ドラッグできるか（{@code draggable}。既定で {@code img} と {@code href} を持つ {@code a} は真）。 */
    boolean isDraggable();

    /** {@code draggable} 属性を {@code "true"} または {@code "false"} に設定する。 */
    void setDraggable(boolean draggable);

    /** 描画に沿った文字列（{@code innerText}）。描かれていなければ {@code textContent}。 */
    String getInnerText();

    /** 中身を、改行を {@code <br>} にした文字で置き換える（{@code innerText = value}）。 */
    void setInnerText(String text);

    /** {@link #getInnerText()} と同じ（{@code outerText}）。 */
    String getOuterText();

    /** 要素そのものを、改行を {@code <br>} にした文字で置き換える（{@code outerText = value}）。 */
    void setOuterText(String text);

    /** 押したことにする（{@code click()}）: 信頼されない {@code click} を送り、既定動作（押す動作）を行う。無効な部品は何もしない。 */
    void click();
}
