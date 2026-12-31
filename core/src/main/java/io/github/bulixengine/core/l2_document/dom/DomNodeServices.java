package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorEngine;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.dom.node_tree.DocumentState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeServices;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** {@link NodeServices} の同梱の実装（セレクタ・HTML の解析・対話状態は、ノードより上の層にある）。{@link java.util.ServiceLoader} で見つかる。 */
public final class DomNodeServices implements NodeServices {
    @Override
    public int maxDepth() {
        return io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser.defaultLimits().maxDepth();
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

    @Override
    public HtmlNode closest(HtmlElement element, String selectors) {
        return SelectorEngine.closest(element, parse(element, selectors), state(element));
    }

    /**
     * 利用者の動作の擬似クラス（:hover・:focus・:checked など）を照合する状態: 節の文書の対話状態（スタイルが読むのと同じ値。Selectors 4 §8）。
     * 文書に結ばれていない節は属性だけの既定の状態（null）。以前は常に既定の状態で照合し、ポインタの下の要素も {@code matches(':hover')} が偽だった（BX-331）。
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
     * DOM §4.2.6: 解析できないセレクタは {@code SyntaxError}（BX-312A。以前は黙って何にも当てなかった）。解いた結果は節の文書の記憶
     * （{@link InteractionState#selectors}。BX-330 ③）から引き、文書に結ばれていない節は記憶せずに解く。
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
    public HtmlNode parseDocument(String html) {
        return HtmlParser.parseDocument(html);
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

    @Override
    public List<RuleSource> parseRules(String text) {
        List<RuleSource> out = new ArrayList<>();
        for (CssSyntax.Rule rule : CssSyntax.parseRuleList(text == null ? "" : text)) {
            if (!rule.isAtRule()) {
                if (!rule.hasBlock()) continue;
                String selector = rule.preludeText().trim();
                if (selector.isEmpty() || SelectorEngine.parse(selector) == null) continue;
                List<StyleDeclaration> decls = new ArrayList<>();
                StringBuilder css = new StringBuilder(selector).append(" {");
                for (CssSyntax.Item item : CssSyntax.parseBlockContents(rule.block())) {
                    CssSyntax.Declaration d = item.declaration();
                    if (d == null) continue;
                    String name = d.name().startsWith("--") ? d.name() : d.name().toLowerCase(Locale.ROOT);
                    String value = d.valueText().trim();
                    if (!acceptsDeclaration(name, value)) continue;
                    decls.add(new StyleDeclaration(name, value, d.important()));
                    css.append(' ').append(name).append(": ").append(value).append(d.important() ? " !important;" : ";");
                }
                out.add(new RuleSource((short) 1, selector, List.copyOf(decls), css.append(" }").toString()));
                continue;
            }
            short type = switch (rule.atName().toLowerCase(Locale.ROOT)) {
                case "import" -> 3;
                case "media" -> 4;
                case "font-face" -> 5;
                case "page" -> 6;
                case "keyframes", "-webkit-keyframes" -> 7;
                case "namespace" -> 10;
                case "supports" -> 12;
                case "layer", "container", "property", "counter-style", "font-feature-values", "scope", "starting-style" -> 0;
                default -> -1;
            };
            if (type < 0) continue;
            StringBuilder css = new StringBuilder("@").append(rule.atName());
            String prelude = rule.preludeText().trim();
            if (!prelude.isEmpty()) css.append(' ').append(prelude);
            if (rule.hasBlock()) css.append(" { ").append(CssSyntax.serialize(CssSyntax.trim(rule.block()))).append(" }");
            else css.append(';');
            out.add(new RuleSource(type, null, List.of(), css.toString()));
        }
        return out;
    }
}
