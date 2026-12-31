package io.github.bulixengine.core.l2_document.css.property_values.grid_template;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code grid-template-areas} の算出値（CSS Grid 2 §7.3。BX-310 ①）: 行ごとの升の名前と、名前付きの領域の矩形。
 *
 * <p>何が壊れていたか: 以前は文字列のまま持ち、グリッドを組むたびにレイアウトが引用符を探して空白で切っていた（決定 DB。§1.4 ①）。
 * 空白だけで切るので {@code "a.b"} を 1 つの名前にしていた（§7.3.1 では名前の文字の並び・{@code .} の並び・それ以外の 3 つの字句）。
 * 字句はスタイルを組むときに 1 回だけ読み、領域の矩形もそのときに求める。行の升の数が揃わない・領域が矩形でない値は無効（null。初期値の
 * {@code none}）。</p>
 *
 * @param text    算出値の書き方（{@link #cssText()}）
 * @param rows    行の数
 * @param columns 列の数
 * @param areas   名前付きの領域（現れた順）
 */
public record GridAreas(String text, int rows, int columns, List<Area> areas) {

    /** 名前付きの領域: 行と列の始点（0 始まり）と終点（含まない）。 */
    public record Area(String name, int rowStart, int colStart, int rowEnd, int colEnd) { }

    /** 字句を読む。{@code none} は空、無効な値は null。 */
    public static GridAreas parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static GridAreas parse(String value, List<CssSyntax.ComponentValue> values) {
        if (value == null) return null;
        values = CssSyntax.trim(CssSyntax.valuesOf(value, values));
        String text = value.trim();
        if (values.size() == 1 && CssSyntax.tokenOf(values.getFirst()) instanceof CssSyntax.Token t && t.isIdent("none")) {
            return new GridAreas(text, 0, 0, List.of());
        }
        List<String[]> rows = new ArrayList<>();
        for (CssSyntax.ComponentValue v : values) {
            if (CssSyntax.isWhitespace(v)) continue;
            CssSyntax.Token t = CssSyntax.tokenOf(v);
            if (t == null || t.type() != CssSyntax.Type.STRING) return null;
            String[] cells = cells(t.value());
            if (cells == null || cells.length == 0 || !rows.isEmpty() && cells.length != rows.getFirst().length) return null;
            rows.add(cells);
        }
        if (rows.isEmpty()) return null;
        Map<String, int[]> bounds = new LinkedHashMap<>();
        for (int r = 0; r < rows.size(); r++) {
            String[] cells = rows.get(r);
            for (int c = 0; c < cells.length; c++) {
                if (cells[c] == null) continue;
                int[] b = bounds.computeIfAbsent(cells[c], k -> new int[]{Integer.MAX_VALUE, Integer.MAX_VALUE, -1, -1});
                b[0] = Math.min(b[0], r);
                b[1] = Math.min(b[1], c);
                b[2] = Math.max(b[2], r + 1);
                b[3] = Math.max(b[3], c + 1);
            }
        }
        List<Area> areas = new ArrayList<>(bounds.size());
        for (var e : bounds.entrySet()) {
            int[] b = e.getValue();
            for (int r = b[0]; r < b[2]; r++) { // 矩形でない領域は無効（§7.3）
                for (int c = b[1]; c < b[3]; c++) if (!e.getKey().equals(rows.get(r)[c])) return null;
            }
            areas.add(new Area(e.getKey(), b[0], b[1], b[2], b[3]));
        }
        return new GridAreas(text, rows.size(), rows.getFirst().length, List.copyOf(areas));
    }

    /** 1 行の文字列を升へ分ける（§7.3.1）。名前の無い升（{@code .} の並び）は null、字句に無い文字があれば全体が null。 */
    private static String[] cells(String row) {
        List<String> out = new ArrayList<>();
        int i = 0, n = row.length();
        while (i < n) {
            char c = row.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f') {
                i++;
            } else if (c == '.') {
                while (i < n && row.charAt(i) == '.') i++;
                out.add(null);
            } else if (nameChar(c)) {
                int from = i;
                while (i < n && nameChar(row.charAt(i))) i++;
                out.add(row.substring(from, i));
            } else {
                return null;
            }
        }
        return out.toArray(new String[0]);
    }

    private static boolean nameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == '_' || c >= 0x80;
    }

    /** 算出値の書き方（宣言の書き方のまま）。 */
    public String cssText() {
        return text;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof GridAreas g && g.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }
}
