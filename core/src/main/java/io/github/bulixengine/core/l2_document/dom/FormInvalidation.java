package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.css.stylesheet.InvalidationScope;
import io.github.bulixengine.core.l2_document.css.stylesheet.InvalidationSets;
import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.FormRules;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.SelectOptions;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * フォームの部品の無効と検証の状態の無効化（BX-388。{@link StyleInvalidation} の部品）。どちらも、変わった要素の属性のほかに、離れた要素で決まる:
 * 無効は祖先の {@code fieldset}・{@code select}・{@code optgroup}、検証は中の選択肢・ラジオボタンの組・持ち主が自分である部品
 * （{@link FormRules}・{@link SelectOptions}）。ここは、変わった所から状態の替わり得る要素を求め、それぞれについて規則の及ぶ範囲を書く。
 * 書く数は中の部品と選択肢の数に比例し、部品でない中身には比例しない。
 */
final class FormInvalidation {

    private final StyleInvalidation style;

    FormInvalidation(StyleInvalidation style) {
        this.style = style;
    }

    /** 属性 {@code name}（小文字）が変わった。変わった要素自身の範囲は {@link StyleInvalidation#invalidateAttribute} が書いてある。 */
    void attributeChanged(HtmlNode node, String name, @Nullable String oldValue, InvalidationSets sets) {
        if (name.equals("disabled")) disabledInside(node, sets);
        InvalidationScope state = sets.forFormState();
        if (state.isEmpty()) return;
        if (name.equals("id") && node.is(ElementRole.FORM)) style.invalidate(node, state); // form 属性で外から入る部品が替わる
        if (!InvalidationSets.isFormAttribute(name)) return;
        Set<HtmlNode> affected = nodes();
        validityOf(node, affected);
        if (name.equals("form") && FormRules.formOf(node, oldValue) instanceof HtmlElement before) affected.add(before);
        if (node.definition().control() == ControlKind.RADIO) {
            boolean selection = name.equals("checked"), moved = (name.equals("form") || name.equals("name")) && node.hasAttribute("checked");
            if (selection || moved) group(FormRules.radioGroup(node, node.getAttribute("name"), FormRules.formOf(node)), node, affected);
            if (moved) {
                group(FormRules.radioGroup(node, name.equals("name") ? oldValue : node.getAttribute("name"),
                        name.equals("form") ? FormRules.formOf(node, oldValue) : FormRules.formOf(node)), node, affected);
            }
        }
        for (HtmlNode n : affected) style.invalidate(n, state);
    }

    /** 属性に依らずに欄 {@code field} の検証の状態が変わった（{@code setCustomValidity}）。 */
    void validityChanged(HtmlNode field, InvalidationSets sets) {
        InvalidationScope state = sets.forFormState();
        if (state.isEmpty()) return;
        Set<HtmlNode> affected = nodes();
        affected.add(field);
        validityOf(field, affected);
        for (HtmlNode n : affected) style.invalidate(n, state);
    }

    /** {@code parent} の子か、中の文字が替わった: 中の部品の増減で、囲む form・{@code fieldset}・{@code select} の検証の状態が替わり得る。 */
    void contentChanged(HtmlNode parent, InvalidationSets sets) {
        InvalidationScope state = sets.forFormState();
        if (state.isEmpty()) return;
        Set<HtmlNode> affected = nodes();
        for (HtmlNode p = parent; p != null; p = p.parent()) if (p.is(ElementRole.FORM) || p.is(ElementRole.FIELDSET)) affected.add(p);
        HtmlNode select = SelectOptions.selectOf(parent);
        if (select != null) {
            affected.add(select);
            validityOf(select, affected);
        }
        for (HtmlNode n : affected) style.invalidate(n, state);
    }

    /**
     * {@code parent} の子 {@code child} が出入りした（null なら残る子の順が替わった）。親からは分からない所だけを書く: 無効な {@code fieldset} の
     * どの {@code legend} が最初か、出入りした部品を {@code form} 属性で持つ、離れた form。
     */
    void childMoved(HtmlNode parent, @Nullable HtmlNode child, InvalidationSets sets) {
        if (child == null || child.is(ElementRole.LEGEND)) {
            Set<HtmlNode> affected = nodes();
            FormRules.forEachDisabledByLegend(parent, n -> disabledChanged(n, sets, affected));
            for (HtmlNode n : affected) style.invalidate(n, sets.forFormState());
        }
        InvalidationScope state = sets.forFormState();
        if (child == null || state.isEmpty()) return;
        Set<HtmlNode> owners = nodes();
        for (HtmlElement c : FormRules.controlsIn(child, c -> c.hasAttribute("form"))) addOwner(parent, c, owners);
        if (child instanceof HtmlElement c && c.definition().formControl() && c.hasAttribute("form")) addOwner(parent, c, owners);
        for (HtmlNode n : owners) style.invalidate(n, state);
    }

    /** {@code parent} の下に居る（居た）ときの、{@code form} 属性を持つ部品の持ち主。 */
    private static void addOwner(HtmlNode parent, HtmlElement control, Set<HtmlNode> owners) {
        HtmlElement owner = FormRules.formWithId(parent, control.getAttribute("form"));
        if (owner != null) owners.add(owner);
    }

    /** {@code container} の {@code disabled} が替わった: 中の部品と選択肢の無効も替わり得る。 */
    private void disabledInside(HtmlNode container, InvalidationSets sets) {
        Set<HtmlNode> affected = nodes();
        FormRules.forEachDisabledWith(container, n -> disabledChanged(n, sets, affected));
        for (HtmlNode n : affected) style.invalidate(n, sets.forFormState());
    }

    /** {@code n} の無効が替わり得る。無効な部品は検証から外れるので、それで検証の状態の決まる要素を {@code affected} へ足す。 */
    private void disabledChanged(HtmlNode n, InvalidationSets sets, Set<HtmlNode> affected) {
        InvalidationScope state = sets.forFormState();
        style.invalidate(n, InvalidationScope.union(sets.forState(ElementState.DISABLED), state));
        if (!state.isEmpty() && n.definition().formControl()) validityOf(n, affected);
    }

    /** {@code node} で検証の状態の決まるほかの要素: 選択肢なら {@code select}、部品なら囲む {@code fieldset} と持ち主の form。 */
    private static void validityOf(HtmlNode node, Set<HtmlNode> out) {
        HtmlNode field = node;
        if (node.is(ElementRole.OPTION) || "optgroup".equals(node.tag)) {
            field = SelectOptions.selectOf(node);
            if (field == null) return;
            out.add(field);
        }
        for (HtmlNode p = field.parent(); p != null; p = p.parent()) if (p.is(ElementRole.FIELDSET)) out.add(p);
        HtmlElement owner = FormRules.formOf(field);
        if (owner != null) out.add(owner);
    }

    /** ラジオボタンの組 {@code group} のうち、選択で検証の状態の替わる（{@code required} の）ほかのボタン。 */
    private static void group(List<HtmlElement> group, HtmlNode self, Set<HtmlNode> out) {
        for (HtmlElement r : group) {
            if (r == self || !r.hasAttribute("required")) continue;
            out.add(r);
            validityOf(r, out);
        }
    }

    private static Set<HtmlNode> nodes() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }
}
