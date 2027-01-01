package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * CSS プロパティの知識を引く口（設計の軸 5）。
 *
 * 初期値・継承の有無・値の型・アニメーション可否・無効化種別（paint / layout）・ショートハンドの展開・算出で長さとして
 * 解かないか・解析のときの受理を、プロパティごとに 1 回だけ宣言する。宣言の出所は {@code core/src/main/generators/css_properties} の
 * {@code PropertySpecs}（BX-316。計画書 §1.3 決定 CQ）で、ビルド（{@code :core:generateCssSources}）がそこから登録表の中身
 * （{@code PropertyTable}）・名前と添字の定数・型付きスタイル群・公開の型付き API を生成する。プロパティを足すのは宣言の表だけ。
 *
 * <p>ここに無いプロパティも算出スタイルには残る（読み手がいれば効く）。扱いは
 * 「継承しない・初期値不明・変化したら再レイアウト」で、従来の既定と同じ。
 */
public final class PropertyRegistry {

    /** 値が変わったときに必要な無効化。 */
    public enum Invalidation {
        /** 寸法・配置・折り返しに効くので measure / layout からやり直す。 */
        LAYOUT,
        /** 既存の箱のまま描き直すだけで済む。 */
        PAINT
    }

    /** 値の型（算出値の解き方を選ぶための分類）。 */
    public enum ValueType {
        LENGTH, LENGTH_PERCENTAGE, NUMBER, INTEGER, COLOR, KEYWORD, TIME, STRING, LIST, OTHER
    }

    /**
     * 1 つのプロパティの宣言。
     *
     * @param initial   初期値。UA に依存して決まらないもの（{@code font-family} など）は null
     * @param longhands ショートハンドなら直下のロングハンド（宣言順）。ロングハンドなら空
     * @param expander  ショートハンドの値をロングハンドの値に分ける関数。null のショートハンドは
     *                  読み手がショートハンドの文字列を直接読む（{@code transition} など）
     * @param keywords  キーワードだけを値に取るプロパティの値の型（{@link CssKeywords} の enum）。そうでなければ null
     * @param opaque    算出で長さとして解かない（文字列・名前・URL を持つ）か
     * @param validator 解析のときに値を受け取るか（null なら型とキーワードの一般の規則だけ）
     * @param normalizer 受け取った字句を表に入れる前に整える関数（null なら字句のまま）
     * @param grammar   値の文法（CSS の値定義の記法。BX-317A）。null は文法を宣言していない
     */
    public record Property(String name, String initial, boolean inherited, ValueType type,
                           boolean animatable, Invalidation invalidation,
                           List<String> longhands, Function<ParsedValue, Map<String, ParsedValue>> expander,
                           Class<? extends Enum<?>> keywords, boolean opaque,
                           Predicate<String> validator, UnaryOperator<String> normalizer, ValueGrammar grammar) {
        public boolean isShorthand() {
            return !longhands.isEmpty();
        }

        /**
         * ショートハンドの字句 {@code value} を直下のロングハンド（とショートハンド）の字句へ分ける（字句しか無い入口: CSSOM・補間の
         * 宣言の組・試験。字句を 1 回だけ読む）。展開器が無いか読めなければ空。
         */
        public Map<String, String> expandText(String value) {
            if (expander == null || value == null) return Map.of();
            Map<String, ParsedValue> parts = expander.apply(ParsedValue.parse(value));
            Map<String, String> out = new LinkedHashMap<>(parts.size() * 2);
            for (Map.Entry<String, ParsedValue> e : parts.entrySet()) out.put(e.getKey(), e.getValue() == null ? null : e.getValue().text());
            return out;
        }
    }

    private static final Map<String, Property> PROPERTIES = new LinkedHashMap<>();

    static {
        // 中身は宣言の表（core/src/main/generators/css_properties の PropertySpecs）からビルドが生成する PropertyTable（BX-316。決定 CQ）
        for (Property p : PropertyTable.properties()) {
            if (PROPERTIES.put(p.name(), p) != null) throw new IllegalStateException("プロパティの二重登録: " + p.name());
        }
        // 文法は最初の照合で読む（ValueGrammar#lazy）。全ての文法が読めて参照が分かることは、起動のたびではなく
        // ValueGrammarTest#everyDeclaredGrammarParsesAndResolvesItsReferences が確かめる（BX-327。以前は初期化で 301 件を読んで確かめた）
    }

    /** 文法 {@code g}（{@code owner} の）が参照する名前がどれも分かるか。分からなければ例外（表の検査。{@code ValueGrammarTest}）。 */
    static void checkReferences(String owner, ValueGrammar g) {
        g.references(t -> {
            boolean ok = t.property() ? PROPERTIES.containsKey(t.name()) && PROPERTIES.get(t.name()).grammar() != null
                    : ValueTypes.known(t.name());
            if (!ok) throw new IllegalStateException(owner + " の文法が知らない名前を参照している: " + t.name());
        });
    }

    private PropertyRegistry() {}

    /** 登録済みのプロパティ。未登録なら null。 */
    public static Property get(String name) {
        return PROPERTIES.get(name);
    }

    /**
     * 宣言 {@code name: value} を受け取るか（解析のときの棄却と同じ判定。CSSOM の {@code setProperty}・{@code style} 属性の
     * 宣言の組が使う。BX-317A）。{@code --*} は何でも受け取る。知らない名前は受け取らない。{@code name} は小文字で渡す。
     */
    public static boolean acceptsDeclaration(String name, String value) {
        if (name == null || value == null) return false;
        if (name.startsWith("--")) return true;
        return PROPERTIES.containsKey(name) && DeclarationCheck.accepts(name, value);
    }

