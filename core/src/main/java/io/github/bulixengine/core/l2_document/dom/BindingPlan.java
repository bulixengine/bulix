package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBinding;
import io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;

/**
 * 1 つの節の束縛（書かれた字句の雛形と、束縛の属性）を読み解いた物（不変。BX-382）: 値を写す先の並び・読む値の名前の印・一覧の名前。節の束縛
 * （{@link NodeBinding#plan}）に付き、一覧の行の写しは雛形の節と同じ物を使う（行ごとに読み解かない）。
 *
 * <p>どの項目も同じ決まりで写す: 前に写した値から変わったときだけ、DOM の書き換えと同じ口で書く。前に写した後でスクリプトや利用者が書いた物は、束縛の値が
 * 変わるまで残る。</p>
 */
final class BindingPlan {
    private static final Pattern FOR = Pattern.compile("^([a-zA-Z0-9_]+)\\s+in\\s+([a-zA-Z0-9_.-]+)$");

    /** 写す先の種類: 文字・属性・インラインの style の宣言・欄の値・{@code hidden}・{@code display}・class の語。下の 3 つの値は {@code true} か {@code false}。 */
    private enum Kind { TEXT, ATTRIBUTE, STYLE, MODEL, PRESENT, SHOWN, CLASS }

    /** 値の決め方（決まらなければ null）。 */
    private interface Source {
        @Nullable
        String in(Scope scope);
    }

    /**
     * @param name 属性・宣言・値（{@link Kind#MODEL}）・class の語の名前（要らなければ null）
     * @param over 同じ所へ書く、先の項目（番号のビット。64 個を越えた分は重なってよい）。そこが書いたら、値が同じでも書き直す
     */
    private record Part(Kind kind, @Nullable String name, Source source, long over) {}

    private final Part[] parts;
    /** 読む値の名前の印の和（{@link SelectorIndex#nameBits}。一覧の名前も含む）。 */
    final long keys;
    /** {@code data-list}・{@code data-for} の一覧の名前（一覧でなければ null）と、その印・行の名前（無ければ null）。 */
    @Nullable
    final String list;
    final long listKey;
    @Nullable
    final String alias;

    private BindingPlan(Part[] parts, long keys, @Nullable String list, @Nullable String alias) {
        this.parts = parts;
        this.keys = keys;
        this.list = list;
        this.listKey = SelectorIndex.nameBits(list);
        this.alias = alias;
    }

    /** {@code n} の束縛 {@code b} を読み解く（一度だけ。何も結んでいなければ null）。 */
    @Nullable
    static BindingPlan of(HtmlNode n, NodeBinding b) {
        if (!b.bound()) return null;
        if (b.plan() instanceof BindingPlan p) return p;
        BindingPlan p = new Reader(n, b).read();
        b.plan(p);
        return p;
    }

    /** 節の雛形と属性を順に読む間の状態。雛形の項目が先頭に、{@link NodeBinding#template} の順で並ぶ。 */
    private static final class Reader {
        private final HtmlNode n;
        private final NodeBinding b;
        private final List<Part> parts = new ArrayList<>();
        private long keys;

        Reader(HtmlNode n, NodeBinding b) {
            this.n = n;
            this.b = b;
        }

        private void reads(String key) { keys |= SelectorIndex.nameBits(key); }

        private void add(Kind kind, @Nullable String name, Source source) {
            long over = 0;
            for (int i = 0; i < parts.size(); i++) if (covers(parts.get(i), kind, name)) over |= 1L << i;
            parts.add(new Part(kind, name, source, over));
        }

        /** 先の項目 {@code p} が、{@code kind} の項目の書く所へも書くか（属性を丸ごと書く項目は、その中の宣言・語も消す）。 */
        private boolean covers(Part p, Kind kind, @Nullable String name) {
            return p.kind == Kind.ATTRIBUTE ? p.name.equals(attributeOf(kind, name)) : p.kind == kind && Objects.equals(p.name, name);
        }

        /** 項目の書く属性（文字は null）。 */
        @Nullable
        private String attributeOf(Kind kind, @Nullable String name) {
            return switch (kind) {
                case TEXT -> null;
                case ATTRIBUTE -> name;
                case STYLE, SHOWN -> "style";
                case MODEL -> n.definition().checkable() ? "checked" : "value";
                case PRESENT -> "hidden";
                case CLASS -> "class";
            };
        }

        private void add(Kind kind, @Nullable String name, String key) {
            if (key.isEmpty()) return;
            reads(key);
            add(kind, name, scope -> scope.get(key));
        }

        private void add(Kind kind, @Nullable String name, @Nullable BindingCondition when) {
            if (when == null) return;
            reads(when.key());
            add(kind, name, scope -> {
                Boolean holds = when.in(scope);
                return holds != null ? holds.toString() : null;
            });
        }

        BindingPlan read() {
            for (int i = 0; i < b.templateCount(); i++) {
                TextTemplate t = TextTemplate.of(b.template(i), this::reads);
                String name = b.templateName(i);
                add(name == null ? Kind.TEXT : Kind.ATTRIBUTE, name, t::in);
            }
            String list = null, alias = null;
            if (b.declares()) {
                translated("data-i18n", Kind.TEXT, null);
                translated("data-i18n-placeholder", Kind.ATTRIBUTE, "placeholder");
                translated("data-i18n-title", Kind.ATTRIBUTE, "title");
                String model = attribute("data-model");
                if (!model.isEmpty()) add(Kind.MODEL, model, model);
                for (String part : attribute("data-bind").split(",")) bind(part.trim());
                add(Kind.PRESENT, null, BindingCondition.of(attribute("data-if")));
                add(Kind.SHOWN, null, BindingCondition.of(attribute("data-show")));
                for (String item : attribute("data-class").split(",")) {
                    int colon = item.indexOf(':');
                    if (colon > 0) add(Kind.CLASS, item.substring(0, colon).trim(), BindingCondition.of(item.substring(colon + 1)));
                }
                list = attribute("data-list");
                if (list.isEmpty()) {
                    list = attribute("data-for");
                    Matcher m = FOR.matcher(list);
                    if (m.matches()) {
                        alias = m.group(1);
                        list = m.group(2);
                    }
                }
                if (list.isEmpty()) list = null;
                else reads(list);
            }
            return new BindingPlan(parts.toArray(Part[]::new), keys, list, alias);
        }

