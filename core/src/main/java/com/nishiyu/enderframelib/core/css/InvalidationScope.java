package com.nishiyu.enderframelib.core.css;

/**
 * 変化した要素 X から見て、スタイルが変わり得る要素の範囲（M7-4b。Blink の自身・子孫・兄弟の invalidation set に当たる）。不変。
 *
 * <ul>
 *   <li>{@link #self}: X 自身。</li>
 *   <li>{@link #descendants}: X の子孫のうち的（{@link InvalidationTarget}）に合う要素。{@code .x .y} の {@code .x} が変わったら {@code .y} だけ。</li>
 *   <li>{@link #siblings}: X の後続の兄弟のうち、前から {@link #siblingSpan} 個目まで（{@code +} の連なりの数。{@code ~} があれば
 *       {@link InvalidationSets#UNBOUNDED}）で的に合う要素。{@code .x + .y} なら直後の 1 個が {@code .y} のときだけ。</li>
 *   <li>{@link #subtreeSiblings}・{@link #subtreeTargets}: 後続の兄弟（前から {@link #subtreeSpan} 個目まで）のうち {@link #subtreeSiblings} に合う
 *       ものの子孫で、{@link #subtreeTargets} に合う要素。{@code .x + .y .z} の {@code .x} が変わったら、直後の {@code .y} の中の {@code .z}。</li>
 *   <li>{@link #ancestors}・{@link #precedingSiblings}: {@code :has()} の持ち主（祖先・先行する兄弟）。</li>
 *   <li>{@link #wholeTree}: 範囲を絞れない。文書全体を見る。</li>
 * </ul>
 *
 * <p>以前は範囲を関係の集合（{@code Set<Relation>}）だけで持ち、子孫は部分木を全て、兄弟は後続を全て解き直していた（{@code .x .y} の
 * {@code .x} を {@code body} に付けると文書の全ての要素を照合し直し、{@code .x + .y} で 1 万行の先頭の class を変えると 1 万行を台帳に積んだ）。</p>
 *
 * <p>{@link #subject} は組み立ての途中だけ使う: 範囲を左の複合セレクタへ移すとき、自身（主語）を子孫・兄弟の的に変える特徴。</p>
 */
public final class InvalidationScope {

    public static final InvalidationScope NONE = new InvalidationScope(false, null, null, 0, null, 0, null, null, false, false, false);
    public static final InvalidationScope WHOLE = new InvalidationScope(false, null, null, 0, null, 0, null, null, false, false, true);
    /** 自身だけ（主語の特徴を持たない。表に積む値と、結合子も入れ子のセレクタも持たない規則の主語）。 */
    public static final InvalidationScope SELF = new InvalidationScope(true, null, null, 0, null, 0, null, null, false, false, false);

    private final boolean self;
    private final InvalidationTarget subject;
    private final InvalidationTarget descendants;
    private final int siblingSpan;
    private final InvalidationTarget siblings;
    private final int subtreeSpan;
    private final InvalidationTarget subtreeSiblings, subtreeTargets;
    private final boolean ancestors, precedingSiblings, wholeTree;

    private InvalidationScope(boolean self, InvalidationTarget subject, InvalidationTarget descendants, int siblingSpan,
                              InvalidationTarget siblings, int subtreeSpan, InvalidationTarget subtreeSiblings,
                              InvalidationTarget subtreeTargets, boolean ancestors, boolean precedingSiblings, boolean wholeTree) {
        this.self = self;
        this.subject = self ? subject : null;
        this.descendants = descendants;
        this.siblingSpan = siblings == null ? 0 : siblingSpan;
        this.siblings = this.siblingSpan == 0 ? null : siblings;
        this.subtreeSpan = subtreeSiblings == null || subtreeTargets == null ? 0 : subtreeSpan;
        this.subtreeSiblings = this.subtreeSpan == 0 ? null : subtreeSiblings;
        this.subtreeTargets = this.subtreeSpan == 0 ? null : subtreeTargets;
        this.ancestors = ancestors;
        this.precedingSiblings = precedingSiblings;
        this.wholeTree = wholeTree;
    }

    /** 主語の要素自身（{@code subject} はその要素が必ず持つ特徴）。 */
    static InvalidationScope self(InvalidationTarget subject) {
        return new InvalidationScope(true, subject, null, 0, null, 0, null, null, false, false, false);
    }

