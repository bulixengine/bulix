package io.github.bulixengine.cssgen;

import java.util.ArrayList;
import java.util.List;

/**
 * CSS プロパティ 1 つの宣言（BX-316。計画書 §1.3 決定 CQ）。{@link PropertySpecs} が並べ、{@link CssSourceGen} がここから
 * 登録表・名前と添字の定数・型付きスタイル群・公開の型付き API を生成する。値はエンジンの型を参照しない（このソースの集合はエンジンより
 * 先にコンパイルする）ので、エンジンの型・式は Java のソースの断片（文字列）で持ち、生成したソースのコンパイルが確かめる。
 */
final class PropertySpec {

    /** 値の型（エンジンの {@code PropertyRegistry.ValueType} と同じ名前）。 */
    enum ValueType { LENGTH, LENGTH_PERCENTAGE, NUMBER, INTEGER, COLOR, KEYWORD, TIME, STRING, LIST, OTHER }

    /** 値が変わったときの無効化（{@code PropertyRegistry.Invalidation}）。 */
    enum Invalidation { LAYOUT, PAINT }

    /** 算出値を持つ型付きスタイル群（{@code Style} の欄 1 つ）。 */
    enum Group {
        INHERITED("InheritedStyle", "inherited"), BOX_GEOM("BoxGeomStyle", "box"), VISUAL("VisualStyle", "visual"),
        FLEX_GRID("FlexGridStyle", "flexGrid"), TABLE("TableStyle", "table"), RARE("RareStyle", "rare"),
        INHERITED_PAINT("InheritedPaintStyle", "inheritedPaint");

        final String cls;
        final String styleField;

        Group(String cls, String styleField) {
            this.cls = cls;
            this.styleField = styleField;
        }

        boolean inheritable() {
            return this == INHERITED || this == INHERITED_PAINT;
        }
    }

    /** 公開の型付き API（{@code api.ui.css.Css}）の中の関数の節（生成した {@code Css} の見出しの順）。 */
    enum Api {
        BOX("箱"), BORDER("ボーダー"), VISUAL("見た目"), FLEX_GRID("flex・grid"), TEXT("文字"), OTHER("その他");

        final String heading;

        Api(String heading) {
            this.heading = heading;
        }
    }

    /** 群の中での持ち方。{@link #AUTO} は値の型から決める（長さ・数・色・キーワード・文字列）。 */
    /** 算出値の持ち方。{@code VALUE} は {@link #valueType} の不変の値（字句を 1 回だけ解く。BX-317B）。 */
    enum Storage { AUTO, TEXT, VALUE, FONT_SIZE, FONT_WEIGHT, LINE_HEIGHT }

    /** 公開 API の関数 1 つ（引数の並びと、{@code Declaration} へ渡す値の式）。 */
    record ApiFn(String params, String valueExpr, boolean sides) {}

    final String name;
    String initial;
    boolean inherited;
    ValueType type;
    boolean animatable;
    Invalidation invalidation;
    final List<String> longhands = new ArrayList<>();
    /** ショートハンドの展開器（{@code Function<ParsedValue, Map<String, ParsedValue>>} の式）。null の展開しないショートハンドは文字列で持つ。 */
    String expander;
    /** キーワードだけを取るプロパティのエンジンの列挙（{@code core.l2_document.css.keyword_types} からの名前。例 {@code CssKeywords.Clear}）。 */
    String engineEnum;
    /** 公開 API の列挙名と値（エンジンの列挙を持たないキーワードのプロパティ）。 */
    String apiEnum;
    List<String> apiKeywords;
    /** 明示の公開 API の関数。空なら型から決める。 */
    final List<ApiFn> apiFns = new ArrayList<>();
    Group layoutGroup;
    Api api;
    Storage storage = Storage.AUTO;
    /**
     * {@link Storage#VALUE} の型（{@code core.l2_document.css.keyword_types} の単純名か、{@code core.l2_document.css} の型なら {@code css.} を前に付けた名前。
     * {@code static parse(String)}・{@code cssText()} を持つ）。
     */
    String valueType;
    /** {@link #valueType} の字句を読む static メソッドの名前（既定 {@code parse}。同じ型を文法の違うプロパティが持つとき。BX-323A）。 */
    String valueParser = "parse";
    /** 算出で長さとして解かない（文字列・名前・URL を持つ）。 */
    boolean opaque;
    /** 描画だけのプロパティだが、レイアウトが読む（レイアウトに効く群に置く）。 */
    boolean readByLayout;
    /** 解析のときの受理（{@code Predicate<String>} の式）と、受理した字句の正規化（{@code UnaryOperator<String>} の式）。 */
    String validator;
    String normalizer;
    /**
     * 値の文法（CSS の値定義の記法。CSS Values 4 §2。BX-317A）。解析のときに値がこれに合わなければ宣言を捨てる。null は文法を
     * 宣言していない（型とキーワードの一般の規則だけで受ける）。ショートハンドの文法は、展開器が分けたロングハンドの値もそれぞれの文法で見る。
     */
    String syntax;
    /**
     * 論理プロパティ（CSS Logical 1。BX-318A）の物理への写像（{@code LogicalMapping.Mapping} の式）。null は物理のプロパティか、論理の
     * ショートハンド。論理のプロパティは算出値を持たず（群の欄が無い）、算出の前に {@code writing-mode}・{@code direction} で物理へ写す。
     */
    String logical;
    /** 論理プロパティの添字の範囲（登録の末尾にまとめる。カスケードの作業表は別の小さな配列に持つ）に置くか。 */
    boolean logicalRange;
    /**
     * 描画の側（{@code MotionCurve}）が補間するチャネル（{@code AnimationSpec} の {@code CH_*} の定数名）。null は論理の側
     * （{@code StyleAnimator}）が補間する。遷移の対象（{@code transition-property}）・キーフレームの読み分け・二重に動かさない線引きが
     * この 1 つの表を引く（BX-318B）。
     */
    String channel;
    /**
     * 色の値（{@code COLOR}）が {@code currentcolor} のほかに取る語（{@code outline-color} の {@code auto}。BX-328）。算出値はその語で、
     * 描くときは {@code currentcolor} と同じに要素の色を使う。null は語を取らない。
     */
    String colorKeyword;
    /** 定義した節（生成物の注釈に出す）。 */
    final String section;

