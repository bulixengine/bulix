package io.github.bulixengine.core.l2_document.dom.form_controls;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentState;
import io.github.bulixengine.core.l2_document.dom.node_tree.DocumentLink;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex;
import io.github.bulixengine.core.l2_document.dom.node_tree.TreeOps;
import io.github.bulixengine.api.form.HTMLSelectElement;
import io.github.bulixengine.api.form.HTMLFieldSetElement;
import io.github.bulixengine.api.form.HTMLFormElement;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements;
import io.github.bulixengine.api.form.HTMLButtonElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * フォームの部品の規則（BX-388）: 持ち主の form・無効・送信ボタン・ラジオボタンの組。答えはいつも今の木と属性から決まり、状態を持たない。
 * 照会（{@code form}）・{@code :disabled}・フォーカス・クリック・キー・編集・検証・送信・リセット・一覧・アクセスキー・再スタイルの無効化の
 * どれも、ここだけに聞く（以前は {@code disabled} 属性を 16 か所が直に読んで {@code fieldset} を見ず、持ち主の決め方も 3 つあった）。
 * {@code select} の中身の規則は {@link SelectOptions}。
 */
public final class FormRules {
    private FormRules() {}

    // ------------------------------------------------------------------
    // 持ち主
    // ------------------------------------------------------------------

    /**
     * 部品 {@code control} の持ち主の form（無ければ null。HTML §4.10.17.3）。文書につながっていて {@code form} 属性があれば、文書でその id を持つ
     * 最初の要素が form のときだけそれで、祖先の form には戻らない。そうでなければ最も近い祖先の form。
     */
    @Nullable
    public static HtmlNode formOf(HtmlNode control) {
        return formOf(control, control.getAttribute("form"));
    }

    /** {@code form} 属性の値が {@code id}（属性なしは null）のときの、{@code control} の持ち主。 */
    @Nullable
    public static HtmlNode formOf(HtmlNode control, @Nullable String id) {
        NodeDocument doc = id != null ? DocumentLink.connected(control) : null;
        if (doc != null) return formWithId(doc.asNode(), id);
        for (HtmlNode a = control.parent(); a != null; a = a.parent()) if (asForm(a) != null) return asForm(a);
        return null;
    }

    /** {@code connected} の文書で、その id を持つ最初の要素が form ならそれ（文書につながっていなければ null）。 */
    @Nullable
    public static HtmlNode formWithId(HtmlNode connected, String id) {
        NodeDocument doc = DocumentLink.connected(connected);
        return doc == null || id.isEmpty() ? null : asForm(doc.getElementById(id));
    }

    @Nullable
    private static HtmlNode asForm(@Nullable Object node) {
        return node instanceof HTMLFormElement ? (HtmlNode) node : null;
    }

    /** form {@code form} が持ち主の部品（{@code input}・{@code button}・{@code select}・{@code textarea}。木の順）。 */
    public static List<HtmlNode> controlsOf(HtmlNode form) {
        String id = form.getAttribute("id"); // id が無ければ、form 属性で外から入る部品は無い
        HtmlNode from = id == null || id.isEmpty() ? form : TreeOps.root(form);
        return controlsIn(from, c -> formOf(c) == form);
    }

    /** {@code container} の子孫の部品のうち {@code wanted} のもの（木の順。費用は部品の数と深さに比例する）。 */
    public static List<HtmlNode> controlsIn(HtmlNode container, Predicate<HtmlNode> wanted) {
        List<HtmlNode> out = new ArrayList<>();
        walk(container, n -> {
            if (n.definition().formControl() && wanted.test(n)) out.add(n);
        });
        return out;
    }

    // ------------------------------------------------------------------
    // ラベル
    // ------------------------------------------------------------------