    /** {@code :has()} の持ち主の範囲: 祖先（{@code siblings} なら先行する兄弟も）。 */
    static InvalidationScope owners(boolean siblings) {
        return new InvalidationScope(false, null, null, 0, null, 0, null, null, true, siblings, false);
    }

    /** 兄弟の中の位置が変わった要素の兄弟: 後続の兄弟のうち {@code t} に合うもの（前から数える位置）と、先行する兄弟（後ろから数える位置）。 */
    static InvalidationScope positionPeers(InvalidationTarget t) {
        return new InvalidationScope(false, null, null, InvalidationSets.UNBOUNDED, t, 0, null, null, false, true, false);
    }

    // ---- 問い合わせ

    public boolean self() { return self; }
    /** 子孫の的（null は子孫に及ばない。{@link InvalidationTarget#ANY} は部分木の全て）。 */
    public InvalidationTarget descendants() { return descendants; }
    public int siblingSpan() { return siblingSpan; }
    public InvalidationTarget siblings() { return siblings; }
    public int subtreeSpan() { return subtreeSpan; }
    public InvalidationTarget subtreeSiblings() { return subtreeSiblings; }
    public InvalidationTarget subtreeTargets() { return subtreeTargets; }
    public boolean ancestors() { return ancestors; }
    public boolean precedingSiblings() { return precedingSiblings; }
    public boolean wholeTree() { return wholeTree; }

    public boolean isEmpty() {
        return !self && descendants == null && siblings == null && subtreeSiblings == null && !ancestors && !precedingSiblings && !wholeTree;
    }

    // ---- 組み立て

    /** 和（どちらかで変わり得る要素の全て）。片方がもう片方を含むなら、新しい値を作らずにそれを返す。 */
    public static InvalidationScope union(InvalidationScope a, InvalidationScope b) {
        if (a == null || a.isEmpty()) return b == null ? NONE : b;
        if (b == null || b.isEmpty() || covers(a, b)) return a;
        if (covers(b, a)) return b;
        return new InvalidationScope(a.self || b.self, InvalidationTarget.or(a.subjectTarget(), b.subjectTarget()),
                InvalidationTarget.or(a.descendants, b.descendants),
                Math.max(a.siblingSpan, b.siblingSpan), InvalidationTarget.or(a.siblings, b.siblings),
                Math.max(a.subtreeSpan, b.subtreeSpan), InvalidationTarget.or(a.subtreeSiblings, b.subtreeSiblings),
                InvalidationTarget.or(a.subtreeTargets, b.subtreeTargets),
                a.ancestors || b.ancestors, a.precedingSiblings || b.precedingSiblings, a.wholeTree || b.wholeTree);
    }

    /** {@code a} が {@code b} の範囲を全て含むか（確保しない）。 */
    private static boolean covers(InvalidationScope a, InvalidationScope b) {
        if (a == b) return true;
        return (a.self || !b.self) && InvalidationTarget.covers(a.subjectTarget(), b.subjectTarget())
                && InvalidationTarget.covers(a.descendants, b.descendants)
                && a.siblingSpan >= b.siblingSpan && InvalidationTarget.covers(a.siblings, b.siblings)
                && a.subtreeSpan >= b.subtreeSpan && InvalidationTarget.covers(a.subtreeSiblings, b.subtreeSiblings)
                && InvalidationTarget.covers(a.subtreeTargets, b.subtreeTargets)
                && (a.ancestors || !b.ancestors) && (a.precedingSiblings || !b.precedingSiblings) && (a.wholeTree || !b.wholeTree);
    }

    /** 表に積む形（組み立ての途中だけ使う主語の特徴を外す）。 */
    InvalidationScope recorded() {
        if (subject == null) return this;
        if (descendants == null && siblings == null && subtreeSiblings == null && !ancestors && !precedingSiblings && !wholeTree) return SELF;
        return new InvalidationScope(true, null, descendants, siblingSpan, siblings, subtreeSpan, subtreeSiblings, subtreeTargets,
                ancestors, precedingSiblings, wholeTree);
    }

    /** 主語の特徴（自身を含まなければ null、特徴を持たない主語なら {@link InvalidationTarget#ANY}）。 */
    private InvalidationTarget subjectTarget() {
        return !self ? null : subject != null ? subject : InvalidationTarget.ANY;
    }

