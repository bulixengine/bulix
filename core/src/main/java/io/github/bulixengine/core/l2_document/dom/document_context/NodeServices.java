package io.github.bulixengine.core.l2_document.dom.document_context;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeQueries;
import java.util.List;

/**
 * 文書と要素が、上の層（セレクタ・HTML と CSS の解析・対話状態）へ頼む口。実装は {@code core.l2_document.dom.DomNodeServices}（同梱）。節の型がセレクタ・
 * 算出スタイル・パーサの型を知らずに済むようにするため（BX-137・BX-140）。
 */
public interface NodeServices extends NodeQueries {
    /** {@code element} 自身が {@code selectors} に当たるか。 */
    boolean matches(HtmlNode element, String selectors);

    /** {@code element} から上（自分を含む）の、最初に {@code selectors} に当たる要素（無ければ null）。 */
    HtmlNode closest(HtmlNode element, String selectors);

    /** 新しい文書の対話状態。 */
    DocumentState newDocumentState();

    /** HTML の断片を、文脈の要素 {@code contextTag} の下の木として解析する（{@code innerHTML} の既定）。 */
    HtmlNode parseFragment(String html, String contextTag);

    /** HTML の文書を解析する（スクリプトを動かさない。根は文書。{@code DOMParser} の既定）。 */
    HtmlNode parseDocument(String html);

    /** {@code style} 属性の宣言 1 つ。名前は {@code --*} 以外を小文字にしたもの、値は前後の空白を除いた字句。 */
    record StyleDeclaration(String name, String value, boolean important) {}

    /**
     * {@code style} 属性の字句を宣言の並びに読む（CSS Syntax 3 §5.4.5。文字列・括弧の中の {@code ;} で切らない）。
     * 受け取らない宣言（知らない名前・文法に合わない値）は除く（CSSOM §6.6.1 の宣言の組の解析）。
     */
    List<StyleDeclaration> parseStyleDeclarations(String styleText);

    /** CSSOM の {@code setProperty} が受け取る宣言か（{@code name} は {@code --*} 以外を小文字にしたもの）。 */
    boolean acceptsDeclaration(String name, String value);

    /**
     * 構築されたスタイルシート（{@code CSSStyleSheet}）の規則 1 つ。{@code type} は {@code CSSRule} の定数。スタイル規則なら
     * {@code selectorText} と受け取った宣言を持ち、ほかの規則（{@code @media} など）は {@code cssText} だけを持つ。
     */
    record RuleSource(short type, @org.jetbrains.annotations.Nullable String selectorText, List<StyleDeclaration> declarations, String cssText) {}

    /**
     * {@code text} を規則の並びに読む（CSS Syntax 3 §5.4.1・CSSOM §6.1 の規則の解析）。セレクタの読めないスタイル規則と、知らない
     * アットルールは除く。
     */
    List<RuleSource> parseRules(String text);

    /** 実装（{@link NodeQueries} の実装と同じ 1 つ）。 */
    static NodeServices get() { return (NodeServices) NodeQueries.get(); }
}