    /**
     * {@code label} の部品（labeled control。HTML §4.10.4）: {@code for} があれば、その id を持つ最初の要素がラベルを付けられる要素のときだけそれで、中の部品へは
     * 戻らない。無ければ、ラベルを付けられる最初の子孫。
     */
    @Nullable
    public static HtmlNode labeledControl(HtmlNode label) {
        String id = label.getAttribute("for");
        if (id == null) return firstLabelable(label);
        HtmlNode control = id.isEmpty() ? null : TreeOps.root(label).getElementById(id);
        return control != null && isLabelable(control) ? control : null;
    }

    @Nullable
    private static HtmlNode firstLabelable(HtmlNode node) {
        for (HtmlNode c : node.children()) {
            HtmlNode found = isLabelable(c) ? c : firstLabelable(c);
            if (found != null) return found;
        }
        return null;
    }

    /** ラベルを付けられる要素（labelable element。HTML §4.10.2）か。 */
    private static boolean isLabelable(HtmlNode node) {
        return switch (node.tag) {
            case "button", "meter", "output", "progress", "select", "textarea" -> true;
            case "input" -> node instanceof HTMLInputElement i && !i.getType().equals("hidden");
            default -> false;
        };
    }

    // ------------------------------------------------------------------
    // 無効
    // ------------------------------------------------------------------

    /** 無効にできる要素（{@code :enabled}・{@code :disabled} の対象。HTML §4.16.3）か。 */
    public static boolean canBeDisabled(HtmlNode node) {
        return switch (node.tag) {
            case "button", "input", "select", "textarea", "fieldset", "optgroup", "option" -> true;
            default -> false;
        };
    }

    /**
     * 要素が無効か（HTML §4.16.3 の actually disabled）: 部品と {@code fieldset} は、自分の {@code disabled} か、無効な祖先の {@code fieldset}
     * （その最初の {@code legend} の中は除く）。{@code option}・{@code optgroup} は、自分か直近の {@code optgroup}、または囲む {@code select} の無効。
     * ほかの要素の {@code disabled} 属性に意味は無い。
     */
    public static boolean isDisabled(HtmlNode node) {
        return switch (node.tag) {
            case "button", "input", "select", "textarea", "fieldset" -> declared(node) || insideDisabledFieldset(node);
            case "option" -> isOptionDisabled(node) || insideDisabledSelect(node);
            case "optgroup" -> declared(node) || insideDisabledSelect(node);
            default -> false;
        };
    }

    /** 選択肢だけを見た無効（囲む {@code select} の無効は含まない。HTML §4.10.10）。選べるか・送るかはこちらで決まる。 */
    static boolean isOptionDisabled(HtmlNode option) {
        if (declared(option)) return true;
        for (HtmlNode a = option.parent(); a != null; a = a.parent()) {
            switch (a.tag) {
                case "optgroup" -> {
                    return declared(a);
                }
                case "select", "hr", "datalist", "option" -> {
                    return false;
                }
                default -> { }
            }
        }
        return false;
    }

    /** {@code node} が無効な部品か、その中か（利用者の操作の {@code click} を届けず、押す動作も起こさない。HTML §4.10.19.5）。 */
    public static boolean insideDisabledControl(HtmlNode node) {
        for (HtmlNode a = node; a != null; a = a.parent()) if (a.definition().formControl() && isDisabled(a)) return true;
        return false;
    }

    /** {@code disabled} 属性を規則のために読む唯一の所。 */
    private static boolean declared(HtmlNode node) {
        return node.hasAttribute("disabled");
    }

    private static boolean insideDisabledFieldset(HtmlNode node) {
        for (HtmlNode child = node, a = node.parent(); a != null; child = a, a = a.parent()) {
            if (a instanceof HTMLFieldSetElement && declared(a) && !isFirstLegend(child)) return true;
        }
        return false;
    }

