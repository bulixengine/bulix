package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.selector_matching.PseudoType;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorMatcher;
import io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block.CompiledDeclarations;
import io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block.InlineDeclarations;
import io.github.bulixengine.core.l2_document.css.stylesheet.MatchedRules;
import io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block.PresentationalHints;
import io.github.bulixengine.core.l2_document.css.stylesheet.ScopeProximity;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.ContainerQuery;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.DerivedStyles;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleTable;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

import java.util.List;
import java.util.Map;

/**
 * カスケード（どの宣言が勝つか）と、その結果から算出スタイルを確定する段。
 *
 * プロパティごとの知識（継承・初期値・ショートハンド・無効化種別）は
 * {@link PropertyRegistry} が持ち、ここには置かない。
 *
 * カスケードの順は CSS Cascade 5 のとおり、重要度 → オリジン（UA / ユーザー / 作者）→ レイヤー →
 * 詳細度 → 出現順。通常の宣言は後ろほど強く、{@code !important} は反転する。
 * {@code revert} はオリジンを、{@code revert-layer} はレイヤーを 1 つ巻き戻す。
 */
public class StyleResolver {

    /** 指定状態参照先のもとで、継承・シート規則・インライン・!important をカスケード解決して返す。 */
    public static StyleTable resolveDeclarations(HtmlNode node, Style inheritedStyle, StyleSheet sheet, StateLookup stateLookup) { return resolveDeclarations(node, null, inheritedStyle, sheet, stateLookup); }
    public static StyleTable resolveDeclarations(HtmlNode node, Map<String, String> inheritedStyle, StyleSheet sheet, StateLookup stateLookup) { return resolveDeclarations(node, null, Style.ofMap(inheritedStyle), sheet, stateLookup); }

    /** 要素 {@code node} に掛かる規則と style 属性の組（照合。{@link #cascade} の入力。BX-289）。 */
    public static MatchedRules matchElement(HtmlNode node, StyleSheet sheet, StateLookup stateLookup) { return match(node, null, sheet, stateLookup, false); }

    /**
     * {@link #matchElement} に {@code @starting-style} の規則を加えた照合（前のスタイルの無い要素の遷移の始まり。CSS Transitions 2 §3.2。
     * BX-318B）。
     */
    public static MatchedRules matchStartingStyle(HtmlNode node, StyleSheet sheet, StateLookup stateLookup) { return match(node, null, sheet, stateLookup, true); }

    /** 照合の結果 {@code matched} を親 {@code parent} のもとで重ねた、要素 {@code node} の宣言の表（カスケード。BX-289）。 */
    public static StyleTable cascadeElement(MatchedRules matched, HtmlNode node, Style parent, StyleSheet sheet) { return cascade(matched, node, null, parent, sheet); }

    /**
     * 疑似要素の算出スタイル。要素と同じカスケード（詳細度・宣言順・{@code !important}・ショートハンドの展開・
     * {@code ValueComputer}）を通し、継承元は持ち主の要素の算出スタイル。
     *
     * 何が壊れていたか: 以前は初回のビルドだけで、一致したルールの宣言を詳細度を見ずに {@code putAll} で
     * 重ね、合成した {@code <span>} の {@code style} 属性に焼き込んでいた。再スタイルでは擬似要素のルールを
     * すべて読み飛ばしていたので、{@code :hover::after} の色や内容が状態に追従しなかった。焼き込んだ span は
     * 要素のルール（{@code span { ... }}）にも当たっていた。
     *
     * @param node                持ち主の要素
     * @param parentComputedStyle 持ち主の算出スタイル
     * @param in                  規則・状態・環境変数・単位の基準
     * @param animated            宣言に重ねる遷移・キーフレームの今の値（プロパティ → 値。{@code StyleAnimator#sample}。無ければ空。BX-329 ②）
     * @return 箱を作るなら算出スタイル。{@code ::before} / {@code ::after} は {@code content} が {@code none} / {@code normal}、
     *         または {@code display: none} なら null（CSS 2.2 §12.1）。{@code ::marker} / {@code ::placeholder} は
     *         規則が 1 つも掛からなければ null
     */
    static ComputedStyle resolvePseudoStyle(HtmlNode node, PseudoType type, ComputedStyle parentComputedStyle,
                                            GeneratedContentStyles.Inputs in, Map<String, String> animated) {
        if (!pseudoApplies(node, type, in.sheet(), parentComputedStyle)) return null;
        StyleTable raw = resolveDeclarations(node, type, parentComputedStyle.typed(), in.sheet(), in.lookup());
        if (!animated.isEmpty()) animated.forEach(raw::put);
        return pseudoFrom(raw, node, type, parentComputedStyle, in);
    }

