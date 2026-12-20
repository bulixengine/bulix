package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.model.*;
import io.github.bulixengine.core.css.Selector.RelativeSelector;
import io.github.bulixengine.core.css.Selector.SelectorToken;
import io.github.bulixengine.core.css.StyleSheet.CascadeOrigin;
import io.github.bulixengine.core.css.StyleSheet.ContainerQuery;
import io.github.bulixengine.core.css.StyleSheet.StyleRule;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeType;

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

    /** 要素 {@code node} に掛かる規則と style 属性の組（照合。{@link #cascade} の入力。M3f-4）。 */
    public static MatchedRules matchElement(HtmlNode node, StyleSheet sheet, StateLookup stateLookup) { return match(node, null, sheet, stateLookup, false); }

    /**
     * {@link #matchElement} に {@code @starting-style} の規則を加えた照合（前のスタイルの無い要素の遷移の始まり。CSS Transitions 2 §3.2。
     * M7-3b）。
     */
    public static MatchedRules matchStartingStyle(HtmlNode node, StyleSheet sheet, StateLookup stateLookup) { return match(node, null, sheet, stateLookup, true); }

    /** 照合の結果 {@code matched} を親 {@code parent} のもとで重ねた、要素 {@code node} の宣言の表（カスケード。M3f-4）。 */
    public static StyleTable cascadeElement(MatchedRules matched, HtmlNode node, Style parent, StyleSheet sheet) { return cascade(matched, node, null, parent, sheet); }

    /**
     * 要素に付く疑似要素。{@code BEFORE} / {@code AFTER} は箱を作り（{@link #GENERATED}）、
     * {@code MARKER} はリスト項目のマーカーの、{@code PLACEHOLDER} は入力欄のプレースホルダーの、
     * {@code SELECTION} は選択範囲の、見た目の規則を受け取る。
     */
    public enum PseudoType {
        BEFORE, AFTER, MARKER, PLACEHOLDER, SELECTION, BACKDROP, FIRST_LINE, FIRST_LETTER;

        /** 持ち主の子として箱を作る疑似要素（{@code content} が箱を生む）。 */
        public static final List<PseudoType> GENERATED = List.of(BEFORE, AFTER);
    }

    /**
     * 疑似要素の算出スタイル。要素と同じカスケード（詳細度・宣言順・{@code !important}・ショートハンドの展開・
     * {@link ValueComputer}）を通し、継承元は持ち主の要素の算出スタイル。
     *
     * 何が壊れていたか: 以前は初回のビルドだけで、一致したルールの宣言を詳細度を見ずに {@code putAll} で
     * 重ね、合成した {@code <span>} の {@code style} 属性に焼き込んでいた。再スタイルでは擬似要素のルールを
     * すべて読み飛ばしていたので、{@code :hover::after} の色や内容が状態に追従しなかった。焼き込んだ span は
     * 要素のルール（{@code span { ... }}）にも当たっていた。
     *
     * @param node                持ち主の要素
     * @param parentComputedStyle 持ち主の算出スタイル
     * @param rootFontSize        rem の基準
     * @return 箱を作るなら算出スタイル。{@code ::before} / {@code ::after} は {@code content} が {@code none} / {@code normal}、
     *         または {@code display: none} なら null（CSS 2.2 §12.1）。{@code ::marker} / {@code ::placeholder} は
     *         規則が 1 つも掛からなければ null
     */
    public static ComputedStyle resolvePseudoStyle(HtmlNode node, PseudoType type, StyleSheet sheet,
                                                   StateLookup stateLookup,
                                                   ComputedStyle parentComputedStyle, Map<String, String> env,
                                                   float rootFontSize, float rootLineHeight, int viewportW, int viewportH) {
        StateLookup lookup = stateLookup != null ? stateLookup : SelectorMatcher.STATIC_ATTRIBUTES;
        ContainerBox container = node != null && type != null && sheet != null && parentComputedStyle != null
                && node.nodeType == NodeType.ELEMENT && !node.isPseudoNode() && sheet.index().hasPseudoRules(type)
                ? lookup.nearestSizeContainer(node)
                : ContainerBox.NONE_SIZE;
        return resolvePseudoStyle(node, type, sheet, stateLookup, parentComputedStyle, env,
                rootFontSize, rootLineHeight, viewportW, viewportH, container);
    }

    /** 祖先から引き継いだ最寄りのサイズコンテナを受け取って疑似要素の算出スタイルを解決する。 */
    public static ComputedStyle resolvePseudoStyle(HtmlNode node, PseudoType type, StyleSheet sheet,
                                                   StateLookup stateLookup,
                                                   ComputedStyle parentComputedStyle, Map<String, String> env,
                                                   float rootFontSize, float rootLineHeight, int viewportW, int viewportH,
                                                   ContainerBox container) {
        return resolvePseudoStyle(node, type, sheet, stateLookup, parentComputedStyle, env, rootFontSize, rootLineHeight, viewportW,
                viewportH, container, Map.of());
    }

    /**
     * {@link #resolvePseudoStyle} の、遷移・キーフレームの今の値 {@code animated}（プロパティ → 値。{@link StyleAnimator#sample}）を宣言に重ねて
     * 解く版（疑似要素の補間。要素の {@code StyleSource#resolve} と同じ重ね方。M9-4 ②）。
     */
    public static ComputedStyle resolvePseudoStyle(HtmlNode node, PseudoType type, StyleSheet sheet,
                                                   StateLookup stateLookup,
                                                   ComputedStyle parentComputedStyle, Map<String, String> env,
                                                   float rootFontSize, float rootLineHeight, int viewportW, int viewportH,
                                                   ContainerBox container, Map<String, String> animated) {
        if (!pseudoApplies(node, type, sheet, parentComputedStyle)) return null;
        StyleTable raw = resolveDeclarations(node, type, parentComputedStyle.typed(), sheet, stateLookup);
        if (!animated.isEmpty()) animated.forEach(raw::put);
        return pseudoFrom(raw, node, type, sheet, stateLookup, parentComputedStyle, env, rootFontSize, rootLineHeight, viewportW, viewportH, container);
    }

    /**
     * {@code ::before}・{@code ::after} の {@code @starting-style} の規則を加えて解いたスタイル（初めて箱を作る疑似要素の遷移の始まり。
     * CSS Transitions 2 §3.2。M9-4 ④。以前は要素だけが始まりのスタイルを持ち、疑似要素は終点へ飛んだ）。当たる {@code @starting-style} の
     * 規則が無い・箱を作らないなら null。
     */
    public static ComputedStyle resolveStartingPseudoStyle(HtmlNode node, PseudoType type, StyleSheet sheet, StateLookup stateLookup,
                                                           ComputedStyle parentComputedStyle, Map<String, String> env,
                                                           float rootFontSize, float rootLineHeight, int viewportW, int viewportH) {
        if (!pseudoApplies(node, type, sheet, parentComputedStyle)) return null;
        MatchedRules withStarting = match(node, type, sheet, stateLookup, true);
        if (withStarting.equals(match(node, type, sheet, stateLookup, false))) return null; // @starting-style の規則が当たらない
        StyleTable raw = cascade(withStarting, node, type, parentComputedStyle.typed(), sheet);
        return pseudoFrom(raw, node, type, sheet, stateLookup, parentComputedStyle, env, rootFontSize, rootLineHeight, viewportW, viewportH, null);
    }

    /**
     * 疑似要素を解く前提（要素の持ち主・規則がある）。その疑似要素に掛かる規則が 1 つも無ければ、結果は無い（::before / ::after は
     * 生成されない。::marker / ::placeholder は継承だけで何も宣言されず null になる）。規則が 1 つも無い文書では、要素ごとにカスケードを
     * 解かない（リストの項目・入力欄ごとに 920 B の表を作っていた）。
     */
    private static boolean pseudoApplies(HtmlNode node, PseudoType type, StyleSheet sheet, ComputedStyle parentComputedStyle) {
        return node != null && type != null && sheet != null && parentComputedStyle != null && node.nodeType == NodeType.ELEMENT
                && !node.isPseudoNode() && sheet.index().hasPseudoRules(type);
    }

    /** カスケードした疑似要素の表 {@code raw} の算出スタイル（{@code ::before}・{@code ::after} は箱を作らないなら null）。 */
    private static ComputedStyle pseudoFrom(StyleTable raw, HtmlNode node, PseudoType type, StyleSheet sheet, StateLookup stateLookup,
                                            ComputedStyle parentComputedStyle, Map<String, String> env, float rootFontSize,
                                            float rootLineHeight, int viewportW, int viewportH, ContainerBox container) {
        Style parent = parentComputedStyle.typed();
        if (container == null) {
            StateLookup lookup = stateLookup != null ? stateLookup : SelectorMatcher.STATIC_ATTRIBUTES;
            // 疑似要素にとっては、持ち主の要素もコンテナになり得る（cqw などの基準）
            container = lookup.nearestSizeContainer(node);
        }

        if (type != PseudoType.BEFORE && type != PseudoType.AFTER) {
            // ::marker の white-space・text-transform は継いだ値と同じでも UA の値（pre・none）を退ける宣言
            boolean overridesUa = type == PseudoType.MARKER && (raw.containsKey(CssProperty.WHITE_SPACE) || raw.containsKey(CssProperty.TEXT_TRANSFORM));
            if (!overridesUa && !declaresAnything(raw, parent)) return null;
            if (type == PseudoType.MARKER) { // UA の ::marker の規則は作者の宣言より弱い（CSS Lists 3 付録 A。M8-16 ⑯。以前は作者の値を上書きした）
                if (!raw.containsKey(CssProperty.WHITE_SPACE)) raw.put(CssProperty.WHITE_SPACE, "pre");
                if (!raw.containsKey(CssProperty.TEXT_TRANSFORM)) raw.put(CssProperty.TEXT_TRANSFORM, "none");
            }
            if (type == PseudoType.FIRST_LETTER) { // 行の中の箱（float なら浮動の箱）で、表示型と位置指定は効かない（CSS Pseudo 4 §3.6）
                raw.put(CssProperty.DISPLAY, "inline");
                raw.put(CssProperty.POSITION, "static");
            }
            return finalizeComputedStyleOwned(raw, sheet, env, parent, parentComputedStyle.fontSizePx(), rootFontSize,
                    rootLineHeight, viewportW, viewportH, container);
        }

        if (!raw.containsKey(CssProperty.CONTENT)) return null; // content は継承しないので、宣言が無ければ none
        ComputedStyle computed = finalizeComputedStyleOwned(raw, sheet, env, parent,
                parentComputedStyle.fontSizePx(), rootFontSize, rootLineHeight, viewportW, viewportH, container);
        String content = computed.get(CssPropertyIndex.CONTENT);
        if (content == null) return null;
        content = content.trim();
        if (content.isEmpty() || content.equals("none") || content.equals("normal")) return null;
        if ("none".equals(computed.get(CssPropertyIndex.DISPLAY))) return null;
        return computed;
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
                return AtRuleProcessor.evaluateContainerQuery(query.condition(), box);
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
     * 宣言の組を添える（M3f-4 でカスケードから分けた。結果は {@link #cascade} の入力の全部）。
     */
    static MatchedRules match(HtmlNode node, PseudoType pseudo, StyleSheet sheet, StateLookup stateLookup, boolean starting) {
        StateLookup lookup = stateLookup != null ? stateLookup : SelectorMatcher.STATIC_ATTRIBUTES;
        List<StyleRule> candidates = sheet != null && node != null && node.nodeType != NodeType.TEXT ? sheet.index().candidates(node) : List.of();

        // style 属性を持つ要素は少ないので、インラインの宣言は属性があるときだけ引く（節が属性の字句の実体と一緒に持つ組。M3f-2）
        CompiledDeclarations inlineNormal = null;
        CompiledDeclarations inlineImportant = null;
        boolean trackRevert = false, overlaid = false;
        if (pseudo == null && node != null && (node.hasAttribute("style") || node.inlineOverlay() != null)) {
            DeclarationMemo memo = sheet != null ? sheet.declarationMemo : null;
            String styleText = node.getAttribute("style");
            InlineDeclarations cachedInline = InlineDeclarations.of(node, styleText, memo);
            if (node.inlineOverlay() != null) { // 数値バインディングの直接書き込み値を属性の通常の宣言へ重ねる（値は書き込みのたびに変わるので覚えない）
                overlaid = true;
                Map<String, String> overlay = new java.util.LinkedHashMap<>();
                node.inlineOverlay().overlayInline(node, overlay);
                // 属性の宣言は解いたときに確かめた組を使い（字句から解き直さない。M7-5）、書き込み値だけを確かめる
                inlineNormal = CompiledDeclarations.overlaid(cachedInline != null ? cachedInline.normal() : null, overlay, memo);
                if (cachedInline != null) {
                    inlineImportant = cachedInline.important();
                    trackRevert = cachedInline.impRevert();
                }
                trackRevert |= (inlineNormal != null && inlineNormal.mentionsRevert);
            } else if (cachedInline != null) {
                inlineNormal = cachedInline.normal();
                inlineImportant = cachedInline.important();
                trackRevert = cachedInline.normalRevert() || cachedInline.impRevert();
            }
        }

        // revert の巻き戻し先は、revert / revert-layer を書いた掛かる宣言か、UA の枠線色を読む部品（input）があるときだけ写す
        boolean trackOrigins = pseudo == null && node != null
                && (node.is(io.github.bulixengine.core.dom.element.ElementRole.INPUT) || node.is(io.github.bulixengine.core.dom.element.ElementRole.SELECT)) || trackRevert;
        StyleRule[] matched = null;
        int count = 0;
        boolean scoped = false;
        if (sheet != null && node != null) {
            for (int i = 0, n = candidates.size(); i < n; i++) {
                StyleRule rule = candidates.get(i);
                if (rule.startingStyle && !starting) continue;
                if (!targets(rule, pseudo) || !rule.matches(node, lookup) || !isConditionMet(rule, node, pseudo, lookup)) continue;
                if (matched == null) matched = new StyleRule[n - i]; // 残りの候補の数が上限（写し直さない）
                matched[count++] = rule;
                trackOrigins |= rule.compiled().mentionsRevert;
                scoped |= rule.scopeRoot != null;
            }
        }
        // @scope の規則は、詳細度が同じなら根からの近さで並べ直す（要素ごとに決まる。M7-3b）
        if (scoped) ScopeProximity.order(matched, count, node, lookup);
        // 表現の属性（HTML §15.3。作者の規則の前の詳細度 0 の宣言。M8-4 ⑤）は要素だけ
        String hintsText = pseudo == null ? PresentationalHints.text(node) : null;
        CompiledDeclarations hints = PresentationalHints.of(hintsText, sheet != null ? sheet.declarationMemo : null);
        if (hints != null) trackOrigins |= hints.mentionsRevert;
        return new MatchedRules(matched, count, inlineNormal, inlineImportant,
                inlineNormal != null || inlineImportant != null ? node.getAttribute("style") : null, hints, hintsText, trackOrigins, overlaid);
    }

    /**
     * カスケード: 照合の結果 {@code m} の規則を順に重ね、style 属性の宣言を挟む。通常の宣言 → style 属性の通常の宣言 → 作者の !important →
     * style 属性の !important → ユーザー・UA の !important の順（規則はカスケード順に並び、通常の宣言の規則は全て !important の規則より前）。
     */
    static StyleTable cascade(MatchedRules m, HtmlNode node, PseudoType pseudo, Style inheritedStyle, StyleSheet sheet) {
        Style parent = inheritedStyle != null ? inheritedStyle : Style.DEFAULT;
        // 表は要素が宣言した値だけを持つ。継承する値は算出スタイルを組むときに親の型付きの群から写す（M5-8a）
        StyleTable result = CascadeState.start(parent, sheet);
        StyleTable uaValues = m.trackOrigins ? result.copy() : null;
        StyleTable userValues = m.trackOrigins ? result.copy() : null;
        CascadeState state = new CascadeState(result, uaValues, userValues, parent);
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

    private static io.github.bulixengine.core.css.model.PropertyKeywords.Appearance appearanceOf(String text) {
        return io.github.bulixengine.core.css.model.CssKeywords.parse(
                io.github.bulixengine.core.css.model.PropertyKeywords.Appearance.class, text);
    }

    private static boolean isNativeControl(HtmlNode node, io.github.bulixengine.core.css.model.PropertyKeywords.Appearance appearance, boolean range) {
        if (!node.is(io.github.bulixengine.core.dom.element.ElementRole.INPUT)) return false;
        String type = node.getAttributeOr("type", "").trim().toLowerCase(java.util.Locale.ROOT);
        boolean match = range ? type.equals("range") : (type.equals("checkbox") || type.equals("radio"));
        return match && appearance != null && appearance != io.github.bulixengine.core.css.model.PropertyKeywords.Appearance.NONE;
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
        return io.github.bulixengine.core.css.StyleStateAutomaton.interactiveMask(node, sheet) != 0;
    }

    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet, Map<String, String> env) {
        return finalizeComputedStyle(rawStyle, sheet, env, ComputedStyle.DEFAULT_FONT_SIZE, ComputedStyle.DEFAULT_FONT_SIZE);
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
                Float.NaN, viewportW, viewportH, ContainerBox.NONE_SIZE);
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
                Float.NaN, viewportW, viewportH, container);
    }

    /**
     * カスケードの結果から算出スタイルを確定する（表は写してから書き換える）。順序は CSS と同じで、{@code var()} の置換 →
     * 置き換えを待つショートハンドの展開 → 算出値（CSS 全域キーワード・{@code font-size}・{@code em} / {@code rem}・{@code currentcolor}）。
     *
     * @param rootLineHeight ルート要素の行の高さ（px）。分からなければ NaN（ルートの {@code normal} の高さ）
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

    /** {@code glyphFonts} は {@code ch}・{@code ex} を測るビューの書体の解決（M8-6 ②。null なら {@link GlyphUnits} の既定）。 */
    public static ComputedStyle finalizeComputedStyleOwned(StyleTable rawStyle, StyleSheet sheet,
                                                           Map<String, String> env, Style parentStyle,
                                                           float parentFontSize, float rootFontSize, float rootLineHeight,
                                                           int viewportW, int viewportH,
                                                           ContainerBox container,
                                                           io.github.bulixengine.core.text.model.FontResolver glyphFonts) {
        return finalizeComputedStyleOwned(rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, rootLineHeight,
                viewportW, viewportH, container, glyphFonts, null);
    }

    /** {@code ownLanguage} は要素自身が宣言した言語（{@link ElementLanguage#own}。未指定は null、空文字は不明の明示。M6f-3H）。 */
    public static ComputedStyle finalizeComputedStyleOwned(StyleTable rawStyle, StyleSheet sheet,
                                                           Map<String, String> env, Style parentStyle,
                                                           float parentFontSize, float rootFontSize, float rootLineHeight,
                                                           int viewportW, int viewportH,
                                                           ContainerBox container,
                                                           io.github.bulixengine.core.text.model.FontResolver glyphFonts,
                                                           String ownLanguage) {
        // --* を持つ表は写す（置き換えの参照先 rawStyle を、置き換えながら書き換えない）
        StyleTable style = rawStyle.extras == null ? rawStyle : rawStyle.copy();
        return StyleFinalizer.finish(style, rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize,
                rootLineHeight, viewportW, viewportH, container, glyphFonts, ownLanguage);
    }
}
