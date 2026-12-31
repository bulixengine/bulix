package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;

/** 登録済み CSS プロパティ名 → 固定添字（{@code StyleTable}・{@code CompiledDeclarations} 用）。 */
public final class PropertyIds {
    public static final int NONE = -1;
    private static final String[] NAMES, KEYS, INITIALS;
    /** 添字ごとの、キーワードの初期値を解いた値（{@code StyleReader#keyword} が名前で登録表を引き直さない）。 */
    private static final Object[] INITIAL_KEYWORDS;
    private static final int[] HASHES, VALS;
    private static final int MASK;
    public static final boolean[] PAINT_ONLY, INHERITED, SHORTHAND;
    static {
        var all = PropertyRegistry.all();
        int n = all.size();
        // 添字の定数（CssPropertyIndex）は宣言の表の登録の順の通し番号として生成する（BX-316）。ここで振る番号と同じ順・同じ数
        if (n != CssPropertyIndex.COUNT) throw new IllegalStateException("登録表と添字の定数の数が違う: " + n + " != " + CssPropertyIndex.COUNT);
        String[] names = new String[n];
        int cap = Integer.highestOneBit(Math.max(8, n * 4 - 1)) << 1;
        String[] keys = new String[cap];
        int[] hashes = new int[cap], vals = new int[cap];
        int id = 0;
        for (PropertyRegistry.Property p : all) {
            String name = p.name();
            int h = name.hashCode(), at = (h ^ (h >>> 16)) & (cap - 1);
            while (keys[at] != null) at = (at + 1) & (cap - 1);
            keys[at] = name; hashes[at] = h; vals[at] = id; names[id++] = name;
        }
        NAMES = names; KEYS = keys; HASHES = hashes; VALS = vals; MASK = cap - 1;
        PAINT_ONLY = new boolean[n]; INHERITED = new boolean[n];
        SHORTHAND = new boolean[n]; INITIALS = new String[n]; INITIAL_KEYWORDS = new Object[n];
        for (int k = 0; k < n; k++) {
            PropertyRegistry.Property p = PropertyRegistry.get(names[k]);
            PAINT_ONLY[k] = PropertyRegistry.isPaintOnly(names[k]);
            INHERITED[k] = PropertyRegistry.isInherited(names[k]);
            SHORTHAND[k] = p != null && p.isShorthand();
            INITIALS[k] = p != null ? p.initial() : null;
            INITIAL_KEYWORDS[k] = p != null && p.keywords() != null ? parseKeyword(p.keywords(), p.initial()) : null;
        }
    }
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object parseKeyword(Class<?> type, String value) {
        return io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.parse((Class) type, value);
    }
    public static int count() { return NAMES.length; }
    public static int of(String name) {
        if (name == null) return NONE;
        int h = name.hashCode(), at = (h ^ (h >>> 16)) & MASK;
        while (true) {
            String k = KEYS[at];
            if (k == null) return NONE;
            if (HASHES[at] == h && k.equals(name)) return VALS[at];
            at = (at + 1) & MASK;
        }
    }
    public static String name(int id) { return NAMES[id]; }

    /** 初期値の字句。 */
    public static String initial(int id) { return INITIALS[id]; }

    /** キーワードだけを値に取るプロパティの初期値（型付き。そうでなければ null）。 */
    public static Object initialKeyword(int id) { return INITIAL_KEYWORDS[id]; }
}