        private String attribute(String name) { return n.getAttributeOr(name, "").trim(); }

        private void translated(String declaration, Kind kind, @Nullable String name) {
            String key = attribute(declaration);
            if (!key.isEmpty()) add(kind, name, scope -> TextTemplate.translate(key));
        }

        /** {@code data-bind} の 1 つ: {@code 名前}（文字）・{@code text:名前}・{@code style.宣言:名前}・{@code 属性:名前}。 */
        private void bind(String part) {
            int colon = part.indexOf(':');
            String target = colon > 0 ? part.substring(0, colon).trim() : "text", key = part.substring(colon > 0 ? colon + 1 : 0).trim();
            if ("text".equalsIgnoreCase(target)) add(Kind.TEXT, null, key);
            else if (target.startsWith("style.")) add(Kind.STYLE, target.substring("style.".length()).trim(), key);
            else add(Kind.ATTRIBUTE, target.toLowerCase(Locale.ROOT), key);
        }
    }

    /**
     * {@code n} に {@code scope} の値を写す。{@code again} なら、前に写した後で書き換わった物も今の値へ戻す（写す前に書き換わっていた雛形は、誰かが
     * 埋めた物なのでそのまま）。
     */
    void apply(HtmlNode n, NodeBinding b, Scope scope, boolean again) {
        long written = 0; // この回に書いた項目
        for (int i = 0; i < parts.length; i++) {
            Part p = parts[i];
            String was = b.shown(i);
            if (was == NodeBinding.LEFT) continue;
            String next = p.source.in(scope);
            if (p.kind == Kind.MODEL) next = modelValue(n, p.name, next, scope);
            if (next == null) continue;
            if (was == null && i < b.templateCount()) {
                was = b.template(i);
                if (!was.equals(value(p, n))) {
                    b.shown(i, parts.length, NodeBinding.LEFT);
                    continue;
                }
            }
            if ((again || (p.over & written) != 0 || !next.equals(was)) && !Objects.equals(next, value(p, n))) {
                write(p, n, b, next);
                written |= 1L << i;
            }
            b.shown(i, parts.length, next);
        }
    }

    /** {@code data-model} の値を欄の値の形にする。値がまだ無ければ、欄の書かれた値に決める（欄は変えないので null）。 */
    @Nullable
    private static String modelValue(HtmlNode n, String key, @Nullable String value, Scope scope) {
        boolean checkable = n.definition().checkable();
        if (value == null) {
            scope.decide(key, checkable ? Boolean.toString(n.hasAttribute("checked")) : n.getAttributeOr("value", n.getTextContent().trim()));
            return null;
        }
        return checkable ? Boolean.toString("true".equalsIgnoreCase(value) || "1".equals(value)) : value;
    }

    /** {@code n} の今の値。 */
    @Nullable
    private static String value(Part p, HtmlNode n) {
        return switch (p.kind) {
            case TEXT -> n.getTextContent();
            case ATTRIBUTE -> n.getAttribute(p.name);
            case STYLE -> Objects.requireNonNullElse(n.getStyleProperty(p.name), "");
            case MODEL -> n.definition().checkable() ? Boolean.toString(n.hasAttribute("checked")) : n.getAttribute("value");
            case PRESENT -> Boolean.toString(!n.hasAttribute("hidden"));
            case SHOWN -> Boolean.toString(!"none".equalsIgnoreCase(n.getStyleProperty("display")));
            case CLASS -> Boolean.toString(Arrays.stream(p.name.split("\\s+")).allMatch(n::hasClass));
        };
    }

    private static void write(Part p, HtmlNode n, NodeBinding b, String value) {
        boolean on = "true".equals(value);
        switch (p.kind) {
            case TEXT -> n.updateTextContent(value);
            case ATTRIBUTE -> n.setAttribute(p.name, value);
            case STYLE -> n.setStyleProperty(p.name, value);
            case MODEL -> {
                if (n.definition().checkable()) mark(n, "checked", on);
                else n.setAttribute("value", value);
            }
            case PRESENT -> mark(n, "hidden", !on);
            case SHOWN -> show(n, b, on);
            case CLASS -> {
                if (on) n.addClass(p.name);
                else n.removeClass(p.name);
            }
        }
    }

    private static void mark(HtmlNode n, String attribute, boolean present) {
        if (present) n.setAttribute(attribute, "true");
        else n.removeAttribute(attribute);
    }

    /**
     * 隠すときは今のインラインの display を節に覚え、現すときに戻す（{@code data-orig-display} があればその値。どちらも無ければ宣言を外して、シートの値に
     * 任せる）。
     */
    private static void show(HtmlNode n, NodeBinding b, boolean visible) {
        if (!visible) {
            b.display(n.getStyleProperty("display"));
            n.setStyleProperty("display", "none");
            return;
        }
        String given = n.getAttributeOr("data-orig-display", "").trim();
        n.setStyleProperty("display", given.isEmpty() ? b.display() : given);
        b.display(null);
    }
}
