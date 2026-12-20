package io.github.bulixengine.ui.css;

import io.github.bulixengine.ui.Prop;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Java で定義する CSS のクラス（クラスのセレクタの規則と、入れ子の規則）。要素に {@link Prop} として渡すと、クラスを付け、規則を初めて
 * 使う文書へ構築したシートとして採用させる（{@link Document#setAdoptedStyleSheets}）。宣言は型付き（{@link Css} の関数）でも文字列でも
 * 書け、どちらも文書のシートと同じパーサーを通る。
 *
 * <pre>{@code
 * static final CssClass BTN = CssClass.of("btn", padding(px(9), px(16)), border(NONE), cursor(Cursor.POINTER));
 * static final CssClass CHIP = CssClass.of("chip", BTN, "border-radius: 999px",
 *         nested("&.active", background(ACCENT)), nested("&:hover", opacity(0.9)));
 *
 * button(CHIP, toggleClass("active", isActive), "Open")
 * }</pre>
 *
 * <p>規則はクラスのセレクタの詳細度で、採用の順（土台 → 派生）に並ぶので、派生側の宣言が土台に勝つ。同じ名前で別の規則を採用すると
 * {@link IllegalStateException}。同じ詳細度の宣言が 1 つの要素で競る所などは {@link CssCheck} が知らせる。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class CssClass implements Prop {

    private static final Pattern NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9_-]*");

    /** 規則 1 つ（セレクタ・{@code prop:value} の並び・宣言したプロパティ名・生の値のプロパティ名）。 */
    record Rule(String selector, List<String> declarations, List<String> properties, List<String> rawProperties) {}

    private final String name;
    private final List<CssClass> bases;
    private final List<Rule> rules;
    private final AdoptedRules adopted;

    private CssClass(String name, List<CssClass> bases, List<Rule> rules) {
        this.name = name;
        this.bases = bases;
        this.rules = rules;
        List<String> css = new ArrayList<>(rules.size());
        for (Rule r : rules) css.add(AdoptedRules.rule(r.selector(), r.declarations()));
        this.adopted = new AdoptedRules(name, css);
    }

    /**
     * @param name  クラス名（文書の中で一意に。英字で始まり英数字・{@code -}・{@code _}）
     * @param parts {@link Declaration}（型付きの宣言）・{@link String}（宣言の並びの文字列 {@code "gap: 8px; color: red"}）・
     *              {@link CssClass}（土台。要素に両方のクラスが付く）・{@link NestedRule}（{@link Css#nested}）
     */
    public static CssClass of(String name, Object... parts) {
        if (name == null || !NAME.matcher(name).matches()) throw new IllegalArgumentException("クラス名が不正: " + name);
        List<CssClass> bases = new ArrayList<>();
        List<Object> own = new ArrayList<>();
        List<Rule> nested = new ArrayList<>();
        for (Object part : parts) {
            switch (part) {
                case Declaration d -> own.add(d);
                case String s -> own.add(s);
                case CssClass base -> bases.add(base);
                case NestedRule n -> nested.add(rule(name, n.selector(name), n.parts()));
                case null -> throw new NullPointerException("'" + name + "' の部品に null");
                default -> throw new IllegalArgumentException("'" + name + "' に渡せない部品: " + part.getClass().getName());
            }
        }
        List<Rule> rules = new ArrayList<>();
        if (!own.isEmpty()) rules.add(rule(name, "." + name, own));
        rules.addAll(nested);
        return new CssClass(name, List.copyOf(bases), List.copyOf(rules));
    }

    private static Rule rule(String owner, String selector, List<Object> parts) {
        List<String> decls = new ArrayList<>();
        List<String> props = new ArrayList<>();
        List<String> raw = new ArrayList<>();
        for (Object p : parts) {
            if (p instanceof Declaration d) {
                decls.add(d.toRule(owner));
                props.add(d.property());
                if (d.isRaw()) raw.add(d.property());
            } else {
                String text = (String) p;
                if (text.indexOf('{') >= 0 || text.indexOf('}') >= 0) {
                    throw new IllegalArgumentException("'" + owner + "' の宣言の文字列に { } は書けない（入れ子は Css.nested）: " + text);
                }
                for (String one : text.split(";")) {
                    int colon = one.indexOf(':');
                    if (one.isBlank()) continue;
                    if (colon <= 0) throw new IllegalArgumentException("'" + owner + "' の宣言が読めない（prop: value の形）: " + one.strip());
                    decls.add(one.strip());
                    props.add(one.substring(0, colon).strip().toLowerCase(java.util.Locale.ROOT));
                }
            }
        }
        return new Rule(selector, List.copyOf(decls), List.copyOf(props), List.copyOf(raw));
    }

    /** クラス名。 */
    public String className() {
        return name;
    }

    /** 規則を文書へ採用させ（初回だけ）、要素にクラスを付ける。土台のクラスも同じように付ける。 */
    @Override
    public void apply(@NotNull Element element) {
        adopt(element.getOwnerDocument());
        addClasses(element);
    }

    private void addClasses(Element element) {
        for (CssClass base : bases) base.addClasses(element);
        element.getClassList().add(name);
    }

    /** このクラスと土台の規則を、土台から順に文書へ採用させる。 */
    public void adopt(Document document) {
        Objects.requireNonNull(document, "document");
        for (CssClass base : bases) base.adopt(document);
        adopted.adopt(document);
    }

    List<CssClass> bases() {
        return bases;
    }

    List<Rule> rules() {
        return rules;
    }

    /** このクラスか、その土台のどれかが {@code other} か。 */
    boolean extendsOrIs(CssClass other) {
        if (this == other) return true;
        for (CssClass b : bases) if (b.extendsOrIs(other)) return true;
        return false;
    }

    @Override
    public String toString() {
        return "CssClass(" + name + ")";
    }
}
