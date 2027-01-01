package io.github.bulixengine.api.dom;

import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.cssom.StyleSheetList;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 文書（DOM Standard §4.5 Document と HTML §3.1 の拡張、CSSOM View §6.2・CSSOM §6.1.2 の {@code adoptedStyleSheets}）。
 * 画面の寸法・スクロール・{@code matchMedia}・{@code getComputedStyle} は {@link Window}（{@link #getDefaultView()}）にある。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Document extends Node, NonElementParentNode, ParentNode {

    /** ルート要素（{@code documentElement}。ふつうは {@code <html>}）。 */
    @Nullable
    Element getDocumentElement();

    /** {@code <body>}（{@code body}）。 */
    @Nullable
    Element getBody();

    /** {@code <head>}（{@code head}）。 */
    @Nullable
    Element getHead();

    /** 題（{@code title}）。 */
    String getTitle();

    void setTitle(String title);

    /** この文書の Window（{@code defaultView}）。文書ごとに 1 つ。 */
    Window getDefaultView();

    /** HTML の要素を作る（{@code createElement}）。種類に応じた型（{@code input} なら {@link io.github.bulixengine.api.form.HTMLInputElement HTMLInputElement}）を返す。 */
    Element createElement(String localName);

    Text createTextNode(String data);

    Comment createComment(String data);

    DocumentFragment createDocumentFragment();

    /** 文書の先頭に折りたたまれた範囲を作る（{@code createRange}）。 */
    Range createRange();

    /** この文書の選択（{@code getSelection}）。文書ごとに 1 つ。 */
    Selection getSelection();

    /** 名前の要素（{@code getElementsByTagName}。生きた集まり）。 */
    HTMLCollection getElementsByTagName(String qualifiedName);

    /** 全てのクラスを持つ要素（{@code getElementsByClassName}。生きた集まり）。 */
    HTMLCollection getElementsByClassName(String classNames);

    /** ビューポートの点に描かれた、いちばん手前の要素（CSSOM View §5）。その点に何も描かれていなければ根の要素、ビューポートの外なら null。 */
    @Nullable
    Element elementFromPoint(double x, double y);

    /** フォーカスを持つ要素（{@code activeElement}）。 */
    @Nullable
    Element getActiveElement();

    /** The element that captured the pointer ({@link Element#requestPointerLock()}), or null. W3C Pointer Lock 2.0. */
    @ApiStatus.AvailableSince("2.0")
    @Nullable
    Element getPointerLockElement();

    /** Ends the pointer capture. Does nothing when no element captured the pointer. */
    @ApiStatus.AvailableSince("2.0")
    void exitPointerLock();

    /**
     * 頁が見えないか（{@code hidden}。Page Visibility）。ホストが {@code View#setVisible(false)} と知らせたか、窓が最小化されている間は真で、見えるかが変わると
     * この文書へ {@code visibilitychange} が届く（泡立ち、止められない）。ビューに入っていない文書は、いつも見えない。
     */
    @ApiStatus.AvailableSince("2.0")
    boolean isHidden();

    /** 見えるかの状態（{@code visibilityState}）: {@code "visible"} か {@code "hidden"}。 */
    @ApiStatus.AvailableSince("2.0")
    String getVisibilityState();

    /**
     * 文書をスクロールする要素（{@code scrollingElement}。CSSOM View §6.2）: ルート要素。その要素の {@code scrollTop}・{@code scrollTo}・
     * {@code scrollHeight}・{@code clientHeight} はビューポートを読み書きする。ルート要素が無ければ null。
     */
    @Nullable
    Element getScrollingElement();

    /**
     * 採用しているシート（{@code adoptedStyleSheets}。採用の順の写し）。Web IDL の {@code ObservableArray} は、写しを読む getter と並びを
     * 差し替える {@link #setAdoptedStyleSheets} に分ける（対応表の「Java の表記差」）。
     */
    List<CSSStyleSheet> getAdoptedStyleSheets();

    /**
     * 採用するシートを並びごと差し替える（{@code document.adoptedStyleSheets = [...]}）。作者スタイルの末尾に、並びの順に足し、次のフレームで
     * 反映する。
     *
     * @throws DOMException この文書の Window で作ったシートでない（{@code NotAllowedError}）
     */
    void setAdoptedStyleSheets(List<CSSStyleSheet> sheets);

    /**
     * 文書の {@code <style>}・{@code <link rel=stylesheet>} のシート（{@code styleSheets}。木の順。CSSOM §6.1.4）。後から DOM に足した・外した
     * 要素と中身の変化は次のフレームで当たる。シートの規則を変えると、要素の中身の代わりにその規則を描く。
     */
    StyleSheetList getStyleSheets();
}
