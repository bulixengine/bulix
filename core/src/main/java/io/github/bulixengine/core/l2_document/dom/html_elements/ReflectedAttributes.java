package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.RenderedText;
import org.jetbrains.annotations.Nullable;

/**
 * グローバル属性の反映（HTML §3.2.6・§2.6.1。BX-361D）を {@link HtmlElement} に足す役割の型。規則は {@link GlobalAttributes} にあり、
 * ここは公開の口 {@link HTMLElement} のプロパティから規則への 1 行の委譲だけを持つ（要素の本体のクラスの行数を役割で分ける。計画書 §1.4 決定 L）。
 */
public interface ReflectedAttributes extends HTMLElement {

    private HtmlElement self() {
        return (HtmlElement) this;
    }

    @Override default String getTitle() { return GlobalAttributes.string(self(), "title"); }

    @Override default void setTitle(String title) { GlobalAttributes.setString(self(), "title", title); }

    @Override default String getLang() { return GlobalAttributes.string(self(), "lang"); }

    @Override default void setLang(String lang) { GlobalAttributes.setString(self(), "lang", lang); }

    @Override default boolean isTranslate() { return GlobalAttributes.translate(self()); }

    @Override default void setTranslate(boolean on) { GlobalAttributes.setTranslate(self(), on); }

    @Override default String getDir() { return GlobalAttributes.dir(self()); }

    @Override default void setDir(String dir) { GlobalAttributes.setString(self(), "dir", dir); }

    @Override default Object getHidden() { return GlobalAttributes.hidden(self()); }

    @Override default void setHidden(boolean hidden) { GlobalAttributes.setBoolean(self(), "hidden", hidden); }

    @Override default void setHidden(String hidden) { GlobalAttributes.setHidden(self(), hidden); }

    @Override default boolean isInert() { return self().hasAttribute("inert"); }

    @Override default void setInert(boolean inert) { GlobalAttributes.setBoolean(self(), "inert", inert); }

    @Override default String getAccessKey() { return GlobalAttributes.string(self(), "accesskey"); }

    @Override default void setAccessKey(String key) { GlobalAttributes.setString(self(), "accesskey", key); }

    @Override default String getAccessKeyLabel() { return GlobalAttributes.accessKeyLabel(self()); }

    @Override default boolean isAutofocus() { return self().hasAttribute("autofocus"); }

    @Override default void setAutofocus(boolean on) { GlobalAttributes.setBoolean(self(), "autofocus", on); }

    @Override default int getTabIndex() { return GlobalAttributes.tabIndex(self()); }

    @Override default void setTabIndex(int tabIndex) { self().setAttribute("tabindex", Integer.toString(tabIndex)); }

    @Override default boolean isSpellcheck() { return GlobalAttributes.spellcheck(self()); }

    @Override default void setSpellcheck(boolean on) { GlobalAttributes.setSpellcheck(self(), on); }

    @Override default String getAutocapitalize() { return GlobalAttributes.autocapitalize(self()); }

    @Override default void setAutocapitalize(String value) { GlobalAttributes.setString(self(), "autocapitalize", value); }

    @Override default boolean isAutocorrect() { return GlobalAttributes.autocorrect(self()); }

    @Override default void setAutocorrect(boolean on) { GlobalAttributes.setAutocorrect(self(), on); }

    @Override default String getInputMode() { return GlobalAttributes.limitedToKnown(self(), "inputmode", GlobalAttributes.INPUT_MODES); }

    @Override default void setInputMode(String mode) { GlobalAttributes.setString(self(), "inputmode", mode); }

    @Override default String getEnterKeyHint() { return GlobalAttributes.limitedToKnown(self(), "enterkeyhint", GlobalAttributes.ENTER_KEY_HINTS); }

    @Override default void setEnterKeyHint(String hint) { GlobalAttributes.setString(self(), "enterkeyhint", hint); }

    @Nullable @Override default String getPopover() { return GlobalAttributes.popover(self()); }

    @Override default void setPopover(@Nullable String popover) { GlobalAttributes.setPopover(self(), popover); }

    @Override default String getNonce() { return GlobalAttributes.string(self(), "nonce"); }

    @Override default void setNonce(String nonce) { GlobalAttributes.setString(self(), "nonce", nonce); }

    @Override default String getContentEditable() { return EditableDom.contentEditable(self()); }

    @Override default void setContentEditable(String value) { EditableDom.writeContentEditable(self(), value); }

    @Override default boolean isContentEditable() { return EditableDom.isContentEditable(self()); }

    @Override default boolean isDraggable() { return GlobalAttributes.draggable(self()); }

    @Override default void setDraggable(boolean on) { GlobalAttributes.setDraggable(self(), on); }

    @Override default String getInnerText() { return RenderedText.innerText(self()); }

    @Override default void setInnerText(String text) { RenderedText.replaceInner(self(), text); }

    @Override default String getOuterText() { return RenderedText.innerText(self()); }

    @Override default void setOuterText(String text) { RenderedText.replaceOuter(self(), text); }
}
