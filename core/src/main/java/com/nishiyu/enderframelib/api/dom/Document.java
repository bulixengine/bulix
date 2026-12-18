package com.nishiyu.enderframelib.api.dom;

import com.nishiyu.enderframelib.api.dom.DOMNodes.DocumentFragment;
import com.nishiyu.enderframelib.api.dom.DOMNodes.Text;
import com.nishiyu.enderframelib.api.dom.DOMNodes.Comment;
import com.nishiyu.enderframelib.api.dom.DOMCollections.NodeList;
import com.nishiyu.enderframelib.api.dom.DOMCollections.HTMLCollection;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * An interface representing any web page loaded in the browser and serving as an entry point into the page's content.
 *
 * <p>Conforms to WHATWG DOM Standard §4.5 Document.</p>
 */
@ApiStatus.AvailableSince("1.0")
public interface Document extends Node {

    /**
     * Returns the {@link Element} that is the root element of the document (typically {@code <html>}).
     */
    @Nullable
    Element getDocumentElement();

    /**
     * Returns the {@link Element} that is the {@code <body>} or {@code <frameset>} element of the document.
     */
    @Nullable
    Element getBody();

    /**
     * Returns the {@link Element} that is the {@code <head>} element of the document.
     */
    @Nullable
    Element getHead();

    /**
     * Returns the title of the document.
     */
    String getTitle();

    /**
     * Sets the title of the document.
     */
    void setTitle(String title);

    /**
     * Creates the HTML element specified by tagName.
     */
    Element createElement(String tagName);

    /**
     * Creates a new {@link Text} node.
     */
    Text createTextNode(String data);

    /**
     * Creates a new {@link Comment} node.
     */
    Comment createComment(String data);

    /**
     * Creates a new empty {@link DocumentFragment} into which DOM nodes can be added.
     */
    DocumentFragment createDocumentFragment();

    /** 文書の先頭に折りたたまれた範囲を作る（DOM Standard §5 の {@code createRange()}）。 */
    Range createRange();

    /** この文書の選択（Selection API の {@code getSelection()}）。文書ごとに 1 つ。 */
    Selection getSelection();

    /**
     * Returns an {@link Element} object representing the element whose id property matches the specified string.
     *
     * <p>Implementations should maintain an O(1) id index map.</p>
     */
    @Nullable
    Element getElementById(String elementId);

    /**
     * Returns the first {@link Element} within the document that matches the specified selector, or group of selectors.
     */
    @Nullable
    Element querySelector(String selectors);

    /**
     * Returns a static {@link NodeList} representing a list of the document's elements that match the specified group of selectors.
     */
    NodeList querySelectorAll(String selectors);

    /**
     * Returns a live {@link HTMLCollection} of elements with the given tag name.
     */
    HTMLCollection getElementsByTagName(String qualifiedName);

    /**
     * Returns a live {@link HTMLCollection} containing all elements that have all of the specified class names.
     */
    HTMLCollection getElementsByClassName(String classNames);

    /**
     * Returns the {@link Element} within the DOM that currently has focus.
     */
    @Nullable
    Element getActiveElement();

    /** 要素の算出スタイル（読み取り専用）。{@code width}・{@code height}・余白は、レイアウト済みなら使用値（px）。 */
    CSSStyleDeclaration getComputedStyle(Element element);

    /** ビューポートの幅・高さ（{@code window.innerWidth} / {@code innerHeight}）。レイアウト前は 0。 */
    int getInnerWidth();

    int getInnerHeight();

    /**
     * 1 CSS px が何画素か（{@code window.devicePixelRatio}。CSSOM View §4）。メディア特性 {@code resolution} と同じ値で、ホストが面の倍率を
     * 変えると次のフレームで変わる。レイアウト前は 1。
     */
    float getDevicePixelRatio();

    /**
     * 文書をスクロールする要素（{@code document.scrollingElement}。CSSOM View §6.2）: ルート要素。その要素の {@code scrollTop}・{@code scrollTo}・
     * {@code scrollHeight}・{@code clientHeight} はビューポートを読み書きする。ルート要素が無ければ null。
     */
    @Nullable
    Element getScrollingElement();

    /** ビューポートの横・縦のスクロール量（{@code window.scrollX} / {@code scrollY}。CSS px）。レイアウト前は 0。 */
    float getScrollX();

    float getScrollY();

    /** ビューポートをスクロールする（{@code window.scrollTo}）。範囲は 0 〜 最大値に丸める。ルート要素の {@code scroll-behavior: smooth} なら減速して動く。 */
    void scrollTo(float x, float y);

    /** ビューポートを今の位置から動かす（{@code window.scrollBy}）。 */
    default void scrollBy(float dx, float dy) {
        scrollTo(getScrollX() + dx, getScrollY() + dy);
    }

    /** メディアクエリを今のメディア環境で評価する。 */
    MediaQueryList matchMedia(String query);

    /** レイアウトや位置が確定するたびに呼ばれる内部の購読口。ResizeObserver と IntersectionObserver が使う。 */
    @ApiStatus.Internal
    interface LayoutObserver {
        void layoutUpdated();
    }

    @ApiStatus.Internal
    void addLayoutObserver(LayoutObserver observer);

    @ApiStatus.Internal
    void removeLayoutObserver(LayoutObserver observer);

    /**
     * Java で組んだスタイル規則（{@link com.nishiyu.enderframelib.api.ui.style.StyleClass} など）を、この文書の作者スタイルの末尾へ採用する
     * （{@code document.adoptedStyleSheets} に相当）。同じ {@code owner} は 1 度だけ採用し、2 度目以降は同じ規則なら何もしない。
     * 採用した規則は次のフレームで全体を再スタイルして反映する。
     *
     * @throws IllegalStateException 同じ {@code owner} が別の規則で採用済み（スタイル名の衝突）
     */
    @ApiStatus.Internal
    void adoptStyleRules(String owner, java.util.List<StyleRule> rules);

    /**
     * この文書の寿命の信号（計画書 M6a-0）。ビューを閉じるか、ビューが別の文書を読み込むと中断する。範囲を渡さずに作った
     * 購読（{@link com.nishiyu.enderframelib.api.ui.VNode#mount(Document)}・{@link com.nishiyu.enderframelib.api.ui.UI#render}・
     * {@code UI.bindText} など）はこの信号に結ばれ、文書と一緒に外れる。利用者の購読も
     * {@code state.onChange(listener, document.getLifetimeSignal())} で文書に結べる。
     */
    com.nishiyu.enderframelib.api.event.AbortSignal getLifetimeSignal();
}