    /**
     * {@code ::before}・{@code ::after} の {@code @starting-style} の規則を加えて解いたスタイル（初めて箱を作る疑似要素の遷移の始まり。
     * CSS Transitions 2 §3.2。BX-329 ④。以前は要素だけが始まりのスタイルを持ち、疑似要素は終点へ飛んだ）。当たる {@code @starting-style} の
     * 規則が無い・箱を作らないなら null。
     */
    static ComputedStyle resolveStartingPseudoStyle(HtmlNode node, PseudoType type, ComputedStyle parentComputedStyle,
                                                    GeneratedContentStyles.Inputs in) {
        StyleSheet sheet = in.sheet();
        if (!pseudoApplies(node, type, sheet, parentComputedStyle)) return null;
        MatchedRules withStarting = match(node, type, sheet, in.lookup(), true);
        if (withStarting.equals(match(node, type, sheet, in.lookup(), false))) return null; // @starting-style の規則が当たらない
        return pseudoFrom(cascade(withStarting, node, type, parentComputedStyle.typed(), sheet), node, type, parentComputedStyle, in);
    }

    /**
     * 疑似要素を解く前提（要素の持ち主・規則がある）。その疑似要素に掛かる規則が 1 つも無ければ、結果は無い（::before / ::after は
     * 生成されない。::marker / ::placeholder は継承だけで何も宣言されず null になる）。規則が 1 つも無い文書では、要素ごとにカスケードを
     * 解かない（リストの項目・入力欄ごとに 920 B の表を作っていた）。
     */
    private static boolean pseudoApplies(HtmlNode node, PseudoType type, StyleSheet sheet, ComputedStyle parentComputedStyle) {
        return node != null && type != null && sheet != null && parentComputedStyle != null && node.nodeType == NodeType.ELEMENT
                && !node.isPseudoNode() && pseudoRules(node, type, sheet);
    }

    /**
     * 疑似要素 {@code type} に掛かる規則があり得るか: 規則が 1 つでもあるか、UA の規則が引用符を出す {@code <q>} の {@code ::before} /
     * {@code ::after}（HTML §15.3.4。UA のスタイルシートに書くと、どの文書の要素も疑似要素のカスケードを解くことになるので、ここで補う。BX-345 ㉓）。
     */
    public static boolean pseudoRules(HtmlNode node, PseudoType type, StyleSheet sheet) {
        return sheet.index().hasPseudoRules(type) || uaContent(node, type) != null;
    }

