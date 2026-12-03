package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.Selector.DocumentPseudoClass;
import com.nishiyu.enderframelib.core.css.Selector.RelativeSelector;
import com.nishiyu.enderframelib.core.css.Selector.SelectorToken;
import com.nishiyu.enderframelib.core.css.StyleSheet.StyleRule;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * セレクタから作る無効化セット: 「どの class / id / 属性 / 状態の変化が、変化した要素から見てどの範囲の要素の
 * スタイルを変え得るか」の表（Blink の invalidation set に当たる）。
 *
 * 何が壊れていたか: 以前は何かが変わると文書全体のスタイルを作り直す（{@code markAllDirty}）か、
 * 状態の変わった要素の部分木だけを汚すかのどちらかで、{@code .a + .b} や {@code .a:has(.b)} のように
 * 兄弟や祖先に効く規則は、後者では取りこぼし、前者では過剰だった。
 * ここでは規則ごとに、変化する特徴（class・id・属性・状態）が複合セレクタのどこにあるかと、そこから主語（選ばれる要素）
 * までの結合子の連なりを辿り、影響が及ぶ範囲を {@link Relation} の集合として持つ。
 * 再スタイルの側（R5 のインクリメンタル・パイプライン）は、変化した要素について
 * {@link #forClass} などを引き、返った範囲の要素だけを汚せばよい。
 */
public final class InvalidationSets {

    /**
     * 変化した要素 X から見て、スタイルが変わり得る要素の範囲。
     */
    public enum Relation {
        /** X 自身。 */
        SELF,
        /** X の子孫（子を含む）。{@code .x .y}・{@code .x > .y} の {@code .x} が変わったとき。 */
        DESCENDANTS,
        /** X の後続の兄弟。{@code .x + .y}・{@code .x ~ .y} の {@code .x} が変わったとき。 */
        FOLLOWING_SIBLINGS,
        /** X の後続の兄弟とその子孫。{@code .x + .y .z} の {@code .x} が変わったとき。 */
        FOLLOWING_SIBLINGS_SUBTREE,
        /** X の祖先。{@code .p:has(.x)} の {@code .x} が変わったとき。 */
        ANCESTORS,
        /** X の先行する兄弟。{@code .p:has(+ .x)} の {@code .x} が変わったとき。 */
        PRECEDING_SIBLINGS,
        /** 範囲を絞れない（{@code :has()} の持ち主が主語でないなど）。文書全体を見る。 */
        WHOLE_TREE
    }

    private final Map<String, Set<Relation>> byClass = new HashMap<>();
    private final Map<String, Set<Relation>> byId = new HashMap<>();
    private final Map<String, Set<Relation>> byAttribute = new HashMap<>();
    private final Map<Integer, Set<Relation>> byState = new HashMap<>();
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
    /** 位置の範囲に限りが無い（{@link #followReach}・{@link #startBound}・{@link #endBound}）。 */
    public static final int UNBOUNDED = Integer.MAX_VALUE;
    /**
     * 子の並びの変わった窓（前後で同じ節が続く所を除く）から見て一致が変わり得る子（M5-13。数える要素の数）: 窓の後ろで数が変わらなくても届く数
     * （{@code +} の連なり。{@code ~} と型・{@code of S} で前から数える規則は全て）・数が変わったとき前から / 後ろから数えた 0 始まりの位置の境
     * （{@code :first-child} は 1。{@code A > 1} の {@code An+B} は限り無し。前から数える境は {@code +} の連なりの分だけ広げる）・窓の前の全て。
     */
    private int followReach, startBound, endBound;
    private boolean wholePrefix;
    /**
     * {@code :has()} の持ち主が、{@code :has()} の中で変わった要素から見てどこにあるか（{@code HAS_*} のビット。M6f ⑩）。持ち主が主語の
     * 複合セレクタなら祖先（{@code :has(+ X)}・{@code :has(~ X)} なら祖先とその先行する兄弟）で、箱の木はそこだけを解き直す。
     */
    private int hasReach;
    /**
     * {@code :has()} の持ち主がいる所: 祖先・祖先とその先行する兄弟・絞れない（主語でない複合セレクタ・{@code of S} の中・{@code :has()} の中で
     * 結合子を持つ {@code :is()} などが持ち主の外の要素を読む〔{@code .a:has(:is(.x .b))} の {@code .x} は持ち主の祖先でもよい〕）。
     */
    public static final int HAS_ANCESTORS = 1, HAS_SIBLINGS = 2, HAS_ELSEWHERE = 4;
    /** {@link #HAS_SIBLINGS} の持ち主が、変わった要素（とその祖先）から前へ数えて何個目の兄弟までにいるか（{@code ~} を含めば {@link #UNBOUNDED}）。 */
    private int hasSiblingReach;
    /** 作る途中で、今の複合セレクタが規則の主語の要素を指すか（{@code :is()}・{@code :not()} の中の主語も同じ要素）。 */
    private boolean subjectChain = true;
    /** 入力の値や検証の状態（{@code :valid}・{@code :placeholder-shown} など）が及ぶ範囲。 */
    private final Set<Relation> formState = EnumSet.noneOf(Relation.class);
    @SuppressWarnings("unchecked")
    private final Set<Relation>[] stateCache = new Set[64];

    private InvalidationSets() {}

    /** 規則の並びから無効化セットを作る。 */
    public static InvalidationSets build(List<StyleRule> rules) {
        InvalidationSets sets = new InvalidationSets();
        for (StyleRule rule : rules) {
            sets.addSelector(rule.parsedSelector(), EnumSet.of(Relation.SELF), false, 0);
        }
        return sets;
    }

    // ==========================================
    // 問い合わせ
    // ==========================================

    /** class {@code name} を付け外ししたときに影響が及ぶ範囲。どの規則も読まない class なら空。 */
    public Set<Relation> forClass(String name) {
        return union(byClass.get(name), byAttribute.get("class"));
    }

    public Set<Relation> forId(String id) {
        return union(byId.get(id), byAttribute.get("id"));
    }

    /** 属性 {@code name}（大文字小文字は区別しない）の値が変わったときに影響が及ぶ範囲。 */
    public Set<Relation> forAttribute(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        Set<Relation> result = union(byAttribute.get(lower));
        if (lower.equals("class") || lower.equals("id")) return result;
        if (isFormAttribute(lower)) result.addAll(formState);
        return result;
    }

    /** {@link ElementState} のビットのどれかが変わったときに影響が及ぶ範囲。 */
    public Set<Relation> forState(int stateBits) {
        if (stateBits >= 0 && stateBits < stateCache.length) {
            Set<Relation> cached = stateCache[stateBits];
            if (cached != null) return cached;
        }
        Set<Relation> result = EnumSet.noneOf(Relation.class);
        for (Map.Entry<Integer, Set<Relation>> e : byState.entrySet()) {
            if ((e.getKey() & stateBits) != 0) result.addAll(e.getValue());
        }
        if (stateBits >= 0 && stateBits < stateCache.length) {
            Set<Relation> immutable = Set.copyOf(result);
            stateCache[stateBits] = immutable;
            return immutable;
        }
        return result;
    }

    /**
     * 子の挿入・削除・並べ替えが、子の並びの変わった親から見て及ぶ範囲（{@code REACH_*} のビット。M5-11）。親の子のうちどれを解き直すかは
     * 含めない（{@link #followReach} ほかの位置の届く範囲から、箱の木が求める。{@code SiblingWindow}）。
     */
    public int childListReach() { return childListReach; }

    /** 位置の届く範囲（M5-13。欄の説明を参照）: 窓の後ろの数・前から / 後ろから数えた位置の境（{@link #UNBOUNDED} は限り無し）・窓の前の全て。 */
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
        return byClass.isEmpty() && byId.isEmpty() && byAttribute.isEmpty() && byState.isEmpty()
                && childListReach == 0 && formState.isEmpty();
    }

    private static Set<Relation> union(Set<Relation>... sets) {
        Set<Relation> result = EnumSet.noneOf(Relation.class);
        for (Set<Relation> s : sets) {
            if (s != null) result.addAll(s);
        }
        return result;
    }

    private static boolean isFormAttribute(String name) {
        return switch (name) {
            case "value", "placeholder", "required", "pattern", "min", "max", "step", "minlength", "maxlength",
                 "readonly", "disabled", "type", "contenteditable", "checked", "multiple" -> true;
            default -> false;
        };
    }

    // ==========================================
    // 作る
    // ==========================================

    /**
     * セレクタの複合セレクタを主語から左へ辿り、各複合セレクタの特徴を、そこから主語までの関係つきで記録する。
     *
     * @param relation  この {@code selector} の主語が、記録の起点（変化する要素）から見てどの範囲か
     * @param viaHas    {@code :has()} の中のセレクタなら、変化は祖先・先行する兄弟に及ぶ
     * @param offset    主語と同じ兄弟の並びにある、主語より後ろの要素で一致が決まる段の数（M5-13。{@code :is(.a) + .b} の {@code :is()}
     *                  の中は 1。{@link #UNBOUNDED} は {@code ~} を挟む）
     */
    private void addSelector(Selector selector, Set<Relation> relation, boolean viaHas, int offset) {
        List<SelectorToken> compounds = selector.compounds();
        List<Character> combinators = selector.combinators();
        Set<Relation> current = relation;
        for (int i = compounds.size() - 1; i >= 0; i--) {
            addCompound(compounds.get(i), current, i == compounds.size() - 1, viaHas, offset);
            if (i > 0) {
                char c = combinators.get(i - 1);
                // 隣接・一般兄弟結合子の右の要素は、兄弟の挿入・削除で一致が変わる（その要素から見た主語の範囲へ及ぶ）
                if (c == '+' || c == '~') childListReach |= reachFromChild(current);
                // 兄弟の並びの中の段: + は 1 つ前、~ は前の全て。子孫・子の結合子で祖先の並びへ移る
                offset = c == '+' ? (offset == UNBOUNDED ? UNBOUNDED : offset + 1) : c == '~' ? UNBOUNDED : 0;
                if (c == '+' || c == '~') followReach = Math.max(followReach, offset);
                current = compose(c, current);
            }
        }
    }

    /**
     * 左の複合セレクタの要素 X が、右の複合セレクタの要素 M と結合子 {@code c} の関係にあるとき、
     * M から見た範囲 {@code fromM} を X から見た範囲にする。
     */
    private static Set<Relation> compose(char c, Set<Relation> fromM) {
        Set<Relation> out = EnumSet.noneOf(Relation.class);
        for (Relation r : fromM) {
            if (c == '+' || c == '~') {
                switch (r) {
                    case SELF -> out.add(Relation.FOLLOWING_SIBLINGS);
                    case DESCENDANTS -> out.add(Relation.FOLLOWING_SIBLINGS_SUBTREE);
                    case FOLLOWING_SIBLINGS, FOLLOWING_SIBLINGS_SUBTREE -> out.add(r);
                    // :has() の持ち主は X と同じ親の下にある（X の祖先の祖先）ので、祖先への範囲は変わらない
                    case ANCESTORS -> out.add(Relation.ANCESTORS);
                    default -> out.add(Relation.WHOLE_TREE);
                }
            } else {
                // 子孫・子の結合子: X は M の祖先なので、M から見た範囲が子孫・兄弟なら X の子孫に収まる。
                // :has() の持ち主が M の祖先（または先行する兄弟）なら、X の祖先（または先行する兄弟）でもある
                switch (r) {
                    case ANCESTORS -> out.add(Relation.ANCESTORS);
                    case PRECEDING_SIBLINGS -> out.add(Relation.PRECEDING_SIBLINGS);
                    case WHOLE_TREE -> out.add(Relation.WHOLE_TREE);
                    default -> out.add(Relation.DESCENDANTS);
                }
            }
        }
        return out;
    }

    private void addCompound(SelectorToken token, Set<Relation> relation, boolean isSubject, boolean viaHas, int offset) {
        Set<Relation> scope = relation; // :has() の中の範囲は呼び出し側が持ち主からの向きに直してある
        if (token.id != null) add(byId, token.id, scope);
        for (String c : token.classes) add(byClass, c, scope);
        for (Selector.AttrMatcher m : token.attrMatchers) add(byAttribute, m.name(), scope);
        for (int bit = 0; bit < 31; bit++) {
            int mask = 1 << bit;
            if ((token.stateFlags & mask) != 0 || (token.absentStateFlags & mask) != 0) {
                byState.computeIfAbsent(mask, k -> EnumSet.noneOf(Relation.class)).addAll(scope);
            }
        }
        if (!token.nths.isEmpty()) childListReach |= reachFromChild(scope);
        for (Selector.Nth nth : token.nths) addPositionBound(nth, offset);
        if (token.isEmpty) childListReach |= reachFromParent(scope);
        for (DocumentPseudoClass pseudo : token.documentPseudoClasses) {
            addDocumentPseudoClass(pseudo, scope);
        }
        if (!token.langRanges.isEmpty()) add(byAttribute, "lang", subtreeOf(scope));
        if (!token.directions.isEmpty()) add(byAttribute, "dir", subtreeOf(scope));
        if (token.isLink) add(byAttribute, "href", scope);
        if (token.isRequired || token.isOptional) add(byAttribute, "required", scope);

        boolean outer = subjectChain, owner = outer && isSubject;
        try {
            subjectChain = owner; // :is()・:not() の中の主語は、この複合セレクタと同じ要素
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
                    if (!viaHas) addHasOwner(relative, owner);
                    // :has() の中の変化は、持ち主（このセレクタの複合セレクタ）の側から見ると祖先・先行する兄弟に及ぶ。
                    // 持ち主が主語でなければ、そこから先の関係を正確には追えないので文書全体にする
                    Set<Relation> inner = isSubject ? ownerScope(relative.combinator()) : EnumSet.of(Relation.WHOLE_TREE);
                    addSelector(relative.selector(), inner, true, UNBOUNDED); // 持ち主は箱の木が hasReach から解き直す
                }
            }
        } finally {
            subjectChain = outer;
        }
    }

    /**
     * 主語の側の {@code :has()} の持ち主の範囲（M6f ⑩）: 持ち主が主語でない・引数の中の入れ子の {@code :is()}・{@code :not()}・{@code :where()}・
     * {@code of S} が結合子を持つなら絞れない。先頭が {@code +}・{@code ~} なら兄弟で、{@code +} の連なりの数だけ前（{@code ~} があれば限り無し。
     * {@code :has()} の中の {@code :has()} は仕様で無効なので、パーサが規則ごと捨てる）。
     */
    private void addHasOwner(RelativeSelector relative, boolean owner) {
        if (!owner || nestsCombinators(relative.selector())) {
            hasReach |= HAS_ELSEWHERE;
            return;
        }
        hasReach |= HAS_ANCESTORS;
        char lead = relative.combinator();
        if (lead != '+' && lead != '~') return;
        hasReach |= HAS_SIBLINGS;
        int k = lead == '~' ? UNBOUNDED : 1;
        for (char c : relative.selector().combinators()) {
            if (c == '~') k = UNBOUNDED;
            else if (c != '+') break; // 子孫・子へ移った先は、兄弟の子孫（持ち主から見て前の兄弟の数は増えない）
            else if (k != UNBOUNDED) k++;
        }
        hasSiblingReach = Math.max(hasSiblingReach, k);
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
     * 位置の条件 1 つが届く範囲（M5-13）: 型・{@code of S} で数える位置は窓の中の型で変わるので窓の後ろ（後ろから数えるなら前）の全て。{@code An+B}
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

    /** 兄弟の増減が及ぶ範囲: 主語が自身・子孫・兄弟のどれでも、その親の子の並びが変わるので兄弟側に広げる。 */
    private static Set<Relation> structureScope(Set<Relation> scope) {
        Set<Relation> out = EnumSet.of(Relation.SELF, Relation.FOLLOWING_SIBLINGS_SUBTREE, Relation.PRECEDING_SIBLINGS, Relation.ANCESTORS);
        if (scope.contains(Relation.WHOLE_TREE)) out.add(Relation.WHOLE_TREE);
        return out;
    }

    /**
     * 兄弟の中の位置で一致が変わる要素（子の並びの変わった親の子）から見た主語の範囲 {@code scope} を、親から見た範囲にする。自身・兄弟は
     * 親の子の解き直しで足りる。祖先・先行する兄弟は {@code :has()} の持ち主で、箱の木が {@link #hasReach} から解き直す。
     */
    private static int reachFromChild(Set<Relation> scope) {
        int reach = 0;
        for (Relation r : scope) {
            if (r == Relation.DESCENDANTS || r == Relation.FOLLOWING_SIBLINGS_SUBTREE) reach |= REACH_CHILD_SUBTREES;
            else if (r == Relation.WHOLE_TREE) reach |= REACH_WHOLE_TREE;
        }
        return reach;
    }

    /** {@code :empty} を読む要素（子の並びの変わった親自身）から見た主語の範囲を、親から見た範囲にする（自身は親の印で足りる）。 */
    private static int reachFromParent(Set<Relation> scope) {
        int reach = 0;
        for (Relation r : scope) {
            reach |= switch (r) {
                case DESCENDANTS -> REACH_CHILD_SUBTREES;
                case FOLLOWING_SIBLINGS -> REACH_PARENT_SIBLINGS;
                case FOLLOWING_SIBLINGS_SUBTREE -> REACH_PARENT_SIBLINGS | REACH_PARENT_SIBLING_SUBTREES;
                case WHOLE_TREE -> REACH_WHOLE_TREE;
                default -> 0;
            };
        }
        return reach;
    }

    /** {@code lang} / {@code dir} は継承するので、変わった要素の部分木に及ぶ。 */
    private static Set<Relation> subtreeOf(Set<Relation> scope) {
        Set<Relation> out = EnumSet.copyOf(scope);
        out.add(Relation.SELF);
        out.add(Relation.DESCENDANTS);
        return out;
    }

    /** {@code :has()} の相対セレクタの主語が持ち主から見てどこか → 変化した主語から見た持ち主の範囲。 */
    private static Set<Relation> ownerScope(char combinator) {
        return (combinator == '+' || combinator == '~')
                ? EnumSet.of(Relation.PRECEDING_SIBLINGS, Relation.ANCESTORS)
                : EnumSet.of(Relation.ANCESTORS);
    }

    private void addDocumentPseudoClass(DocumentPseudoClass pseudo, Set<Relation> scope) {
        switch (pseudo) {
            case TARGET, DEFINED -> add(byAttribute, "id", scope);
            default -> formState.addAll(scope);
        }
    }

    private static void add(Map<String, Set<Relation>> map, String key, Set<Relation> scope) {
        map.computeIfAbsent(key, k -> EnumSet.noneOf(Relation.class)).addAll(scope);
    }
}
