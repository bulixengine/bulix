package io.github.bulixengine.core.l2_document.dom;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;

/**
 * {@code data-if}・{@code data-show}・{@code data-class} の条件を読み解いた物（不変）: {@code 名前}（空・{@code 0}・{@code false} でない）・
 * {@code !名前}・{@code 名前 比較 字句}（両辺が数なら数として比べる）。右辺は名前としては読まない。
 *
 * @param operator 比較の演算子（無ければ null で、{@code operand} も null）
 */
record BindingCondition(String key, boolean not, @Nullable String operator, @Nullable String operand) {
    private static final Pattern COMPARISON = Pattern.compile("^([a-zA-Z0-9_.-]+)\\s*(==|!=|>=|<=|>|<)\\s*(.+)$");

    /** {@code expr} を読み解く（空なら null）。 */
    @Nullable
    static BindingCondition of(String expr) {
        String e = expr.trim();
        if (e.isEmpty()) return null;
        Matcher m = COMPARISON.matcher(e);
        if (m.matches()) return new BindingCondition(m.group(1), false, m.group(2), m.group(3).trim().replaceAll("^['\"]+|['\"]+$", ""));
        return e.startsWith("!") ? new BindingCondition(e.substring(1).trim(), true, null, null) : new BindingCondition(e, false, null, null);
    }

    /** 成り立つか（値がまだ無ければ null）。 */
    @Nullable
    Boolean in(Scope scope) {
        String value = scope.get(key);
        if (value == null) return null;
        if (operator == null) return not != (!value.isEmpty() && !"false".equalsIgnoreCase(value) && !"0".equals(value));
        int order;
        try {
            double left = Double.parseDouble(value), right = Double.parseDouble(operand);
            if (operator.equals("==")) return Math.abs(left - right) < 1e-6;
            if (operator.equals("!=")) return Math.abs(left - right) >= 1e-6;
            order = Double.compare(left, right);
        } catch (NumberFormatException e) {
            order = value.compareTo(operand);
        }
        return switch (operator) {
            case "==" -> order == 0;
            case "!=" -> order != 0;
            case ">" -> order > 0;
            case ">=" -> order >= 0;
            case "<" -> order < 0;
            default -> order <= 0;
        };
    }
}