    private static boolean insideDisabledSelect(HtmlNode node) {
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) if (a instanceof HTMLSelectElement) return isDisabled(a);
        return false;
    }

    /** 親の子のうち最初の {@code legend} か（{@code legend} でない子には並びを読まずに答える）。 */
    private static boolean isFirstLegend(HtmlNode child) {
        if (!child.is(ElementRole.LEGEND)) return false;
        List<HtmlNode> siblings = child.parent().children();
        for (int i = child.indexInParent() - 1; i >= 0; i--) if (siblings.get(i).is(ElementRole.LEGEND)) return false;
        return true;
    }

    /** {@code container}（{@code fieldset}・{@code select}・{@code optgroup}）の無効が替わると、無効が替わり得る中の要素。費用は中の部品と選択肢の数に比例する。 */
    public static void forEachDisabledWith(HtmlNode container, Consumer<HtmlNode> action) {
        switch (container.tag) {
            case "fieldset" -> {
                for (HtmlNode c : container.children()) if (mayHoldControls(c) && !isFirstLegend(c)) visit(c, action);
            }
            case "select", "optgroup" -> walk(container, action);
            default -> { }
        }
    }

    /** 無効な {@code fieldset} の {@code legend} が出入りしたか並びが替わった: どれが最初かで無効が替わり得る、{@code legend} の中の要素。 */
    public static void forEachDisabledByLegend(HtmlNode fieldset, Consumer<HtmlNode> action) {
        if (!(fieldset instanceof HTMLFieldSetElement) || !declared(fieldset)) return;
        for (HtmlNode c : fieldset.children()) if (c.is(ElementRole.LEGEND)) walk(c, action);
    }

    // ------------------------------------------------------------------
    // 種類
    // ------------------------------------------------------------------

    /** 送信ボタンか（{@code <button>} の既定・{@code type=submit}・{@code type=image}。HTML §4.10.2）。 */
    public static boolean isSubmitButton(HtmlNode node) {
        if (node instanceof HTMLButtonElement b) return b.getType().equals("submit");
        return node instanceof HTMLInputElement i && (i.getType().equals("submit") || i.getType().equals("image"));
    }

    /** リセットボタンか（{@code type=reset} の {@code <button>}・{@code <input>}）。 */
    public static boolean isResetButton(HtmlNode node) {
        return node instanceof HTMLButtonElement b ? b.getType().equals("reset") : node instanceof HTMLInputElement i && i.getType().equals("reset");
    }

    /** 文字を打つ種類の {@code <input>} か（{@code readonly} が当てはまり、Enter の送信を妨げ、{@code :read-write} になる 12 種類。HTML §4.10.5.1）。 */
    public static boolean isTypedInto(HTMLInputElement input) {
        return switch (input.getType()) {
            case "hidden", "range", "color", "checkbox", "radio", "file", "submit", "image", "reset", "button" -> false;
            default -> true;
        };
    }

    /** {@code required} が当てはまる要素か（{@code select}・{@code textarea} と、いつも値を持つ種類・ボタン・{@code hidden} でない {@code input}）。 */
    public static boolean canBeRequired(HtmlNode node) {
        return switch (node.tag) {
            case "select", "textarea" -> true;
            case "input" -> node instanceof HTMLInputElement i && (isTypedInto(i) || switch (i.getType()) {
                case "checkbox", "radio", "file" -> true;
                default -> false;
            });
            default -> false;
        };
    }

    /** {@code <datalist>} の中か（中の部品は検証にも送信にも加わらない。HTML §4.10.8）。 */
    static boolean insideDatalist(HtmlNode node) {
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) if ("datalist".equals(a.tag)) return true;
        return false;
    }

    /** ラジオボタン {@code radio} の組（同じ木・同じ持ち主・同じ空でない名前。自分も含む。名前が無ければ自分だけ。HTML §4.10.5.1.16）。 */
    public static List<HtmlNode> radioGroup(HtmlNode radio) {
        String name = radio.getAttribute("name");
        return name == null || name.isEmpty() ? List.of(radio) : radioGroup(radio, name, formOf(radio));
    }

    /** {@code radio} の木の、名前が {@code name} で持ち主が {@code owner} のラジオボタン（無い名前なら空）。 */
    public static List<HtmlNode> radioGroup(HtmlNode radio, @Nullable String name, @Nullable HtmlNode owner) {
        if (name == null || name.isEmpty()) return List.of();
        return controlsIn(TreeOps.root(radio), c -> c.definition().control() == ControlKind.RADIO && name.equals(c.getAttribute("name"))
                && formOf(c) == owner);
    }

    /** 矢印で回る相手（木の順。自分も含む）: 組の仲間。名前の無いボタンは、組を作らないが、互いの間を回れる（Chrome と同じ）。 */
    public static List<HtmlNode> radioNeighbours(HtmlNode radio) {
        String name = radio.getAttributeOr("name", "");
        HtmlNode owner = formOf(radio);
        return controlsIn(TreeOps.root(radio), c -> c.definition().control() == ControlKind.RADIO && name.equals(c.getAttributeOr("name", "")) && formOf(c) == owner);
    }

    /** ラジオボタンの組を指す値（持ち主と名前。同じ木の中で比べる）。 */
    public record RadioGroup(@Nullable HtmlNode owner, String name) {}

    /** {@code node} の属す組（ラジオボタンでないか、名前が無ければ null）。 */
    @Nullable
    public static RadioGroup groupOf(HtmlNode node) {
        if (node.definition().control() != ControlKind.RADIO) return null;
        String name = node.getAttributeOr("name", "");
        return name.isEmpty() ? null : new RadioGroup(formOf(node), name);
    }

    /** {@code radio} を選ぶ前に、同じ組のほかのボタンの選択を外す。外したボタンを返す。 */
    public static List<HtmlNode> uncheckOthers(HtmlNode radio) {
        List<HtmlNode> unchecked = new ArrayList<>();
        for (HtmlNode other : radioGroup(radio)) {
            if (other == radio || !other.hasAttribute("checked")) continue;
            ControlState.capture(other);
            other.removeAttribute("checked");
            unchecked.add(other);
        }
        return unchecked;
    }

    /** 利用者か頁のコードが、いま {@code node} へフォーカスを移してよいか（文書の中にあり、不活性でも無効でもない）。 */
    public static boolean acceptsFocus(EventScope scope, DocumentState state, HtmlNode node) {
        return scope.shows(node) && !state.isInert(node) && !isDisabled(node);
    }

    // ------------------------------------------------------------------
    // 木の歩き方
    // ------------------------------------------------------------------

    /** 部品・選択肢・form・{@code fieldset} のタグの Bloom（{@link SelectorIndex}）。どれも含まない部分木には入らない。 */
    private static final long[] TAGS = Stream.concat(Stream.of("optgroup"), StandardElements.names(d -> d.formControl()
            || d.role() == ElementRole.FORM || d.role() == ElementRole.FIELDSET || d.role() == ElementRole.OPTION).stream())
            .mapToLong(SelectorIndex::nameBits).toArray();

    /** 部分木（自身を含む）に部品か form があり得るか（無ければ確実に無い）。 */
    public static boolean mayHoldControls(HtmlNode node) {
        long bloom = SelectorIndex.subtreeBloom(node);
        for (long tag : TAGS) if (SelectorIndex.mayContain(bloom, tag)) return true;
        return false;
    }

    /** {@code root} の子孫の部品・選択肢・form・{@code fieldset} を木の順に渡す。 */
    static void walk(HtmlNode root, Consumer<HtmlNode> action) {
        for (HtmlNode c : root.children()) if (mayHoldControls(c)) visit(c, action);
    }

    /** {@link #walk} を、{@code node} 自身から始める。 */
    static void visit(HtmlNode node, Consumer<HtmlNode> action) {
        if (canBeDisabled(node) || node.is(ElementRole.FORM)) action.accept(node);
        walk(node, action);
    }
}