    /** UA の規則が決める {@code content}（{@code q::before} / {@code q::after} の引用符。無ければ null）。 */
    private static String uaContent(HtmlNode node, PseudoType type) {
        if (!node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.QUOTE)) return null;
        return type == PseudoType.BEFORE ? "open-quote" : type == PseudoType.AFTER ? "close-quote" : null;
    }

    /** カスケードした疑似要素の表 {@code raw} の算出スタイル（{@code ::before}・{@code ::after} は箱を作らないなら null）。 */
    private static ComputedStyle pseudoFrom(StyleTable raw, HtmlNode node, PseudoType type, ComputedStyle parentComputedStyle,
                                            GeneratedContentStyles.Inputs in) {
        Style parent = parentComputedStyle.typed();
        if (type != PseudoType.BEFORE && type != PseudoType.AFTER) {
            // UA の ::marker の規則が決めるプロパティは、継いだ値と同じ宣言でも UA の値を退ける
            boolean overridesUa = false;
            if (type.marker()) for (String p : DerivedStyles.MARKER_UA) overridesUa |= raw.containsKey(p);
            if (!overridesUa && !declaresAnything(raw, parent)) return null;
            if (type.marker()) { // UA の ::marker の規則は作者の宣言より弱い（CSS Lists 3 付録 A。BX-345 ⑯。以前は作者の値を上書きした）
                for (String p : DerivedStyles.MARKER_UA) if (!raw.containsKey(p)) raw.put(p, DerivedStyles.markerUa(p, parent));
            }
            if (type == PseudoType.FIRST_LETTER) { // 行の中の箱（float なら浮動の箱）で、表示型と位置指定は効かない（CSS Pseudo 4 §3.6）
                raw.put(CssProperty.DISPLAY, "inline");
                raw.put(CssProperty.POSITION, "static");
            }
            return finishPseudo(raw, node, parent, parentComputedStyle.fontSizePx(), in);
        }

        if (!raw.containsKey(CssProperty.CONTENT)) { // content は継承しないので、宣言が無ければ none（q は UA の引用符）
            String ua = uaContent(node, type);
            if (ua == null) return null;
            raw.put(CssProperty.CONTENT, ua);
        }
        ComputedStyle computed = finishPseudo(raw, node, parent, parentComputedStyle.fontSizePx(), in);
        String content = computed.get(CssPropertyIndex.CONTENT);
        if (content == null) return null;
        content = content.trim();
        if (content.isEmpty() || content.equals("none") || content.equals("normal")) return null;
        if ("none".equals(computed.get(CssPropertyIndex.DISPLAY))) return null;
        return computed;
    }

    private static ComputedStyle finishPseudo(StyleTable raw, HtmlNode node, Style parent, float parentFontSize, GeneratedContentStyles.Inputs in) {
        // 疑似要素にとっては、持ち主の要素もコンテナになり得る（cqw などの基準）
        ContainerBox container = (in.lookup() != null ? in.lookup() : SelectorMatcher.STATIC_ATTRIBUTES).nearestSizeContainer(node);
        return finalizeComputedStyleOwned(raw, in.sheet(), in.env(), parent, parentFontSize, in.rootFontSize(), in.rootLineHeight(),
                in.viewportW(), in.viewportH(), container, in.glyphFonts());
    }

    /** 継承した値のほかに、規則が宣言した値が 1 つでもあるか。 */
    private static boolean declaresAnything(StyleTable raw, Style parent) {
        for (Map.Entry<String, String> e : raw.toMap().entrySet()) {
            String key = e.getKey();
            if (key.startsWith("--")) continue;
            if (!e.getValue().equals(parent.cssProperty(key))) return true;
            if (!PropertyRegistry.isInherited(key)) return true;
        }
        return false;
    }

    /**
     * 選択範囲の見た目（{@code ::selection}）。
     *
     * @param color           文字色（ARGB）。規則が無ければ null
     * @param backgroundColor 背景色（ARGB）。規則が無ければ null
     */
    public record SelectionStyle(Integer color, Integer backgroundColor) {
        public static final SelectionStyle NONE = new SelectionStyle(null, null);
    }

    /** ルールがこの対象（要素自身なら pseudo は null）に掛かるか。 */
    static boolean targets(StyleRule rule, PseudoType pseudo) {
        return rule.pseudoElement == pseudo;
    }

    /** 規則がいま掛かり得るか: {@code @media} が真で、{@code @container} の条件がすべて満たされる。 */
    static boolean isConditionMet(StyleRule rule, HtmlNode node, PseudoType pseudo,
                                  StateLookup lookup) {
        if (!rule.mediaActive) return false;
        for (ContainerQuery query : rule.containerQueries) {
            if (!matchesContainerQuery(query, node, pseudo, lookup)) return false;
        }
        return true;
    }

    /**
     * 最も近い、名前が合う問い合わせコンテナの寸法で条件を評価する。コンテナが無い・寸法が分からないときは偽。
     * 疑似要素の持ち主の要素は、その疑似要素にとってのコンテナになり得る。
     */
    private static boolean matchesContainerQuery(ContainerQuery query, HtmlNode node, PseudoType pseudo,
                                                 StateLookup lookup) {
        HtmlNode start = pseudo != null ? node : node.parent();
        for (HtmlNode cur = start; cur != null; cur = cur.parent()) {
            ContainerBox box = lookup.containerOf(cur);
            if (box == null || !box.hasName(query.name())) continue;
            // 寸法の問い合わせは寸法を答えられるコンテナ、style() だけの問い合わせは名前が合う最も近い要素が相手
            if (query.styleOnly() || box.isSizeContainer()) {
                return query.condition().holds(box);
            }
        }
        return false;
    }

    private static StyleTable resolveDeclarations(HtmlNode node, PseudoType pseudo,
                                                           Style inheritedStyle, StyleSheet sheet,
                                                           StateLookup stateLookup) {
        return cascade(match(node, pseudo, sheet, stateLookup, false), node, pseudo, inheritedStyle, sheet);
    }

    /**
     * 照合: 要素（{@code pseudo} が null でなければその疑似要素）に掛かる規則を、候補の並び（カスケード順。弱い順）のまま集め、style 属性の
     * 宣言の組を添える（BX-289 でカスケードから分けた。結果は {@link #cascade} の入力の全部）。
     */
    static MatchedRules match(HtmlNode node, PseudoType pseudo, StyleSheet sheet, StateLookup stateLookup, boolean starting) {
        StateLookup lookup = stateLookup != null ? stateLookup : SelectorMatcher.STATIC_ATTRIBUTES;
        List<StyleRule> candidates = sheet != null && node != null && node.nodeType != NodeType.TEXT ? sheet.index().candidates(node) : List.of();

        // style 属性を持つ要素は少ないので、インラインの宣言は属性があるときだけ引く（節が属性の字句の実体と一緒に持つ組。BX-285）
        CompiledDeclarations inlineNormal = null;
        CompiledDeclarations inlineImportant = null;
        boolean trackRevert = false;
        if (pseudo == null && node != null && node.hasAttribute("style")) {
            InlineDeclarations inline = InlineDeclarations.of(node, node.getAttribute("style"), sheet != null ? sheet.declarationMemo : null);
            if (inline != null) {
                inlineNormal = inline.normal();
                inlineImportant = inline.important();
                trackRevert = inline.normalRevert() || inline.impRevert();
            }
        }

        // revert の巻き戻し先は、revert / revert-layer を書いた掛かる宣言か、UA の枠線色を読む部品（input）があるときだけ写す
        boolean trackOrigins = pseudo == null && node != null
                && (node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.INPUT) || node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SELECT)
                || node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.TEXTAREA)) || trackRevert;
        StyleRule[] matched = null;
        int count = 0;
        boolean scoped = false;
        if (sheet != null && node != null) {
            for (int i = 0, n = candidates.size(); i < n; i++) {
                StyleRule rule = candidates.get(i);
                if (rule.startingStyle() && !starting) continue;
                if (!targets(rule, pseudo) || !rule.matches(node, lookup) || !isConditionMet(rule, node, pseudo, lookup)) continue;
                if (matched == null) matched = new StyleRule[n - i]; // 残りの候補の数が上限（写し直さない）
                matched[count++] = rule;
                trackOrigins |= rule.compiled().mentionsRevert;
                scoped |= rule.scopeRoot() != null;
            }
        }
        // @scope の規則は、詳細度が同じなら根からの近さで並べ直す（要素ごとに決まる。BX-318B）
        if (scoped) ScopeProximity.order(matched, count, node, lookup);
        // 表現の属性（HTML §15.3。作者の規則の前の詳細度 0 の宣言。BX-325 ⑤）は要素だけ
        String hintsText = pseudo == null ? PresentationalHints.text(node) : null;
        CompiledDeclarations hints = PresentationalHints.of(hintsText, sheet != null ? sheet.declarationMemo : null);
        if (hints != null) trackOrigins |= hints.mentionsRevert;
        return new MatchedRules(matched, count, inlineNormal, inlineImportant,
                inlineNormal != null || inlineImportant != null ? node.getAttribute("style") : null, hints, hintsText, trackOrigins);
    }

    /**
     * カスケード: 照合の結果 {@code m} の規則を順に重ね、style 属性の宣言を挟む。通常の宣言 → style 属性の通常の宣言 → 作者の !important →
     * style 属性の !important → ユーザー・UA の !important の順（規則はカスケード順に並び、通常の宣言の規則は全て !important の規則より前）。
     */
    static StyleTable cascade(MatchedRules m, HtmlNode node, PseudoType pseudo, Style inheritedStyle, StyleSheet sheet) {
        Style parent = inheritedStyle != null ? inheritedStyle : Style.DEFAULT;
        // 表は要素が宣言した値だけを持つ。継承する値は算出スタイルを組むときに親の型付きの群から写す（BX-240A）
        StyleTable result = CascadeState.start(parent, sheet);
        StyleTable uaValues = m.trackOrigins ? result.copy() : null;
        StyleTable userValues = m.trackOrigins ? result.copy() : null;
        CascadeState state = new CascadeState(result, uaValues, userValues);
        boolean inlineNormalDone = false;
        boolean inlineImportantDone = false;
        boolean hintsDone = m.hints == null;
        for (int i = 0; i < m.count; i++) {
            StyleRule rule = m.rules[i];
            boolean important = rule.specificity.important();
            if (!hintsDone && (important || rule.specificity.origin() == CascadeOrigin.AUTHOR)) { // 作者の規則より前（CSS Cascade 5 §6.2）
                state.applyHints(m.hints);
                hintsDone = true;
            }
            if (important && !inlineNormalDone) {
                state.applyInline(m.inlineNormal);
                inlineNormalDone = true;
            }
            if (important && !inlineImportantDone && rule.specificity.origin().tier() < CascadeOrigin.AUTHOR.tier()) {
                state.applyInline(m.inlineImportant);
                inlineImportantDone = true;
            }
            state.apply(rule);
        }
        if (!hintsDone) state.applyHints(m.hints);
        if (!inlineNormalDone) state.applyInline(m.inlineNormal);
        if (!inlineImportantDone) state.applyInline(m.inlineImportant);

        if (uaValues != null && pseudo == null && node != null) CascadeState.adjustForAppearance(node, result, uaValues, state.authorDecoration());
        return result;
    }

    public static boolean isNativeRange(HtmlNode node, Style style) { return isNativeControl(node, style != null ? style.rare.appearance : null, true); }
    public static boolean isNativeToggle(HtmlNode node, Style style) { return isNativeControl(node, style != null ? style.rare.appearance : null, false); }
    /** 作業表の宣言の字句 {@code appearance} で（算出の前。{@code CascadeState}）。 */
    static boolean isNativeRange(HtmlNode node, String appearance) { return isNativeControl(node, appearanceOf(appearance), true); }
    static boolean isNativeToggle(HtmlNode node, String appearance) { return isNativeControl(node, appearanceOf(appearance), false); }

    private static io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.Appearance appearanceOf(String text) {
        return io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.parse(
                io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.Appearance.class, text);
    }

    private static boolean isNativeControl(HtmlNode node, io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.Appearance appearance, boolean range) {
        if (!node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.INPUT)) return false;
        String type = node.getAttributeOr("type", "").trim().toLowerCase(java.util.Locale.ROOT);
        boolean match = range ? type.equals("range") : (type.equals("checkbox") || type.equals("radio"));
        return match && appearance != null && appearance != io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.Appearance.NONE;
    }

    /**
     * このノードの対話状態（:hover / :active / :focus*）が変わると、シート内のどこかの規則の照合が変わり得るか。
     * セレクタのどの位置の複合セレクタでもよい（{@code .parent:hover .child} は {@code .parent} で真）。
     * その複合セレクタより左（祖先・先行する兄弟）も状態を無視して照合し、右側は照合しない（保守的に真）。
     *
     * 何が壊れていたか: 以前は状態を持つ複合セレクタを左側の結合子を見ずに node に当てていたので、
     * {@code .menu .item:hover} が {@code .menu} の外の {@code .item} でも真になっていた。
     */
    public static boolean hasInteractiveRules(HtmlNode node, StyleSheet sheet) {
        // 対話規則だけの部分集合を見る（シートの全規則は走査しない）。詳細は StyleStateAutomaton
        return io.github.bulixengine.core.l2_document.css.StyleStateAutomaton.interactiveMask(node, sheet) != 0;
    }

    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet, Map<String, String> env) {
        return finalizeComputedStyle(rawStyle, sheet, env, UnitBasis.DEFAULT_FONT_SIZE, UnitBasis.DEFAULT_FONT_SIZE);
    }

    /**
     * 親のフォントサイズを基準に算出スタイルを確定する（親の算出スタイルとビューポートが分からない呼び出し用）。
     * {@code inherit} は初期値になり、{@code font-size} の {@code vw} / {@code vh} は 0 で解かれる。
     */
    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet,
                                                      Map<String, String> env,
                                                      float parentFontSize, float rootFontSize) {
        return finalizeComputedStyle(rawStyle, sheet, env, Map.of(), parentFontSize, rootFontSize, 0, 0);
    }

    /**
     * 名前と値の表（ホスト・テストが直に書いた宣言）から算出スタイルを確定する。値はここで型付きにする（{@link StyleTable#fromMap}）。
     *
     * @param parentStyle    親の算出スタイル（{@code inherit} の参照先）
     * @param parentFontSize 親のフォントサイズ（px）。{@code font-size} 自身の em / % の基準
     * @param rootFontSize   ルート要素のフォントサイズ（px）。{@code rem} の基準
     */
    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet,
                                                      Map<String, String> env, Style parentStyle,
                                                      float parentFontSize, float rootFontSize, int viewportW, int viewportH) {
        return finalizeComputedStyle(StyleTable.fromMap(rawStyle), sheet, env, parentStyle, parentFontSize, rootFontSize,
                LengthUnits.normalLineHeight(rootFontSize), viewportW, viewportH, ContainerBox.NONE_SIZE);
    }
    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet,
                                                      Map<String, String> env, Map<String, String> parentStyle,
                                                      float parentFontSize, float rootFontSize, int viewportW, int viewportH) {
        return finalizeComputedStyle(rawStyle, sheet, env, Style.ofMap(parentStyle), parentFontSize, rootFontSize, viewportW, viewportH);
    }
    /** 問い合わせコンテナの寸法を足した算出。{@code cqw} などのコンテナ単位は、この寸法で px に解く。 */
    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet,
                                                      Map<String, String> env, Map<String, String> parentStyle,
                                                      float parentFontSize, float rootFontSize, int viewportW, int viewportH, ContainerBox container) {
        return finalizeComputedStyle(StyleTable.fromMap(rawStyle), sheet, env, Style.ofMap(parentStyle), parentFontSize, rootFontSize,
                LengthUnits.normalLineHeight(rootFontSize), viewportW, viewportH, container);
    }

    /**
     * カスケードの結果から算出スタイルを確定する（表は写してから書き換える）。順序は CSS と同じで、{@code var()} の置換 →
     * 置き換えを待つショートハンドの展開 → 算出値（CSS 全域キーワード・{@code font-size}・{@code em} / {@code rem}・{@code currentcolor}）。
     *
     * @param rootLineHeight ルート要素の行の高さ（px）。{@code rlh} の基準
     */
    public static ComputedStyle finalizeComputedStyle(StyleTable rawStyle, StyleSheet sheet,
                                                      Map<String, String> env, Style parentStyle,
                                                      float parentFontSize, float rootFontSize, float rootLineHeight,
                                                      int viewportW, int viewportH,
                                                      ContainerBox container) {
        return StyleFinalizer.finish(rawStyle.copy(), rawStyle, sheet, env, parentStyle,
                parentFontSize, rootFontSize, rootLineHeight, viewportW, viewportH, container);
    }

    /** 呼び出し側がカスケードの表の所有権を手放せる場合に、写さずに書き換えて算出スタイルを確定する経路。 */
    public static ComputedStyle finalizeComputedStyleOwned(StyleTable rawStyle, StyleSheet sheet,
                                                           Map<String, String> env, Style parentStyle,
                                                           float parentFontSize, float rootFontSize, float rootLineHeight,
                                                           int viewportW, int viewportH,
                                                           ContainerBox container) {
        return finalizeComputedStyleOwned(rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, rootLineHeight, viewportW,
                viewportH, container, null);
    }

    /** {@code glyphFonts} は {@code ch}・{@code ex} を測るビューの書体の解決（BX-308 ②。null なら {@code GlyphUnits} の既定）。 */
    public static ComputedStyle finalizeComputedStyleOwned(StyleTable rawStyle, StyleSheet sheet,
                                                           Map<String, String> env, Style parentStyle,
                                                           float parentFontSize, float rootFontSize, float rootLineHeight,
                                                           int viewportW, int viewportH,
                                                           ContainerBox container,
                                                           io.github.bulixengine.core.l1_base.text.text_types.FontResolver glyphFonts) {
        return finalizeComputedStyleOwned(rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, rootLineHeight,
                viewportW, viewportH, container, glyphFonts, null);
    }

    /** {@code ownLanguage} は要素自身が宣言した言語（{@code ElementLanguage#own}。未指定は null、空文字は不明の明示。BX-361H）。 */
    public static ComputedStyle finalizeComputedStyleOwned(StyleTable rawStyle, StyleSheet sheet,
                                                           Map<String, String> env, Style parentStyle,
                                                           float parentFontSize, float rootFontSize, float rootLineHeight,
                                                           int viewportW, int viewportH,
                                                           ContainerBox container,
                                                           io.github.bulixengine.core.l1_base.text.text_types.FontResolver glyphFonts,
                                                           String ownLanguage) {
        return finalizeComputedStyleOwned(rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, rootLineHeight,
                viewportW, viewportH, container, glyphFonts, ownLanguage, false);
    }

    /** {@code root} はルート要素か（{@code rem}・{@code rlh} の基準を自分で決める。{@code ValueComputer.Context#root}）。 */
    public static ComputedStyle finalizeComputedStyleOwned(StyleTable rawStyle, StyleSheet sheet,
                                                           Map<String, String> env, Style parentStyle,
                                                           float parentFontSize, float rootFontSize, float rootLineHeight,
                                                           int viewportW, int viewportH,
                                                           ContainerBox container,
                                                           io.github.bulixengine.core.l1_base.text.text_types.FontResolver glyphFonts,
                                                           String ownLanguage, boolean root) {
        // --* を持つ表は写す（置き換えの参照先 rawStyle を、置き換えながら書き換えない）
        StyleTable style = rawStyle.extras() == null ? rawStyle : rawStyle.copy();
        return StyleFinalizer.finish(style, rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize,
                rootLineHeight, viewportW, viewportH, container, glyphFonts, ownLanguage, root);
    }
}
