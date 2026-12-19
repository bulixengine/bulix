package io.github.bulixengine.core.dom;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.core.css.CssSyntax;
import io.github.bulixengine.core.css.PropertyRegistry;
import io.github.bulixengine.core.css.Selector;
import io.github.bulixengine.core.css.SelectorMatcher.SelectorEngine;
import io.github.bulixengine.core.css.model.StateLookup;
import io.github.bulixengine.core.dom.node.DocumentState;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeServices;
import io.github.bulixengine.core.dom.parser.HtmlParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** {@link NodeServices} の同梱の実装（セレクタ・HTML の解析・対話状態は、ノードより上の層にある）。{@link java.util.ServiceLoader} で見つかる。 */
public final class DomNodeServices implements NodeServices {
    @Override
    public int maxDepth() {
        return io.github.bulixengine.core.dom.parser.HtmlParser.defaultLimits().maxDepth();
    }

    @Override
    public HtmlNode querySelector(HtmlNode root, String selectors) {
        return SelectorEngine.querySelector(root, parse(root, selectors), state(root));
    }

    @Override
    public List<HtmlNode> querySelectorAll(HtmlNode root, String selectors) {
        return SelectorEngine.querySelectorAll(root, parse(root, selectors), state(root));
    }

    @Override
    public boolean matches(HtmlElement element, String selectors) {
        return SelectorEngine.matches(element, parse(element, selectors), state(element));
    }

    /**
     * 利用者の動作の擬似クラス（:hover・:focus・:checked など）を照合する状態: 節の文書の対話状態（スタイルが読むのと同じ値。Selectors 4 §8）。
     * 文書に結ばれていない節は属性だけの既定の状態（null）。以前は常に既定の状態で照合し、ポインタの下の要素も {@code matches(':hover')} が偽だった（M6g-0）。
     */
    private static StateLookup state(HtmlNode node) {
        HtmlDocument doc = document(node);
        return doc != null && doc.interactionState() instanceof InteractionState state ? state::stateOf : null;
    }

    /** 節の文書。解析で組んだ木の節は作った文書の欄を持たないので、DOM の ownerDocument（祖先を辿る）で引く。 */
    private static HtmlDocument document(HtmlNode node) {
        return node instanceof HtmlDocument d ? d : node.getOwnerDocument() instanceof HtmlDocument d ? d : null;
    }

    /**
     * DOM §4.2.6: 解析できないセレクタは {@code SyntaxError}（M7-4a。以前は黙って何にも当てなかった）。解いた結果は節の文書の記憶
     * （{@link InteractionState#selectors}。M8-8 ③）から引き、文書に結ばれていない節は記憶せずに解く。
     */
    private static List<Selector> parse(HtmlNode node, String selectors) {
        HtmlDocument doc = document(node);
        List<Selector> list = doc != null && doc.interactionState() instanceof InteractionState state
                ? state.selectors(selectors) : SelectorEngine.parse(selectors);
        if (list == null) {
            throw new DOMException("'" + selectors + "' is not a valid selector.", "SyntaxError", DOMException.SYNTAX_ERR);
        }
        return list;
    }

    @Override
    public DocumentState newDocumentState() {
        return new InteractionState();
    }

    @Override
    public HtmlNode parseFragment(String html, String contextTag) {
        return HtmlParser.parseFragment(html, contextTag);
    }

    @Override
    public List<StyleDeclaration> parseStyleDeclarations(String styleText) {
        List<StyleDeclaration> out = new ArrayList<>();
        for (CssSyntax.Declaration d : CssSyntax.parseDeclarationList(styleText)) {
            String name = d.name().startsWith("--") ? d.name() : d.name().toLowerCase(Locale.ROOT);
            String value = d.valueText().trim();
            if (acceptsDeclaration(name, value)) out.add(new StyleDeclaration(name, value, d.important()));
        }
        return out;
    }

    @Override
    public boolean acceptsDeclaration(String name, String value) {
        return PropertyRegistry.acceptsDeclaration(name, value);
    }
}
