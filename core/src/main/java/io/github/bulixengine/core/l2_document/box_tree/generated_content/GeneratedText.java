package io.github.bulixengine.core.l2_document.box_tree.generated_content;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import org.jetbrains.annotations.Nullable;

/** 生成内容の箱（{@code ::before}・{@code ::after}・{@code ::marker}）を、文字として読む（BX-222A）。 */
public final class GeneratedText {
    private GeneratedText() {}

    /** {@code ::before} の箱（無ければ null）。 */
    @Nullable
    public static BoxNode before(BoxNode box) { return box.pseudoChild(BoxNode.Pseudo.BEFORE); }

    /** {@code ::after} の箱（無ければ null）。 */
    @Nullable
    public static BoxNode after(BoxNode box) { return box.pseudoChild(BoxNode.Pseudo.AFTER); }

    /** 描いている文字（画像は含まない）。 */
    public static String of(BoxNode box) {
        if (box.kind == BoxKind.TEXT) return box.text;
        if (box.children.size() == 1) return of(box.children.get(0));
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < box.children.size(); i++) out.append(of(box.children.get(i)));
        return out.toString();
    }

    /** 描く物の代わりに読む文字（{@code content} の {@code /} の後ろ。CSS Generated Content 3 §1.1。書いていなければ null）。 */
    @Nullable
    public static String alternative(BoxNode box) {
        String content = box.style.rare.content;
        if (content == null || content.indexOf('/') < 0) return null;
        StringBuilder out = null;
        for (ComponentValue v : CssSyntax.parseComponentValues(content)) {
            Token t = CssSyntax.tokenOf(v);
            if (out == null) {
                if (t != null && t.isDelim('/')) out = new StringBuilder();
            } else if (t != null && t.type() == Type.STRING) {
                out.append(t.value());
            } else if (v instanceof CssSyntax.Function f && f.name().equalsIgnoreCase("attr") && CssSyntax.soleToken(f.args()) instanceof Token name
                    && name.type() == Type.IDENT && box.node != null) {
                out.append(box.node.getAttributeOr(name.value(), ""));
            }
        }
        return out == null ? null : out.toString();
    }
}