    PropertySpec(String name, String section) {
        this.name = name;
        this.section = section;
    }

    boolean isShorthand() {
        return !longhands.isEmpty();
    }

    /** 型付きの群に値を持つか（展開されて消えるショートハンドは持たない。展開器の無いショートハンドは文字列で持つ）。 */
    boolean hasGroupField() {
        return !logicalRange && (!isShorthand() || expander == null);
    }

    boolean paintOnly() {
        return invalidation == Invalidation.PAINT;
    }

    /**
     * 算出値を持つ群。描画だけの値は描画の群へ（継承するものは {@code InheritedPaintStyle}）、継承する値は {@code InheritedStyle}、
     * 残りは節で決めたレイアウトの群。描画だけの変化はレイアウトの群の参照を変えないので、前回のレイアウトの入力の木をそのまま使える。
     */
    Group group() {
        if (paintOnly() && !readByLayout) return inherited ? Group.INHERITED_PAINT : Group.VISUAL;
        if (inherited) return Group.INHERITED;
        if (layoutGroup == null) throw new IllegalStateException(name + ": レイアウトの群が決まっていない");
        return layoutGroup;
    }

    // ---- 宣言の修飾（PropertySpecs の連鎖で使う）

    PropertySpec inherited() {
        inherited = true;
        return this;
    }

    PropertySpec animatable() {
        animatable = true;
        return this;
    }

    PropertySpec channel(String constant) {
        channel = constant;
        return this;
    }

    PropertySpec group(Group g) {
        layoutGroup = g;
        return this;
    }

    PropertySpec api(Api a) {
        api = a;
        return this;
    }

    PropertySpec apiFn(String params, String valueExpr) {
        apiFns.add(new ApiFn(params, valueExpr, false));
        return this;
    }

    /** 1〜4 個の辺の値を取る関数（{@code CssValues.sides}）。 */
    PropertySpec apiSides(String type) {
        apiFns.add(new ApiFn(type, null, true));
        return this;
    }

    PropertySpec apiKeywords(String enumName, String... values) {
        apiEnum = enumName;
        apiKeywords = List.of(values);
        return this;
    }

    /**
     * 算出値を型 {@code type}（{@code core.l2_document.css.keyword_types}）の不変の値で持つ。宣言が無い・解けないなら null。{@code Type::method} は読む
     * メソッドを選ぶ（{@code translate}・{@code rotate}・{@code scale} は変形の列の型を別の文法で読む。BX-323A）。
     */
    PropertySpec typed(String type) {
        storage = Storage.VALUE;
        int at = type.indexOf("::");
        valueType = at < 0 ? type : type.substring(0, at);
        valueParser = at < 0 ? "parse" : type.substring(at + 2);
        return this;
    }

    PropertySpec stored(Storage s) {
        storage = s;
        return this;
    }

    PropertySpec opaque() {
        opaque = true;
        return this;
    }

    PropertySpec readByLayout() {
        readByLayout = true;
        return this;
    }

    /** 色の語（{@link #colorKeyword}）。 */
    PropertySpec colorKeyword(String keyword) {
        colorKeyword = keyword;
        return this;
    }

    /** 値の文法（{@link #syntax}）。 */
    PropertySpec syntax(String grammar) {
        syntax = grammar;
        return this;
    }

    PropertySpec validator(String predicate, String normalize) {
        validator = predicate;
        normalizer = normalize;
        return this;
    }
}