    public static Collection<Property> all() {
        return Collections.unmodifiableCollection(PROPERTIES.values());
    }

    /**
     * 描画の側（{@code MotionCurve}）が補間するチャネル（{@code AnimationSpec.CH_*} のビット。ショートハンドはロングハンドの和）。論理の側
     * （{@code StyleAnimator}）が補間するプロパティ・未登録の名前は 0。遷移の対象（{@code transition-property}）・{@code @keyframes} の読み分け・
     * 二重に動かさない線引きがこの 1 つの表（宣言の表の {@code .channel}）を引く（BX-318B。以前は 3 箇所に別々の名前の一覧があった）。
     */
    public static int motionChannel(String name) {
        return name == null ? 0 : motionChannel(name, 0, name.length());
    }

    /** {@link #motionChannel(String)} の、{@code s} の {@code start} から {@code len} 文字の名前（大文字小文字を区別しない。切り出さない）。 */
    public static int motionChannel(String s, int start, int len) {
        String[] names = PropertyRelations.CHANNEL_NAMES;
        for (int i = 0; i < names.length; i++) {
            String n = names[i];
            if (n.length() == len && n.regionMatches(true, 0, s, start, len)) return PropertyRelations.CHANNEL_BITS[i];
        }
        return 0;
    }

    /**
     * 宣言の組 {@code decls}（{@code @keyframes} の 1 段など）のロングハンド {@code longhand} の値。直に書いていなければ、それを直に含む
     * ショートハンドを展開した値（{@code background: red} の {@code background-color}）。どちらも無ければ null（BX-318B）。
     */
    public static String longhandValue(Map<String, String> decls, String longhand) {
        String direct = decls.get(longhand);
        if (direct != null) return direct;
        for (Map.Entry<String, String> e : decls.entrySet()) {
            Property p = PROPERTIES.get(e.getKey());
            if (p == null || !p.isShorthand() || p.expander() == null || !p.longhands().contains(longhand)) continue;
            String v = p.expandText(e.getValue()).get(longhand);
            if (v != null) return v;
        }
        return null;
    }

    /** 継承するプロパティか。未登録のものは継承しない。 */
    public static boolean isInherited(String name) {
        Property p = PROPERTIES.get(name);
        return p != null && p.inherited();
    }

    /**
     * 値の変化が再描画だけで済むか。未登録のものは再レイアウトが要るとみなす
     * （効くかどうか分からない値で寸法を古いままにしないため）。
     */
    public static boolean isPaintOnly(String name) {
        Property p = PROPERTIES.get(name);
        return p != null && p.invalidation() == Invalidation.PAINT;
    }

    /** キーワードだけを値に取るプロパティの初期値（型つき）。そのプロパティが {@code type} で宣言されていなければ例外。 */
    public static <E extends Enum<E> & CssKeywords.Keyword> E initialKeyword(String name, Class<E> type) {
        Property p = PROPERTIES.get(name);
        if (p == null || p.keywords() != type) {
            throw new IllegalArgumentException(name + " は " + type.getSimpleName() + " のキーワードではありません");
        }
        return CssKeywords.parse(type, p.initial());
    }

    /** 初期値。未登録か UA 依存なら null。 */
    public static String initialValue(String name) {
        Property p = PROPERTIES.get(name);
        return p != null ? p.initial() : null;
    }

    /**
     * ショートハンドが最終的に設定するプロパティすべて（入れ子のショートハンドを含む）。
     * カスケードで「後のショートハンドが先のロングハンドを上書きする」のに使う。
     */
    public static Set<String> subproperties(String shorthand) {
        Set<String> cached = SUBPROPERTIES.get(shorthand);
        return cached != null ? cached : Set.of();
    }

    /** カスケードが宣言ごとに引くので、登録の直後に 1 回だけ閉包を作っておく。 */
    private static final Map<String, Set<String>> SUBPROPERTIES = buildSubproperties();

    private static Map<String, Set<String>> buildSubproperties() {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        for (Property p : PROPERTIES.values()) {
            if (!p.isShorthand()) continue;
            Set<String> subs = new LinkedHashSet<>();
            collectSubproperties(p.name(), subs);
            out.put(p.name(), Collections.unmodifiableSet(subs));
        }
        return out;
    }

    private static void collectSubproperties(String name, Set<String> out) {
        Property p = PROPERTIES.get(name);
        if (p == null) return;
        for (String l : p.longhands()) {
            if (out.add(l)) collectSubproperties(l, out);
        }
    }

    /** {@code all} が触るプロパティ（ロングハンドすべて。{@code direction} は CSS の規定どおり除く）。 */
    public static List<String> allLonghands() {
        List<String> out = new ArrayList<>();
        for (Property p : PROPERTIES.values()) {
            if (!p.isShorthand() && resetByAll(PropertyIds.of(p.name()))) out.add(p.name());
        }
        return out;
    }

    /**
     * {@code all} が書き換えるプロパティか（CSS Cascade 5 §3.2: {@code direction}・{@code unicode-bidi} とカスタムプロパティは除く。
     * BX-318B。以前は {@code unicode-bidi} を登録しておらず、{@code direction} だけを 3 箇所で個別に除いていた）。
     */
    public static boolean resetByAll(int id) {
        return id != CssPropertyIndex.DIRECTION && id != CssPropertyIndex.UNICODE_BIDI;
    }

    /** 展開の順（入れ子のショートハンドが先）。{@code Shorthands} が添字の表を組むのに使う。 */
    public static List<String> expansionOrder() {
        return PropertyTable.EXPANSION_ORDER;
    }
}
