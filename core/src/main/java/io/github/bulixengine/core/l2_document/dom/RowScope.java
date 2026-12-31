package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.dom.node_tree.BoundRow;
import java.util.Collection;
import org.jetbrains.annotations.Nullable;

/**
 * 一覧の 1 行の値の表: {@code _index}（行の番号）、{@code 名前.項目の値}（{@code data-for}）、項目の値、外側の値、行の中の欄が決めた値の順に引く。値を写す
 * 間だけ作る。
 *
 * @param decided この仕事の間に、欄が値を決めた名前を足す先
 */
record RowScope(BoundRow row, Scope outer, Collection<String> decided) implements Scope {
    @Nullable
    @Override
    public String get(String key) {
        if (key.equals("_index")) return String.valueOf(row.index);
        String alias = row.alias, value = null;
        if (alias != null && key.length() > alias.length() && key.charAt(alias.length()) == '.' && key.startsWith(alias)) {
            value = row.item.get(key.substring(alias.length() + 1));
        }
        if (value == null) value = row.item.get(key);
        if (value == null) value = outer.get(key);
        return value != null ? value : row.fields.get(key);
    }

    @Override
    public void decide(String key, String value) {
        row.fields.put(key, value);
        decided.add(key);
    }
}
