package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.selector_matching.Selector;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.Condition;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.RelativeSelector;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.SelectorToken;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * セレクタから作る無効化セット: 「どの class / id / 属性 / 状態の変化が、変化した要素から見てどの範囲の要素の
 * スタイルを変え得るか」の表（Blink の invalidation set に当たる）。
 *
 * 規則ごとに、変化する特徴（class・id・属性・状態）が複合セレクタのどこにあるかと、そこから主語（選ばれる要素）までの結合子の連なりを辿り、
 * 影響が及ぶ範囲を {@link InvalidationScope} として持つ（BX-312B: 子孫・兄弟は主語の特徴 {@link InvalidationTarget} で絞り、兄弟は {@code +} の段の数まで）。
 * 再スタイルの側（{@code StyleInvalidation}）は、変化した要素について {@link #forClass} などを引き、返った範囲の要素だけを台帳へ書く。
 */
public final class InvalidationSets {

    private final Map<String, InvalidationScope> byClass = new HashMap<>();
    private final Map<String, InvalidationScope> byId = new HashMap<>();
    private final Map<String, InvalidationScope> byAttribute = new HashMap<>();
    /**
     * 状態のビットごとの範囲（添字はビットの位置。全 31 ビット）。以前は組ごとの表を 64 個（下位 6 ビット）しか持たず、7 ビット目から上
     * （{@code :indeterminate}・{@code :open}・{@code :modal}・{@code :popover-open}）は問い合わせのたびに表を全て辿って作り直していた。
     */
    private final InvalidationScope[] byState = new InvalidationScope[31];
    /**
     * 子の増減・並べ替え（{@code :first-child}・{@code :nth-child()}・{@code :empty}・兄弟結合子）が、子の並びの変わった親から見て
     * 及ぶ範囲（{@link #childListReach}。{@code REACH_*} のビット）。親の子を解き直すこと（位置を読む規則があれば常に要る）は含めない。
     */
    private int childListReach;
    /**
     * {@link #childListReach} のビット: 子の子孫まで（{@code .a + .b .c}・{@code :nth-last-child(2) .c}）・親の兄弟（親の {@code :empty}。
     * {@code .e:empty + .x}）・親の兄弟の子孫まで（{@code .e:empty ~ .x .y}）・範囲を絞れない（主語でない {@code :has()} の中の位置の規則）。
     */
    public static final int REACH_CHILD_SUBTREES = 1, REACH_PARENT_SIBLINGS = 2, REACH_PARENT_SIBLING_SUBTREES = 4, REACH_WHOLE_TREE = 8;
    /** 位置・兄弟の段に限りが無い（{@link #followReach}・{@link #startBound}・{@link #endBound}・{@link InvalidationScope#siblingSpan}）。 */
    public static final int UNBOUNDED = Integer.MAX_VALUE;
    /**
     * 子の並びの変わった窓（前後で同じ節が続く所を除く）から見て一致が変わり得る子（BX-267。数える要素の数）: 窓の後ろで数が変わらなくても届く数
     * （{@code +} の連なり。{@code ~} と型・{@code of S} で前から数える規則は全て）・数が変わったとき前から / 後ろから数えた 0 始まりの位置の境
     * （{@code :first-child} は 1。{@code A > 1} の {@code An+B} は限り無し。前から数える境は {@code +} の連なりの分だけ広げる）・窓の前の全て。
     */
    private int followReach, startBound, endBound;
    private boolean wholePrefix;
    /**
     * {@code :has()} の持ち主が、{@code :has()} の中で変わった要素から見てどこにあるか（{@code HAS_*} のビット。BX-262 ⑩）。持ち主が主語の
     * 複合セレクタなら祖先（{@code :has(+ X)}・{@code :has(~ X)} なら祖先とその先行する兄弟）で、箱の木はそこだけを解き直す。
     */
    private int hasReach;
    /**
     * {@code :has()} の持ち主がいる所: 祖先・祖先とその先行する兄弟・絞れない（主語でない複合セレクタ・{@code of S} の中・{@code :has()} の中で
     * 結合子を持つ {@code :is()} などが持ち主の外の要素を読む〔{@code .a:has(:is(.x .b))} の {@code .x} は持ち主の祖先でもよい〕。中の選択子の読む
     * class・属性・状態が変わったら、文書全体の範囲が台帳に載る）。
     */
    public static final int HAS_ANCESTORS = 1, HAS_SIBLINGS = 2, HAS_ELSEWHERE = 4;
    /** {@link #HAS_SIBLINGS} の持ち主が、変わった要素（とその祖先）から前へ数えて何個目の兄弟までにいるか（{@code ~} を含めば {@link #UNBOUNDED}）。 */
    private int hasSiblingReach;
    /** 作る途中で、今の複合セレクタが規則の主語の要素を指すか（{@code :is()}・{@code :not()} の中の主語も同じ要素）。 */
    private boolean subjectChain = true;
    /** 入力の値や検証の状態（{@code :valid}・{@code :placeholder-shown} など）が及ぶ範囲。 */
    private InvalidationScope formState = InvalidationScope.NONE;
    /** 組み立ての間だけ: 特徴 1 つの的を 1 つに揃える（同じ class の的を規則ごとに作らない）。名前から、種類（{@code #}・{@code .}・{@code [}・タグ）ごとの的。 */
    private Map<String, InvalidationTarget[]> targets = new HashMap<>();
    private final InvalidationTarget.Interner interner = this::target;

    private InvalidationSets() {}

    private InvalidationTarget target(char kind, String name) {
        InvalidationTarget[] byKind = targets.computeIfAbsent(name, k -> new InvalidationTarget[4]);
        int i = kind == '#' ? 0 : kind == '.' ? 1 : kind == '[' ? 2 : 3;
        if (byKind[i] == null) byKind[i] = InvalidationTarget.single(kind, name);
        return byKind[i];
    }

    /** 規則の並びから無効化セットを作る。 */
    public static InvalidationSets build(List<StyleRule> rules) {
        InvalidationSets sets = new InvalidationSets();
        for (StyleRule rule : rules) {
            Selector selector = rule.parsedSelector();
            // 結合子も入れ子のセレクタも持たない規則は自身だけに効くので、主語の特徴は要らない
            InvalidationScope self = needsSubject(selector) ? InvalidationScope.self(InvalidationTarget.of(selector.subject(), sets.interner))
                    : InvalidationScope.SELF;
            sets.addSelector(selector, self, false, 0);
        }
        sets.targets = null;
        return sets;
    }

    /** 主語の特徴を子孫・兄弟の的へ写すことがあるか（結合子・入れ子のセレクタ・継承する {@code :lang()}・{@code :dir()}）。 */
    private static boolean needsSubject(Selector selector) {
        if (!selector.combinators().isEmpty()) return true;
        SelectorToken t = selector.subject();
        return !t.anyOfSelectors.isEmpty() || !t.notSelectors.isEmpty() || !t.nths.isEmpty() || !t.hasSelectors.isEmpty()
                || !t.langRanges.isEmpty() || !t.directions.isEmpty();
    }

    // ==========================================
    // 問い合わせ
    // ==========================================

    /** class {@code name} を付け外ししたときに影響が及ぶ範囲。どの規則も読まない class なら空。 */
    public InvalidationScope forClass(String name) {
        return InvalidationScope.union(byClass.get(name), byAttribute.get("class"));
    }

    public InvalidationScope forId(String id) {
        return InvalidationScope.union(byId.get(id), byAttribute.get("id"));
    }

    /** 属性 {@code name}（大文字小文字は区別しない）の値が変わったときに影響が及ぶ範囲（状態を決める属性の状態は {@link #forState} で引く）。 */
    public InvalidationScope forAttribute(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        InvalidationScope result = byAttribute.get(lower);
        if (lower.equals("class") || lower.equals("id") || !isFormAttribute(lower)) return result != null ? result : InvalidationScope.NONE;
        return InvalidationScope.union(result, formState);
    }

    /**
     * 欄の値と検証の状態（{@code :valid}・{@code :placeholder-shown} ほか）を読む規則が、状態の変わった要素から見て及ぶ範囲。{@link #isFormAttribute} の
     * 属性なら {@link #forAttribute} が含む。{@code <form>}・{@code <fieldset>} の状態は中の欄で決まるので、欄が変わったときは囲むフォームについても引く。
     */
    public InvalidationScope forFormState() { return formState; }

    /** {@link io.github.bulixengine.core.l2_document.css.element_state.ElementState} のビットのどれかが変わったときに影響が及ぶ範囲。 */
    public InvalidationScope forState(int stateBits) {
        InvalidationScope result = InvalidationScope.NONE;
        for (int bits = stateBits & 0x7FFFFFFF; bits != 0; bits &= bits - 1) {
            result = InvalidationScope.union(result, byState[Integer.numberOfTrailingZeros(bits)]);
        }
        return result;
    }

    /**
     * 子の挿入・削除・並べ替えが、子の並びの変わった親から見て及ぶ範囲（{@code REACH_*} のビット。BX-265）。親の子のうちどれを解き直すかは
     * 含めない（{@link #followReach} ほかの位置の届く範囲から、箱の木が求める。{@code SiblingWindow}）。
     */
    public int childListReach() { return childListReach; }

    /** 位置の届く範囲（BX-267。欄の説明を参照）: 窓の後ろの数・前から / 後ろから数えた位置の境（{@link #UNBOUNDED} は限り無し）・窓の前の全て。 */
    public int followReach() { return followReach; }
    public int startBound() { return startBound; }
    public int endBound() { return endBound; }
    public boolean wholePrefix() { return wholePrefix; }

    /** {@code :has()} の持ち主の範囲（{@code HAS_*} のビット。{@code :has()} を使わなければ 0）。 */
    public int hasReach() { return hasReach; }

    /** {@link #HAS_SIBLINGS} の持ち主が前へ何個目の兄弟までにいるか（{@link #UNBOUNDED} は限り無し）。 */
    public int hasSiblingReach() { return hasSiblingReach; }

    /** どの規則も、変化を見張る必要のない（class・属性・状態・構造のどれにも依存しない）シートか。 */
    public boolean isEmpty() {
        for (InvalidationScope s : byState) if (s != null) return false;
        return byClass.isEmpty() && byId.isEmpty() && byAttribute.isEmpty() && childListReach == 0 && formState.isEmpty();
    }

    /** 欄の値と検証の状態に効く属性（小文字）か。 */
    public static boolean isFormAttribute(String name) {
        return switch (name) {
            case "value", "placeholder", "required", "pattern", "min", "max", "step", "minlength", "maxlength",
                 "readonly", "disabled", "type", "contenteditable", "checked", "multiple", "size", "selected", "form", "name" -> true;
            default -> false;
        };
    }

    // ==========================================
    // 作る
    // ==========================================

    /**
     * セレクタの複合セレクタを主語から左へ辿り、各複合セレクタの特徴を、そこから主語までの範囲つきで記録する。
     *
     * @param scope   この {@code selector} の主語の要素から見た、スタイルの変わり得る範囲
     * @param viaHas  {@code :has()} の中のセレクタなら、変化は祖先・先行する兄弟に及ぶ
     * @param offset  主語と同じ兄弟の並びにある、主語より後ろの要素で一致が決まる段の数（BX-267。{@code :is(.a) + .b} の {@code :is()}
     *                の中は 1。{@link #UNBOUNDED} は {@code ~} を挟む）
     */
    private void addSelector(Selector selector, InvalidationScope scope, boolean viaHas, int offset) {
        List<SelectorToken> compounds = selector.compounds();
        String combinators = selector.combinators();
        InvalidationScope current = scope;
        for (int i = compounds.size() - 1; i >= 0; i--) {
            addCompound(compounds.get(i), current, i == compounds.size() - 1, viaHas, offset);
            if (i > 0) {
                char c = combinators.charAt(i - 1);
                // 隣接・一般兄弟結合子の右の要素は、兄弟の挿入・削除で一致が変わる（その要素から見た主語の範囲へ及ぶ）
                if (c == '+' || c == '~') childListReach |= reachFromChild(current);
                // 兄弟の並びの中の段: + は 1 つ前、~ は前の全て。子孫・子の結合子で祖先の並びへ移る
                offset = c == '+' ? (offset == UNBOUNDED ? UNBOUNDED : offset + 1) : c == '~' ? UNBOUNDED : 0;
                if (c == '+' || c == '~') followReach = Math.max(followReach, offset);
                boolean sibling = c == '+' || c == '~';
                current = current.across(c, sibling && current.descendants() != null ? InvalidationTarget.of(compounds.get(i), interner) : null);
            }
        }
    }

    private void addCompound(SelectorToken token, InvalidationScope scope, boolean isSubject, boolean viaHas, int offset) {
        if (token.id != null) add(byId, token.id, scope);
        for (String c : token.classes) add(byClass, c, scope);
        for (Selector.AttrMatcher m : token.attrMatchers) add(byAttribute, m.name(), scope);
        int stateBits = token.stateFlags | token.absentStateFlags;
        for (int bits = stateBits & 0x7FFFFFFF; bits != 0; bits &= bits - 1) {
            int bit = Integer.numberOfTrailingZeros(bits);
            byState[bit] = InvalidationScope.union(byState[bit], scope.recorded());
        }
        if (!token.nths.isEmpty()) childListReach |= reachFromChild(scope);
        for (Selector.Nth nth : token.nths) addPositionBound(nth, offset);
        if (token.has(Condition.EMPTY)) childListReach |= reachFromParent(scope);
        if ((token.conditions & Condition.FORM_STATE) != 0) formState = InvalidationScope.union(formState, scope.recorded());
        if ((token.conditions & Condition.DOCUMENT_STATE) != 0) add(byAttribute, "id", scope);
        if (!token.langRanges.isEmpty()) {
            InvalidationScope sub = scope.withSubtree();
            add(byAttribute, "lang", sub);
            add(byAttribute, "xml:lang", sub);
        }
        if (!token.directions.isEmpty()) {
            add(byAttribute, "dir", scope.withSubtree());
            add(byAttribute, "value", scope); // dir=auto の欄の向きは値で決まる（Directionality。BX-411）
        }
        if (token.has(Condition.LINK)) add(byAttribute, "href", scope);
        if (token.has(Condition.REQUIRED) || token.has(Condition.OPTIONAL)) add(byAttribute, "required", scope);

        boolean outer = subjectChain, owner = outer && isSubject;
        try {
            subjectChain = owner; // :is()・:not() の中の主語は、この複合セレクタと同じ要素（範囲もそのまま）
            for (Selector not : token.notSelectors) addSelector(not, scope, viaHas, offset);
            for (List<Selector> group : token.anyOfSelectors) {
                for (Selector s : group) addSelector(s, scope, viaHas, offset);
            }
            subjectChain = false;
            for (Selector.Nth nth : token.nths) {
                // of S の主語は数える兄弟（どれかは決まらない）なので、段に限りが無い
                for (Selector s : nth.of()) addSelector(s, structureScope(scope), viaHas, UNBOUNDED);
            }
            for (List<RelativeSelector> group : token.hasSelectors) {
                for (RelativeSelector relative : group) {
                    // :has() の中の :has() の持ち主は外の持ち主の子孫・兄弟の側にいるので、外の持ち主の範囲に収まる
                    boolean near = owner && !nestsCombinators(relative.selector());
                    if (!viaHas) addHasOwner(relative, near);
                    // :has() の中の変化は、持ち主（このセレクタの複合セレクタ）の側から見ると祖先・先行する兄弟に及ぶ。
                    // 持ち主が主語でない・中の選択子が持ち主の外を読むなら、そこから先の関係を正確には追えないので文書全体にする。箱の木は、
                    // この範囲に現れない変化（子の出入りと文字）でだけ全体を解き直す（NonLocalReach#wholeTree。BX-411）
                    InvalidationScope inner = near ? InvalidationScope.owners(siblingSteps(relative)) : InvalidationScope.WHOLE;
                    addSelector(relative.selector(), inner, true, UNBOUNDED); // 持ち主は箱の木が hasReach から解き直す
                }
            }
        } finally {
            subjectChain = outer;
        }
    }

    /**
     * 主語の側の {@code :has()} の持ち主の範囲（BX-262 ⑩）: 持ち主が主語でない・引数の中の入れ子の {@code :is()}・{@code :not()}・{@code :where()}・
     * {@code of S} が結合子を持つなら絞れない。先頭が {@code +}・{@code ~} なら兄弟で、{@code +} の連なりの数だけ前（{@code ~} があれば限り無し。
     * {@code :has()} の中の {@code :has()} は仕様で無効なので、パーサが規則ごと捨てる）。
     */
    private void addHasOwner(RelativeSelector relative, boolean near) {
        if (!near) {
            hasReach |= HAS_ELSEWHERE;
            return;
        }
        hasReach |= HAS_ANCESTORS;
        int k = siblingSteps(relative);
        if (k == 0) return;
        hasReach |= HAS_SIBLINGS;
        hasSiblingReach = Math.max(hasSiblingReach, k);
    }

    /**
     * 相対セレクタの先頭の兄弟の結合子の連なりが、持ち主から何個後ろの兄弟まで届くか（{@code + X} は 1、{@code + A + X} は 2、{@code ~} を
     * 含めば {@link #UNBOUNDED}、兄弟で始まらなければ 0）。子孫・子へ移った先は兄弟の子孫で、持ち主から見て前の兄弟の数は増えない。
     */
    static int siblingSteps(RelativeSelector relative) {
        char lead = relative.combinator();
        if (lead != '+' && lead != '~') return 0;
        int k = lead == '~' ? UNBOUNDED : 1;
        for (char c : relative.selector().combinators().toCharArray()) {
            if (c == '~') k = UNBOUNDED;
            else if (c != '+') break;
            else if (k != UNBOUNDED) k++;
        }
        return k;
    }

    /** {@code :has()} の引数の中に、結合子を持つ入れ子の選択子（{@code :is()}・{@code :not()}・{@code :where()}・{@code of S}）があるか。 */
    private static boolean nestsCombinators(Selector selector) {
        for (SelectorToken t : selector.compounds()) {
            List<Selector> lists = new java.util.ArrayList<>(t.notSelectors);
            for (List<Selector> g : t.anyOfSelectors) lists.addAll(g);
            for (Selector.Nth nth : t.nths) lists.addAll(nth.of());
            for (Selector s : lists) if (!s.combinators().isEmpty() || nestsCombinators(s)) return true;
        }
        return false;
    }

    /**
     * 位置の条件 1 つが届く範囲（BX-267）: 型・{@code of S} で数える位置は窓の中の型で変わるので窓の後ろ（後ろから数えるなら前）の全て。{@code An+B}
     * は一致が {@code B} 以下（{@code A <= 0}）か {@code B} 以上の全て（{@code A = 1}）ならその境まで。前から数える境は主語までの {@code offset} 段を足す。
     */
    private void addPositionBound(Selector.Nth nth, int offset) {
        if (nth.ofType() || nth.hasFilter()) {
            if (nth.fromEnd()) wholePrefix = true;
            else followReach = UNBOUNDED;
            return;
        }
        int bound = nth.a() <= 0 ? Math.max(nth.b(), 0) : nth.a() == 1 ? Math.max(nth.b() - 1, 0) : UNBOUNDED;
        if (nth.fromEnd()) endBound = Math.max(endBound, bound);
        else startBound = Math.max(startBound, bound > UNBOUNDED - offset ? UNBOUNDED : bound + offset);
    }

    /**
     * {@code of S} の中の変化が及ぶ範囲: S に一致するかが変わった要素 E は、自身の一致に加えて、同じ親の子の数える位置を変える（前から数えれば
     * 後続の兄弟、後ろから数えれば先行する兄弟）。複合セレクタが主語（と {@code :has()} の持ち主）なら、自身・持ち主と、後続の兄弟のうち主語の特徴を
     * 持つもの・先行する兄弟。子孫・兄弟の側の範囲なら（{@code :nth-child(1 of .x) .y}: E の子孫と兄弟の子孫に及ぶ）兄弟の部分木まで追えないので
     * 文書全体にする（以前は E の部分木を見落としていた）。
     */
    private static InvalidationScope structureScope(InvalidationScope scope) {
        if (scope.wholeTree() || scope.descendants() != null || scope.siblings() != null || scope.subtreeSiblings() != null) {
            return InvalidationScope.WHOLE;
        }
        InvalidationTarget subject = scope.subject() != null ? scope.subject() : InvalidationTarget.ANY;
        return InvalidationScope.union(scope, InvalidationScope.positionPeers(subject));
    }

    /**
     * 兄弟の中の位置で一致が変わる要素（子の並びの変わった親の子）から見た主語の範囲 {@code scope} を、親から見た範囲にする。自身・兄弟は
     * 親の子の解き直しで足りる。祖先・先行する兄弟は {@code :has()} の持ち主で、箱の木が {@link #hasReach} から解き直す。
     */
    private static int reachFromChild(InvalidationScope scope) {
        int reach = 0;
        if (scope.descendants() != null || scope.subtreeSiblings() != null) reach |= REACH_CHILD_SUBTREES;
        if (scope.wholeTree()) reach |= REACH_WHOLE_TREE;
        return reach;
    }

    /** {@code :empty} を読む要素（子の並びの変わった親自身）から見た主語の範囲を、親から見た範囲にする（自身は親の印で足りる）。 */
    private static int reachFromParent(InvalidationScope scope) {
        int reach = 0;
        if (scope.descendants() != null) reach |= REACH_CHILD_SUBTREES;
        if (scope.siblings() != null) reach |= REACH_PARENT_SIBLINGS;
        if (scope.subtreeSiblings() != null) reach |= REACH_PARENT_SIBLINGS | REACH_PARENT_SIBLING_SUBTREES;
        if (scope.wholeTree()) reach |= REACH_WHOLE_TREE;
        return reach;
    }

    private static void add(Map<String, InvalidationScope> map, String key, InvalidationScope scope) {
        map.merge(key, scope.recorded(), InvalidationScope::union);
    }
}
