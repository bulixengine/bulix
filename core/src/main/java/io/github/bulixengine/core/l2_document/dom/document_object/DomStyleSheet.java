package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.api.cssom.CSSRule;
import io.github.bulixengine.api.cssom.CSSRuleList;
import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.cssom.CSSStyleRule;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.core.l2_document.dom.document_context.NodeServices;
import io.github.bulixengine.core.l2_document.dom.document_context.NodeServices.RuleSource;
import io.github.bulixengine.core.l2_document.dom.document_context.NodeServices.StyleDeclaration;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * 構築されたスタイルシート（{@link CSSStyleSheet}。{@code Window#newCSSStyleSheet}）。作った文書（構築の文書）だけが採用でき
 * （CSSOM §6.1.2。ほかの文書は {@code NotAllowedError}）、規則を変えると、採用している文書へ知らせる（{@link DocumentSheets#sheetChanged}）。
 * 文書の {@code <style>}・{@code <link>} のシート（持ち主のある、BX-361D）も同じ型で、規則を変えると要素の中身の代わりにその規則を描く。
 * 文書へ渡す CSS（{@link #cssText()}）は変更のたびに 1 度だけ作る不変の文字列。
 */
public final class DomStyleSheet implements CSSStyleSheet {

    private final HtmlDocument constructorDocument;
    /** 持ち主の要素（{@code <style>}・{@code <link>} のシート。構築されたシートは null）。 */
    private final @Nullable HtmlNode ownerNode;
    /** 持ち主のシートを CSSOM（規則の挿入・削除・{@code replaceSync}）で変えたか（変えたら要素の中身でなくこの規則を描く）。 */
    private boolean modified;
    private final List<Rule> rules = new ArrayList<>();
    private final RuleList list = new RuleList();
    private boolean disabled;
    private @Nullable String cssText = "";

    DomStyleSheet(HtmlDocument constructorDocument) {
        this(constructorDocument, null);
    }

    /** 要素 {@code ownerNode} のシート（{@link DocumentSheets#sheetOf}）。 */
    DomStyleSheet(HtmlDocument document, @Nullable HtmlNode ownerNode) {
        this.constructorDocument = Objects.requireNonNull(document, "document");
        this.ownerNode = ownerNode;
    }

    @Nullable
    HtmlNode ownerNode() {
        return ownerNode;
    }

    boolean modified() {
        return modified;
    }

    /** 要素の中身から規則を読む（知らせず、変えた印も付けない）。 */
    void load(String text) {
        for (RuleSource src : NodeServices.get().parseRules(text)) rules.add(new Rule(this, src));
        cssText = null;
    }

    HtmlDocument constructorDocument() {
        return constructorDocument;
    }

    /** 文書へ渡す CSS（規則を改行で連ねたもの。無効なシートは空）。変わるまで同じ値を返す。 */
    String cssText() {
        if (disabled) return "";
        String text = cssText;
        if (text == null) {
            StringBuilder sb = new StringBuilder();
            for (Rule r : rules) sb.append(r.cssText).append('\n');
            cssText = text = sb.toString();
        }
        return text;
    }

    @Override
    public CSSRuleList getCssRules() {
        return list;
    }

    @Override
    public int insertRule(String rule, int index) {
        if (index < 0 || index > rules.size()) {
            throw new DOMException("index " + index + " is out of range 0.." + rules.size(), "IndexSizeError");
        }
        List<RuleSource> parsed = NodeServices.get().parseRules(rule);
        if (parsed.size() != 1) throw new DOMException("'" + rule + "' is not a single CSS rule.", "SyntaxError");
        RuleSource src = parsed.get(0);
        if (src.type() == CSSRule.IMPORT_RULE && ownerNode == null) throw new DOMException("@import is not allowed in a constructed stylesheet.", "SyntaxError");
        rules.add(index, new Rule(this, src));
        changed();
        return index;
    }

    @Override
    public void deleteRule(int index) {
        if (index < 0 || index >= rules.size()) {
            throw new DOMException("index " + index + " is out of range 0.." + (rules.size() - 1), "IndexSizeError");
        }
        rules.remove(index).parent = null;
        changed();
    }

    @Override
    public void replaceSync(String text) {
        for (Rule r : rules) r.parent = null;
        rules.clear();
        for (RuleSource src : NodeServices.get().parseRules(text)) {
            if (src.type() != CSSRule.IMPORT_RULE) rules.add(new Rule(this, src));
        }
        changed();
    }

    @Override
    public boolean isDisabled() {
        return disabled;
    }

    @Override
    public void setDisabled(boolean disabled) {
        if (this.disabled == disabled) return;
        this.disabled = disabled;
        constructorDocument.sheetChanged(this);
    }

    private void changed() {
        cssText = null;
        modified = true;
        constructorDocument.sheetChanged(this);
    }

    private final class RuleList implements CSSRuleList {
        @Override public int getLength() { return rules.size(); }

        @Nullable
        @Override public CSSRule item(int index) { return index >= 0 && index < rules.size() ? rules.get(index) : null; }

        @Override public Iterator<CSSRule> iterator() { return List.<CSSRule>copyOf(rules).iterator(); }
    }

    /** 規則 1 つ（スタイル規則は {@link CSSStyleRule}、ほかは種類と直列化だけ）。 */
    private static final class Rule implements CSSStyleRule {
        private @Nullable DomStyleSheet parent;
        private final short type;
        private final @Nullable String selectorText;
        private final List<StyleDeclaration> declarations;
        private final String cssText;
        private @Nullable CSSStyleDeclaration style;

        Rule(DomStyleSheet parent, RuleSource src) {
            this.parent = parent;
            this.type = src.type();
            this.selectorText = src.selectorText();
            this.declarations = src.declarations();
            this.cssText = src.cssText();
        }

        @Override public String getCssText() { return cssText; }

        @Nullable
        @Override public CSSStyleSheet getParentStyleSheet() { return parent; }

        @Override public short getType() { return type; }

        @Override public String getSelectorText() { return selectorText != null ? selectorText : ""; }

        @Override
        public CSSStyleDeclaration getStyle() {
            if (style == null) style = new RuleDeclarations(declarations);
            return style;
        }
    }

    /** 規則の宣言の読み取り（書き換えは {@code NoModificationAllowedError}）。 */
    private record RuleDeclarations(List<StyleDeclaration> declarations) implements CSSStyleDeclaration {
        @Override
        public String getCssText() {
            StringBuilder sb = new StringBuilder();
            for (StyleDeclaration d : declarations) {
                if (!sb.isEmpty()) sb.append(' ');
                sb.append(d.name()).append(": ").append(d.value()).append(d.important() ? " !important;" : ";");
            }
            return sb.toString();
        }

        @Override public void setCssText(String cssText) { throw readOnly(); }

        @Override public int getLength() { return declarations.size(); }

        @Nullable
        @Override public String item(int index) { return index >= 0 && index < declarations.size() ? declarations.get(index).name() : null; }

        @Override
        public String getPropertyValue(String property) {
            StyleDeclaration d = find(property);
            return d != null ? d.value() : "";
        }

        @Override
        public String getPropertyPriority(String property) {
            StyleDeclaration d = find(property);
            return d != null && d.important() ? "important" : "";
        }

        @Override public void setProperty(String property, @Nullable String value, @Nullable String priority) { throw readOnly(); }

        @Override public String removeProperty(String property) { throw readOnly(); }

        @Nullable
        private StyleDeclaration find(String property) {
            StyleDeclaration found = null;
            for (StyleDeclaration d : declarations) if (d.name().equals(property)) found = d; // 後勝ち
            return found;
        }

        private static DOMException readOnly() {
            return new DOMException("The rule's declarations are read-only.", "NoModificationAllowedError");
        }
    }
}
