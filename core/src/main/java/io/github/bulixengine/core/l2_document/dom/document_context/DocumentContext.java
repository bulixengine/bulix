package io.github.bulixengine.core.l2_document.dom.document_context;

import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l1_base.primitives.Leases;
import io.github.bulixengine.core.l2_document.dom.node_tree.DocumentLink;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeDocument;
import org.jetbrains.annotations.Nullable;

/**
 * 文書の部品（観測者・範囲・フォーム・資源・フォーカス・要素）から見た文書。節の木が使う口（{@link NodeDocument}）に、文書の状態・持ち主のビュー・レイアウトの
 * 結果を足したもの。部品は節を受け取り、その文書をここから引く（{@link #of}・{@link #connected}）。
 */
public interface DocumentContext extends NodeDocument {

    /** 節の文書（木から外れていても、最後の文書。無ければ null）。 */
    @Nullable
    static DocumentContext of(HtmlNode node) { return (DocumentContext) DocumentLink.find(node); }

    /** 節がいまつながっている文書（切り離された木なら null）。 */
    @Nullable
    static DocumentContext connected(HtmlNode node) { return (DocumentContext) DocumentLink.connected(node); }

    /** 寿命が終わったか（ビューを閉じた・別の文書を読み込んだ）。 */
    boolean ended();

    /** 対話状態（フォーカス・ホバー・Top Layer・変更台帳）。 */
    DocumentState interactionState();

    /** この文書を持つビュー（入っていなければ {@link DocumentOwner#NONE}）。 */
    DocumentOwner owner();

    /** レイアウト結果の読み口（ビューに入っていなければ null）。 */
    @Nullable LayoutQuery layoutQuery();

    /** 要素の算出スタイル（{@code Window#getComputedStyle} の中身）。 */
    CSSStyleDeclaration computedStyle(Element element);

    /** 要素の節 {@code element} の算出スタイル。 */
    default CSSStyleDeclaration styleOf(HtmlNode element) { return computedStyle((Element) element); }

    /** この文書から借りる物の置き場（寿命の終わりに、借りた物の全てを返す）。 */
    Leases lent();

    // ---- 部品から文書へ頼む事

    /** フォーカスを移す（null なら外す）。変わったら true。 */
    boolean setFocusedElement(@Nullable Element element, boolean focusVisible);

    /** フラグメント識別子を変える（{@code :target}）。 */
    void setTargetFragment(@Nullable String fragment);

    /** 選択が変わった（木は変わらないので、フレームを頼む合図を置く）。 */
    void selectionChanged();

    /** 属性に依らずに、欄 {@code field} の検証の状態が変わった。 */
    void validityChanged(HtmlNode field);

    /** この文書の節に {@code MutationObserver} が付いた（ここから変更の記録を積む）。 */
    void watchMutations();

    /** ポインタの捕捉を {@code element} に頼む。 */
    void requestPointerLock(HtmlNode element);

    /** {@code <style>}・{@code <link>} の節 {@code owner} のシート（無ければ null）。 */
    @Nullable CSSStyleSheet sheetOf(HtmlNode owner);

    /** {@code root} の下の独自要素を、この文書の規則で展開する（{@code innerHTML} の断片）。 */
    void expandTags(HtmlNode root);
}
