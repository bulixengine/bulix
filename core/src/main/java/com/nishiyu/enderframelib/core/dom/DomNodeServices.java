package com.nishiyu.enderframelib.core.dom;

import com.nishiyu.enderframelib.api.dom.DOMException;
import com.nishiyu.enderframelib.core.css.CssSyntax;
import com.nishiyu.enderframelib.core.css.PropertyRegistry;
import com.nishiyu.enderframelib.core.css.Selector;
import com.nishiyu.enderframelib.core.css.SelectorMatcher;
import com.nishiyu.enderframelib.core.css.SelectorMatcher.SelectorEngine;
import com.nishiyu.enderframelib.core.dom.node.DocumentState;
import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeServices;
import com.nishiyu.enderframelib.core.dom.parser.HtmlParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** {@link NodeServices} の同梱の実装（セレクタ・HTML の解析・対話状態は、ノードより上の層にある）。{@link java.util.ServiceLoader} で見つかる。 */
public final class DomNodeServices implements NodeServices {
    @Override
    public HtmlNode querySelector(HtmlNode root, String selectors) {
        return SelectorEngine.querySelector(root, parse(root, selectors));
    }

    @Override
    public List<HtmlNode> querySelectorAll(HtmlNode root, String selectors) {
        return SelectorEngine.querySelectorAll(root, parse(root, selectors));
    }

    @Override
    public boolean matches(HtmlElement element, String selectors) {
        for (Selector s : parse(element, selectors)) {
            if (s.pseudoElement() == null && SelectorMatcher.matches(s, element)) return true;
        }
        return false;
    }

    /**
     * DOM §4.2.6: 解析できないセレクタは {@code SyntaxError}（M7-4a。以前は黙って何にも当てなかった）。解いた結果は節の文書の記憶
     * （{@link InteractionState#selectors}。M8-8 ③）から引き、文書に結ばれていない節は記憶せずに解く。
     */
    private static List<Selector> parse(HtmlNode node, String selectors) {
        HtmlDocument doc = node instanceof HtmlDocument d ? d : node.ownerDocumentField();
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
