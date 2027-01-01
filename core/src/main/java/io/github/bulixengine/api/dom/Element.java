package io.github.bulixengine.api.dom;

import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.cssom.ScrollIntoViewOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * An interface representing an element in an HTML or XML document.
 *
 * <p>Conforms to WHATWG DOM Standard §4.9 Element, CSSOM View §7 and the ParentNode・ChildNode mixins. {@code style}
 * （{@code ElementCSSInlineStyle}）・{@code dataset}・{@code focus}・{@code blur}（{@code HTMLOrSVGElement}）は HTML・SVG・MathML の全ての要素の型が
 * 含む mixin で、このエンジンの要素は全て {@link io.github.bulixengine.api.html.HTMLElement HTMLElement} なので、照会の結果を絞らずに使えるよう Element に置く（対応表の「Java の表記差」）。
 * {@code offset*} は {@link io.github.bulixengine.api.html.HTMLElement HTMLElement}、フォームと再生の操作は種類ごとの型（{@link io.github.bulixengine.api.form.HTMLInputElement HTMLInputElement}・{@link io.github.bulixengine.api.html.HTMLMediaElement HTMLMediaElement} ほか）。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Element extends Node, ParentNode, ChildNode, NonDocumentTypeChildNode {

    /**
     * {@code tagName}（DOM §4.9）: HTML の要素は ASCII 大文字にした名前（{@code "DIV"}）、{@code svg} の木の中は元の名前。
     */
    String getTagName();

    /** {@code localName}（DOM §4.9）: 要素の局所名（HTML の要素は小文字）。 */
    String getLocalName();

    /**
     * Returns the value of the element's {@code id} attribute.
     */
    String getId();

    /**
     * Sets the value of the element's {@code id} attribute.
     */
    void setId(@Nullable String id);

    /**
     * Returns the value of the element's {@code class} attribute.
     */
    String getClassName();

    /**
     * Sets the value of the element's {@code class} attribute.
     */
    void setClassName(@Nullable String className);

    /**
     * Returns a live {@link DOMTokenList} of the element's class names.
     */
    DOMTokenList getClassList();

    /**
     * Returns the custom data attributes ({@code data-*}) of this element as a live {@code DOMStringMap}
     * (HTML §3.2.6.6): keys drop the {@code data-} prefix and camel-case the rest ({@code data-max-value} is
     * {@code maxValue}); {@code put} and {@code remove} write through to the attributes. {@code put} throws
     * {@link IllegalArgumentException} (the {@code SyntaxError}) for a name with a hyphen before an ASCII lowercase letter.
     */
    Map<String, String> getDataset();

    /**
     * Returns the inline style declaration for this element.
     */
    CSSStyleDeclaration getStyle();

    /**
     * Returns the value of a specified attribute on the element, or {@code null} if it does not exist.
     */
    @Nullable
    String getAttribute(String qualifiedName);

    /**
     * Sets the value of an attribute on the specified element.
     */
    void setAttribute(String qualifiedName, String value);

    /**
     * Removes the specified attribute from the element.
     */
    void removeAttribute(String qualifiedName);

    /**
     * Toggles a boolean attribute on the element.
     */
    boolean toggleAttribute(String qualifiedName);

    /**
     * If force is {@code true}, adds attribute; if {@code false}, removes attribute.
     */
    boolean toggleAttribute(String qualifiedName, boolean force);

    /**
     * Returns {@code true} if the specified attribute exists on the element.
     */
    boolean hasAttribute(String qualifiedName);

    /**
     * Returns {@code true} if the element has any attributes.
     */
    boolean hasAttributes();

    /**
     * Returns the attribute names of the element as a list of strings.
     */
    List<String> getAttributeNames();

    /**
     * Gets the HTML serialization of the element's descendants.
     */
    String getInnerHTML();

    /**
     * Sets the HTML serialization of the element's descendants, replacing all children.
     */
    void setInnerHTML(String html);

    /**
     * Gets the serialized HTML fragment representing the element and its descendants.
     */
    String getOuterHTML();

    /**
     * Replaces the element itself with the parsed result of the given HTML string.
     */
    void setOuterHTML(String html);

    // ----------------------------------------------------
    // Query & Matching (§4.2.6 & Selectors)
    // ----------------------------------------------------

    /**
     * Checks whether the element would be selected by the specified selector string.
     */
    boolean matches(String selectors);

    /**
     * Traverses the element and its parents (heading toward the document root) until it finds a node that matches the specified CSS selector.
     */
    @Nullable
    Element closest(String selectors);

    /**
     * Returns an {@link HTMLCollection} of elements with the given tag name.
     */
    HTMLCollection getElementsByTagName(String qualifiedName);

    /**
     * Returns an {@link HTMLCollection} containing all elements that have all of the specified class names.
     */
    HTMLCollection getElementsByClassName(String classNames);

    // ----------------------------------------------------
    // Focus (§7.5.3)
    // ----------------------------------------------------

    /**
     * Gives focus to the element.
     */
    void focus();

    /**
     * Removes keyboard focus from the current element.
     */
    void blur();

    // ==========================================
    // CSSOM View（レイアウト結果の読み取り・スクロール）
    // ==========================================

    /**
     * border box の矩形（ビューポート左上が原点。CSSOM View §7 {@code getBoundingClientRect}）。自分と祖先の {@code transform} を写した
     * 外接矩形で、祖先のスクロール量も反映する。未反映の変更は読む前に解く。レイアウトされていない（{@code display: none}・未接続）なら全て 0。
     */
    DOMRect getBoundingClientRect();

    /** 要素が生成した矩形の一覧。インラインの折り返しは 1 つの矩形にまとめる。レイアウトされていなければ空。 */
    List<DOMRect> getClientRects();

    /** スクロールバーを除いた padding box の幅（このエンジンはスクロールバーの幅を取らない）。 */
    int getClientWidth();

    int getClientHeight();

    /** 左・上の border の幅。 */
    int getClientLeft();

    int getClientTop();

    /** 中身の全体の幅・高さ（padding box 基準）。 */
    int getScrollWidth();

    int getScrollHeight();

    double getScrollLeft();

    double getScrollTop();

    /** スクロール位置を設定する。範囲外は 0 〜 最大値に丸める。スクロールできない要素では何もしない。 */
    void setScrollLeft(double x);

    void setScrollTop(double y);

    /** {@code scrollTo(x, y)}。 */
    void scrollTo(double x, double y);

    /** {@code scrollBy(x, y)}。 */
    default void scrollBy(double x, double y) {
        scrollTo(getScrollLeft() + x, getScrollTop() + y);
    }

    /** スクロールコンテナの祖先を、この要素の上端が見えるようにスクロールする（{@code block: "start", inline: "nearest"}）。 */
    void scrollIntoView();

    /** 上端（{@code alignToTop}）か下端（{@code block: "end"}）を揃える形。 */
    void scrollIntoView(boolean alignToTop);

    /** 揃え方と動き方を選ぶ形。この要素を動かさない箱（絶対配置の要素の包含ブロックの内側にあるスクロールの箱）は動かない。 */
    void scrollIntoView(ScrollIntoViewOptions options);

    /**
     * Captures the pointer for this element (W3C Pointer Lock 2.0 {@code requestPointerLock}). While captured, the host hides the cursor and
     * mouse events go to this element with a fixed position; read the motion from {@link io.github.bulixengine.api.event.MouseEvent#getMovementX() MouseEvent#getMovementX()} and
     * {@link io.github.bulixengine.api.event.MouseEvent#getMovementY() MouseEvent#getMovementY()}. The document gets {@code pointerlockchange} when the capture starts or ends, or
     * {@code pointerlockerror} when the element is not in a document or the host cannot capture. {@code Escape}, a window that loses focus,
     * removing the element and {@link Document#exitPointerLock()} end the capture. Keys still go to the focused element.
     */
    @ApiStatus.AvailableSince("2.0")
    void requestPointerLock();
}