    /**
     * 左の複合セレクタの要素 X が、右の複合セレクタの要素 M と結合子 {@code c} の関係にあるとき、M から見た範囲（この値）を
     * X から見た範囲にする。兄弟の結合子は段を 1 つ（{@code ~} は限り無く）延ばし、M の子孫に及ぶなら M の特徴 {@code right} で兄弟を絞る
     * （{@code right} は兄弟の結合子で子孫に及ぶときだけ読む）。
     */
    InvalidationScope across(char c, InvalidationTarget right) {
        if (c == '+' || c == '~') {
            int step = c == '~' ? InvalidationSets.UNBOUNDED : 1;
            InvalidationTarget sib = subjectTarget();
            int sibSpan = self ? step : 0;
            if (siblings != null) { sib = InvalidationTarget.or(sib, siblings); sibSpan = Math.max(sibSpan, extend(siblingSpan, c)); }
            InvalidationTarget subSiblings = null, subTargets = null;
            int subSpan = 0;
            if (descendants != null) { subSiblings = right != null ? right : InvalidationTarget.ANY; subTargets = descendants; subSpan = step; }
            if (subtreeSiblings != null) {
                subSiblings = InvalidationTarget.or(subSiblings, subtreeSiblings);
                subTargets = InvalidationTarget.or(subTargets, subtreeTargets);
                subSpan = Math.max(subSpan, extend(subtreeSpan, c));
            }
            // :has() の持ち主は X と同じ親の下（X の祖先の祖先）なので祖先は変わらない。先行する兄弟の持ち主は追えない
            return new InvalidationScope(false, null, null, sibSpan, sib, subSpan, subSiblings, subTargets,
                    ancestors, false, wholeTree || precedingSiblings);
        }
        // 子孫・子の結合子: X は M の祖先なので、M から見た範囲が自身・子孫・兄弟なら X の子孫に収まる（的は変わらない）
        InvalidationTarget desc = InvalidationTarget.or(InvalidationTarget.or(subjectTarget(), descendants),
                InvalidationTarget.or(siblings, subtreeTargets));
        return new InvalidationScope(false, null, desc, 0, null, 0, null, null, ancestors, precedingSiblings, wholeTree);
    }

    private static int extend(int span, char c) {
        return c == '~' || span == InvalidationSets.UNBOUNDED ? InvalidationSets.UNBOUNDED : span + 1;
    }

    /**
     * 範囲の要素の子孫まで広げる（継承する {@code lang}・{@code dir} が変わったとき: X と X の子孫の {@code :lang()} が変わるので、X 自身と、
     * 範囲が指す的の全てを X の子孫からも探す）。祖先・兄弟の持ち主を含めば絞れない。
     */
    InvalidationScope withSubtree() {
        InvalidationTarget all = (ancestors || precedingSiblings || wholeTree) ? InvalidationTarget.ANY
                : InvalidationTarget.or(InvalidationTarget.or(subjectTarget(), descendants), InvalidationTarget.or(siblings, subtreeTargets));
        if (all == null) all = InvalidationTarget.ANY;
        return union(this, new InvalidationScope(true, subjectTarget() != null ? subjectTarget() : InvalidationTarget.ANY, all, 0, null, 0,
                null, null, false, false, false));
    }

    /** 組み立ての途中の主語の特徴（自身を含まなければ null）。 */
    InvalidationTarget subject() { return subject; }

    @Override
    public String toString() {
        if (isEmpty()) return "none";
        StringBuilder sb = new StringBuilder();
        if (wholeTree) sb.append(" whole");
        if (self) sb.append(" self");
        if (descendants != null) sb.append(" desc[").append(descendants).append(']');
        if (siblings != null) sb.append(" sib").append(span(siblingSpan)).append('[').append(siblings).append(']');
        if (subtreeSiblings != null) {
            sb.append(" sibsub").append(span(subtreeSpan)).append('[').append(subtreeSiblings).append(" > ").append(subtreeTargets).append(']');
        }
        if (ancestors) sb.append(" ancestors");
        if (precedingSiblings) sb.append(" preceding");
        return sb.substring(1);
    }

    private static String span(int n) { return n == InvalidationSets.UNBOUNDED ? "~" : String.valueOf(n); }
}
