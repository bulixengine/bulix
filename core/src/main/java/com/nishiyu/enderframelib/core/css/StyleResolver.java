package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.*;
import com.nishiyu.enderframelib.core.css.CssSyntax.Declaration;
import com.nishiyu.enderframelib.core.css.Selector.RelativeSelector;
import com.nishiyu.enderframelib.core.css.Selector.SelectorToken;
import com.nishiyu.enderframelib.core.css.StyleSheet.CascadeOrigin;
import com.nishiyu.enderframelib.core.css.StyleSheet.ContainerQuery;
import com.nishiyu.enderframelib.core.css.StyleSheet.StyleRule;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;

import java.util.LinkedHashMap;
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

    public static StyleSet resolveStyleSet(HtmlNode node, Style inheritedStyle, StyleSheet sheet) { return new StyleSet(node, inheritedStyle, sheet, hasInteractiveRules(node, sheet)); }
    public static StyleSet resolveStyleSet(HtmlNode node, Map<String, String> inheritedStyle, StyleSheet sheet) { return resolveStyleSet(node, Style.ofMap(inheritedStyle), sheet); }

    /** 指定状態参照先のもとで、継承・シート規則・インライン・!important をカスケード解決して返す。 */
    public static Map<String, String> resolveDeclarations(HtmlNode node, Style inheritedStyle, StyleSheet sheet, StateLookup stateLookup) { return resolveDeclarations(node, null, inheritedStyle, sheet, stateLookup); }
    public static Map<String, String> resolveDeclarations(HtmlNode node, Map<String, String> inheritedStyle, StyleSheet sheet, StateLookup stateLookup) { return resolveDeclarations(node, null, Style.ofMap(inheritedStyle), sheet, stateLookup); }

    /**
     * 要素に付く疑似要素。{@code BEFORE} / {@code AFTER} は箱を作り（{@link #GENERATED}）、
     * {@code MARKER} はリスト項目のマーカーの、{@code PLACEHOLDER} は入力欄のプレースホルダーの、
     * {@code SELECTION} は選択範囲の、見た目の規則を受け取る。
     */
    public enum PseudoType {
        BEFORE, AFTER, MARKER, PLACEHOLDER, SELECTION, BACKDROP, FIRST_LINE;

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
                && node.nodeType == NodeType.ELEMENT && !node.isPseudoNode && sheet.index().hasPseudoRules(type)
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
        if (node == null || type == null || sheet == null || parentComputedStyle == null) return null;
        if (node.nodeType != NodeType.ELEMENT || node.isPseudoNode) return null;
        // その疑似要素に掛かる規則が 1 つも無ければ、結果は無い（::before / ::after は生成されない。::marker / ::placeholder は
        // 継承だけで何も宣言されず null になる）。規則が 1 つも無い文書では、要素ごとにカスケードを解かない
        // （リストの項目・入力欄ごとに 920 B の表を作っていた）
        if (!sheet.index().hasPseudoRules(type)) return null;
        Style parent = parentComputedStyle.typed();
        Map<String, String> raw = resolveDeclarations(node, type, parent, sheet, stateLookup);
        if (container == null) {
            StateLookup lookup = stateLookup != null ? stateLookup : SelectorMatcher.STATIC_ATTRIBUTES;
            // 疑似要素にとっては、持ち主の要素もコンテナになり得る（cqw などの基準）
            container = lookup.nearestSizeContainer(node);
        }

        if (type != PseudoType.BEFORE && type != PseudoType.AFTER) {
            if (!declaresAnything(raw, parent)) return null;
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
    private static boolean declaresAnything(Map<String, String> raw, Style parent) {
        for (Map.Entry<String, String> e : raw.entrySet()) {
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

    /**
     * 要素の中の選択範囲に掛かる {@code ::selection} の見た目。ハイライト疑似要素は親のハイライトから継承するので、
     * 要素から文書のルートへ祖先をたどり、色ごとに最初に見つかった宣言を使う。
     */
    public static SelectionStyle resolveSelectionStyle(HtmlNode node, StyleSheet sheet,
                                                       StateLookup stateLookup) {
        if (node == null || sheet == null) return SelectionStyle.NONE;
        Integer color = null;
        Integer background = null;
        for (HtmlNode cur = node; cur != null && (color == null || background == null); cur = cur.parent) {
            if (cur.nodeType != NodeType.ELEMENT) continue;
            Map<String, String> declared = resolveDeclarations(cur, PseudoType.SELECTION, Style.DEFAULT, sheet, stateLookup);
            expandSelectionColors(declared);
            String c = declared.get(CssProperty.COLOR);
            String b = declared.get(CssProperty.BACKGROUND_COLOR);
            if (color == null && c != null && ColorParser.isColor(c) && !"currentcolor".equalsIgnoreCase(c.trim())) {
                color = ColorParser.parseColor(c);
            }
            if (background == null && b != null && ColorParser.isColor(b) && !"currentcolor".equalsIgnoreCase(b.trim())) {
                background = ColorParser.parseColor(b);
            }
        }
        return color == null && background == null ? SelectionStyle.NONE : new SelectionStyle(color, background);
    }

    /** {@code ::selection { background: red }} のショートハンドから背景色を取り出す。 */
    private static void expandSelectionColors(Map<String, String> declared) {
        String background = declared.get(CssProperty.BACKGROUND);
        if (background == null) return;
        Map<String, String> expanded = ShorthandExpanders.background(background);
        String color = expanded.get(CssProperty.BACKGROUND_COLOR);
        if (color != null) declared.putIfAbsent(CssProperty.BACKGROUND_COLOR, color);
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
        HtmlNode start = pseudo != null ? node : node.parent;
        for (HtmlNode cur = start; cur != null; cur = cur.parent) {
            ContainerBox box = lookup.containerOf(cur);
            if (box == null || !box.hasName(query.name())) continue;
            // 寸法の問い合わせは寸法を答えられるコンテナ、style() だけの問い合わせは名前が合う最も近い要素が相手
            if (query.styleOnly() || box.isSizeContainer()) {
                return AtRuleProcessor.evaluateContainerQuery(query.condition(), box);
            }
        }
        return false;
    }

    private static Map<String, String> resolveDeclarations(HtmlNode node, PseudoType pseudo,
                                                           Style inheritedStyle, StyleSheet sheet,
                                                           StateLookup stateLookup) {
        StateLookup lookup = stateLookup != null ? stateLookup : SelectorMatcher.STATIC_ATTRIBUTES;
        Style parent = inheritedStyle != null ? inheritedStyle : Style.DEFAULT;
        // 表は要素が宣言した値だけを持つ。継承する値は算出スタイルを組むときに親の型付きの群から写す（M5-8a）
        StyleTable result = CascadeState.start(parent, sheet);

        List<StyleRule> candidates = sheet != null && node != null && node.nodeType != NodeType.TEXT ? sheet.index().candidates(node) : List.of();

        // style 属性を持つ要素は少ないので、インラインの宣言は属性があるときだけ解く（CompiledDeclarations を直接キャッシュする）
        CompiledDeclarations inlineNormal = null;
        CompiledDeclarations inlineImportant = null;
        boolean trackRevert = false;
        if (pseudo == null && node != null && (node.attrs.containsKey("style") || node.inlineOverlay != null)) {
            InlineStyleEntry cachedInline = resolveInlineStyleEntry(node);
            if (node.inlineOverlay != null) {
                Map<String, String> overlaid = cachedInline != null && cachedInline.normalRaw() != null
                        ? new LinkedHashMap<>(cachedInline.normalRaw()) : new LinkedHashMap<>();
                node.inlineOverlay.overlayInline(node, overlaid);
                if (!overlaid.isEmpty()) inlineNormal = CompiledDeclarations.of(overlaid);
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

        // revert の巻き戻し先。UA オリジンの宣言だけでカスケードした結果（継承値を含む）と、それにユーザーオリジンを足した結果。
        // revert / revert-layer を書いた宣言も、UA の枠線色を読む部品（input）も無ければ誰も読まないので、コピーを作らない
        boolean trackOrigins = pseudo == null && node != null && com.nishiyu.enderframelib.core.dom.node.ElementTraits.isInputTag(node.tag) || trackRevert;
        for (int i = 0; !trackOrigins && i < candidates.size(); i++) {
            trackOrigins = candidates.get(i).compiled().mentionsRevert;
        }
        Map<String, String> uaValues = trackOrigins ? StyleTable.copyOf(result) : null;
        Map<String, String> userValues = trackOrigins ? StyleTable.copyOf(result) : null;

        // 規則はカスケード順（弱い順）に並んでいる。通常の宣言 → style 属性の通常の宣言 →
        // 作者の !important → style 属性の !important → ユーザー・UA の !important の順に重ねる。
        CascadeState state = new CascadeState(result, uaValues, userValues, parent);
        boolean inlineNormalDone = false;
        boolean inlineImportantDone = false;
        if (sheet != null && node != null) {
            for (StyleRule rule : candidates) {
                boolean important = rule.specificity.important();
                if (important && !inlineNormalDone) {
                    state.applyInline(inlineNormal);
                    inlineNormalDone = true;
                }
                if (important && !inlineImportantDone && rule.specificity.origin().tier() < CascadeOrigin.AUTHOR.tier()) {
                    state.applyInline(inlineImportant);
                    inlineImportantDone = true;
                }
                if (!targets(rule, pseudo) || !rule.matches(node, lookup) || !isConditionMet(rule, node, pseudo, lookup)) {
                    continue;
                }
                state.apply(rule);
            }
        }
        if (!inlineNormalDone) state.applyInline(inlineNormal);
        if (!inlineImportantDone) state.applyInline(inlineImportant);

        if (uaValues != null && pseudo == null && node != null) CascadeState.adjustForAppearance(node, result, uaValues);
        return result;
    }

    private record InlineStyleEntry(int attrVersion, CompiledDeclarations normal, CompiledDeclarations important,
                                    Map<String, String> normalRaw, boolean normalRevert, boolean impRevert) {}

    private static InlineStyleEntry resolveInlineStyleEntry(HtmlNode node) {
        int attrVer = node.attrVersion();
        if (node.inlineStyleCache() instanceof InlineStyleEntry cached && cached.attrVersion() == attrVer) {
            return cached;
        }
        String styleText = node.attrs.get("style");
        if (styleText == null) {
            node.setInlineStyleCache(null);
            return null;
        }
        Map<String, String> normal = new LinkedHashMap<>();
        Map<String, String> important = null;
        for (Declaration decl : CssSyntax.parseDeclarationList(styleText)) {
            Map<String, String> target;
            if (decl.important()) {
                if (important == null) important = new LinkedHashMap<>();
                target = important;
            } else {
                target = normal;
            }
            target.remove(decl.name());
            target.put(decl.name(), decl.valueText());
        }
        CompiledDeclarations compiledNormal = normal.isEmpty() ? null : CompiledDeclarations.of(normal);
        CompiledDeclarations compiledImp = (important == null || important.isEmpty()) ? null : CompiledDeclarations.of(important);
        Map<String, String> rawNormal = (node.inlineOverlay != null && !normal.isEmpty()) ? normal : null;
        InlineStyleEntry entry = new InlineStyleEntry(attrVer, compiledNormal, compiledImp, rawNormal,
                compiledNormal != null && compiledNormal.mentionsRevert,
                compiledImp != null && compiledImp.mentionsRevert);
        node.setInlineStyleCache(entry);
        return entry;
    }

    public static boolean isNativeRange(HtmlNode node, Style style) { return isNativeControl(node, style != null ? style.rare.appearance : null, true); }
    public static boolean isNativeToggle(HtmlNode node, Style style) { return isNativeControl(node, style != null ? style.rare.appearance : null, false); }
    public static boolean isNativeRange(HtmlNode node, Map<String, String> style) { return isNativeControl(node, style.get(CssProperty.APPEARANCE), true); }
    public static boolean isNativeToggle(HtmlNode node, Map<String, String> style) { return isNativeControl(node, style.get(CssProperty.APPEARANCE), false); }

    private static boolean isNativeControl(HtmlNode node, String appearance, boolean range) {
        if (!com.nishiyu.enderframelib.core.dom.node.ElementTraits.isInputTag(node.tag)) return false;
        String type = node.attrs.getOrDefault("type", "").trim().toLowerCase(java.util.Locale.ROOT);
        boolean match = range ? type.equals("range") : (type.equals("checkbox") || type.equals("radio"));
        return match && appearance != null && !"none".equalsIgnoreCase(appearance.trim());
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
        return com.nishiyu.enderframelib.core.css.StyleStateAutomaton.interactiveMask(node, sheet) != 0;
    }

    /**
     * 兄弟結合子（{@code +} / {@code ~}）の左側に状態擬似クラスを持つ規則があるか。
     * あれば、状態の変わった要素の後続の兄弟（とその子孫）も再スタイルしなければならない
     * （{@code input:checked + label}、{@code .tab:hover ~ .panel}）。
     */
    public static boolean hasSiblingStateRules(StyleSheet sheet) {
        if (sheet == null) return false;
        return sheet.hasSiblingStateRules(rule -> rule.stateMask != 0 && hasSiblingStateRule(rule.parsedSelector()));
    }

    /** {@code :is(input:checked + label) span} のように :is() / :not() の中の兄弟結合子も見る。 */
    private static boolean hasSiblingStateRule(Selector selector) {
        List<SelectorToken> compounds = selector.compounds();
        List<Character> combinators = selector.combinators();
        boolean stateOnLeft = false;
        for (int i = 0; i < compounds.size(); i++) {
            SelectorToken token = compounds.get(i);
            for (Selector nested : token.notSelectors) {
                if (hasSiblingStateRule(nested)) return true;
            }
            for (List<Selector> group : token.anyOfSelectors) {
                for (Selector nested : group) {
                    if (hasSiblingStateRule(nested)) return true;
                }
            }
            for (List<RelativeSelector> group : token.hasSelectors) {
                for (RelativeSelector relative : group) {
                    if (hasSiblingStateRule(relative.selector())) return true;
                }
            }
            if (i >= combinators.size()) break;
            stateOnLeft |= token.dependentStateMask() != 0;
            char c = combinators.get(i);
            if (stateOnLeft && (c == '+' || c == '~')) return true;
        }
        return false;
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
     * カスケードの結果から算出スタイルを確定する。
     *
     * 順序は CSS と同じで、{@code var()} の置換 → ショートハンドの展開 → 算出値
     * （CSS 全域キーワード・{@code font-size}・{@code em} / {@code rem}・{@code currentcolor}）。
     *
     * @param parentStyle    親の算出スタイル（{@code inherit} の参照先）
     * @param parentFontSize 親のフォントサイズ（px）。{@code font-size} 自身の em / % の基準
     * @param rootFontSize   ルート要素のフォントサイズ（px）。{@code rem} の基準
     */
    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet,
                                                      Map<String, String> env, Style parentStyle,
                                                      float parentFontSize, float rootFontSize, int viewportW, int viewportH) {
        return finalizeComputedStyle(rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, viewportW, viewportH, ContainerBox.NONE_SIZE);
    }
    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet,
                                                      Map<String, String> env, Map<String, String> parentStyle,
                                                      float parentFontSize, float rootFontSize, int viewportW, int viewportH) {
        return finalizeComputedStyle(rawStyle, sheet, env, Style.ofMap(parentStyle), parentFontSize, rootFontSize, viewportW, viewportH, ContainerBox.NONE_SIZE);
    }
    /** 問い合わせコンテナの寸法を足した算出。{@code cqw} などのコンテナ単位は、この寸法で px に解く。 */
    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet,
                                                      Map<String, String> env, Style parentStyle,
                                                      float parentFontSize, float rootFontSize, int viewportW, int viewportH, ContainerBox container) {
        return finalizeComputedStyle(rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, Float.NaN, viewportW, viewportH, container);
    }
    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet,
                                                      Map<String, String> env, Map<String, String> parentStyle,
                                                      float parentFontSize, float rootFontSize, int viewportW, int viewportH, ContainerBox container) {
        return finalizeComputedStyle(rawStyle, sheet, env, Style.ofMap(parentStyle), parentFontSize, rootFontSize, Float.NaN, viewportW, viewportH, container);
    }

    /**
     * ルート要素の行の高さを足した算出。{@code rlh} は、この高さ（px）で px に解く。
     *
     * @param rootLineHeight ルート要素の行の高さ（px）。分からなければ NaN（ルートの {@code normal} の高さ）
     */
    public static ComputedStyle finalizeComputedStyle(Map<String, String> rawStyle, StyleSheet sheet,
                                                      Map<String, String> env, Style parentStyle,
                                                      float parentFontSize, float rootFontSize, float rootLineHeight,
                                                      int viewportW, int viewportH,
                                                      ContainerBox container) {
        return StyleFinalizer.finish(StyleTable.copyOf(rawStyle), rawStyle, sheet, env, parentStyle,
                parentFontSize, rootFontSize, rootLineHeight, viewportW, viewportH, container);
    }

    /** 呼び出し側が生の {@link StyleTable} の所有権を手放せる場合に防御的コピーを省く経路。 */
    public static ComputedStyle finalizeComputedStyleOwned(Map<String, String> rawStyle, StyleSheet sheet,
                                                           Map<String, String> env, Style parentStyle,
                                                           float parentFontSize, float rootFontSize, float rootLineHeight,
                                                           int viewportW, int viewportH,
                                                           ContainerBox container) {
        StyleTable style = (rawStyle instanceof StyleTable owned && owned.extras == null)
                ? owned
                : StyleTable.copyOf(rawStyle);
        return StyleFinalizer.finish(style, rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize,
                rootLineHeight, viewportW, viewportH, container);
    }
}
