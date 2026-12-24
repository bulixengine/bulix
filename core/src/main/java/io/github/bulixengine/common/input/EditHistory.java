package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlText;
import io.github.bulixengine.core.dom.node.TextControls;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 1 つのビューの取り消しとやり直しの履歴（M6a-9）。入力欄も編集の根も、1 回の操作（移動・貼り付け・変換の確定ほか）を 1 つの単位として持つ。
 *
 * <p>単位は、その操作がした変更（{@link Step}）の並びと前後の選択。取り消しは変更を後ろから元に戻すので、節は同じ実体のまま戻り、スクリプトが
 * その間に足した兄弟も残る。履歴はビューに 1 本で、別の欄の編集も新しい順に戻る（どちらも Chrome と同じ）。</p>
 *
 * <p>操作を戻せるかは、今の文書だけで決まる（{@link #next}）: 触る所が全て、利用者の今 書き替えてよい所にあること。戻せない操作は飛ばして残すので、編集を禁じた
 * 間も、ほかの対象の古い操作は戻せ、禁止を解けばまた戻せる。</p>
 */
final class EditHistory {
    /** 残す操作の数（Chrome と同じ）。 */
    static final int LIMIT = 1000;

    /** 選択（入力欄なら、節が欄で、位置が値の文字の添字）。 */
    record Selected(HtmlNode target, DomPoint anchor, DomPoint focus) {
        boolean isRange() {
            return !anchor.equals(focus);
        }
    }

    /** 元に戻せる変更 1 つ。スクリプトが先に変えた所では、できる分だけ行う（例外は投げない）。 */
    sealed interface Step permits Placed, Replaced, Valued {
        void undo();

        void redo();

        /** 変えた節（この節を変えた新しい操作を残したまま、この変更だけを戻すことはできない）。 */
        List<HtmlNode> touched();

        /** 戻してよいか（{@code redo} ならやり直してよいか）: 触る所が文書に無いか、編集できる所にある。 */
        boolean allowed(boolean redo);
    }

    /** 節 1 つの挿入（{@code added}）か取り外し。前後は、その場所の隣の節。 */
    record Placed(HtmlNode node, HtmlNode parent, @Nullable HtmlNode prev, @Nullable HtmlNode next, boolean added) implements Step {
        @Override
        public void undo() {
            place(!added);
        }

        @Override
        public void redo() {
            place(added);
        }

        @Override
        public List<HtmlNode> touched() {
            return List.of(node, parent);
        }

        @Override
        public boolean allowed(boolean redo) {
            return editable(redo == added ? parent : node.parent()); // 入れる所か、外す節の今ある所（節そのものは、編集できない島でもよい）
        }

        private void place(boolean in) {
            if (!in) {
                if (node.parent() != null) node.parent().removeChild(node);
            } else if (!DomSelectionNav.isInside(node, parent)) {
                HtmlNode ref = next != null && next.parent() == parent ? next
                        : prev != null && prev.parent() == parent ? (HtmlNode) prev.getNextSibling() : null;
                parent.insertBefore(node, ref);
            }
        }
    }

    /** 文字の節の {@code at} からの {@code removed} を {@code inserted} に替えた。 */
    record Replaced(HtmlText node, int at, String removed, String inserted) implements Step {
        @Override
        public void undo() {
            swap(inserted, removed);
        }

        @Override
        public void redo() {
            swap(removed, inserted);
        }

        @Override
        public List<HtmlNode> touched() {
            return List.of(node);
        }

        @Override
        public boolean allowed(boolean redo) {
            return editable(node);
        }

        private void swap(String was, String now) {
            int from = Math.min(at, node.getLength());
            node.replaceData(from, Math.min(was.length(), node.getLength() - from), now);
        }
    }

    private static boolean editable(@Nullable HtmlNode node) {
        return node == null || !node.isConnected() || EditableDom.isContentEditable(node);
    }

    /**
     * 入力欄の値の {@code at} からの {@code removed} を {@code inserted} に替えた。値は外からも替わるので、前後の値の長さとハッシュを持ち、今の値が
     * それと違えば戻せない（{@link #applies}）。
     */
    record Valued(FieldInput fields, HtmlNode field, int at, String removed, String inserted, int before, int after) implements Step {
        static Valued of(FieldInput fields, HtmlNode field, String was, String now) {
            int from = 0, n = Math.min(was.length(), now.length()), end = 0;
            while (from < n && was.charAt(from) == now.charAt(from)) from++;
            while (end < n - from && was.charAt(was.length() - 1 - end) == now.charAt(now.length() - 1 - end)) end++;
            return new Valued(fields, field, from, was.substring(from, was.length() - end), now.substring(from, now.length() - end),
                    was.hashCode(), now.hashCode());
        }

        @Override
        public List<HtmlNode> touched() {
            return List.of(field);
        }

        @Override
        public boolean allowed(boolean redo) {
            return !field.isConnected() || TextControls.isMutable(field);
        }

        /** 今の値が、この変更を戻す（{@code redo} ならやり直す）前の値のままか。 */
        boolean applies(boolean redo) {
            String now = TextControls.value(field), part = redo ? removed : inserted;
            return now.hashCode() == (redo ? before : after) && now.startsWith(part, at);
        }

        @Override
        public void undo() {
            swap(inserted, removed);
        }

        @Override
        public void redo() {
            swap(removed, inserted);
        }

        private void swap(String was, String now) {
            String v = TextControls.value(field);
            if (v.startsWith(was, at)) fields.write(field, v.substring(0, at) + now + v.substring(at + was.length()));
        }
    }

    /** 操作 1 つ。 */
    static final class Unit {
        private final Selected before;
        private Selected after;
        private final List<Step> steps = new ArrayList<>(2);
        private final List<HtmlNode> targets = new ArrayList<>(1);

        Unit(Selected before) {
            this.before = after = before;
        }

        void add(Step done) {
            steps.add(done);
        }

        /** 編集 1 つを終えた後の選択（移動のように 2 つの編集でできた操作なら、最後のものが残る）。 */
        void after(Selected now) {
            after = now;
            if (!targets.contains(now.target())) targets.add(now.target());
        }

        /** 操作が変えた編集の対象（変えた順）。 */
        List<HtmlNode> targets() {
            return List.copyOf(targets);
        }

        /** 取り消した後（{@code redo} ならやり直した後）の選択。 */
        Selected place(boolean redo) {
            return redo ? after : before;
        }

        boolean isEmpty() {
            return steps.isEmpty();
        }

        /** ここまでの変更を元に戻し、記録を空にする（未確定の文字を替えるとき・止められた移動をやめるとき）。 */
        void rollback() {
            apply(false);
            steps.clear();
        }

        private void apply(boolean redo) {
            if (redo) for (Step s : steps) s.redo();
            else for (int i = steps.size() - 1; i >= 0; i--) steps.get(i).undo();
        }

        /**
         * 今の文書で戻せるか: 変えた対象のどれかが書き込め、触る所がどれも許され、触る入力欄の値が操作の後（{@code redo} なら前）のまま。1 つの欄を 2 度
         * 替えた操作（欄の中の移動）は、その間にスクリプトが値を替えていても戻せない。
         */
        private boolean usable(boolean redo, Predicate<HtmlNode> writable) {
            if (targets.stream().noneMatch(writable)) return false;
            Map<HtmlNode, Integer> values = new IdentityHashMap<>(); // 欄ごとの、ここまで戻したときの値のハッシュ
            for (int i = 0, n = steps.size(); i < n; i++) {
                Step s = steps.get(redo ? i : n - 1 - i);
                if (!s.allowed(redo)) return false;
                if (!(s instanceof Valued v)) continue;
                Integer now = values.put(v.field(), redo ? v.after() : v.before());
                if (now == null ? !v.applies(redo) : now != (redo ? v.before() : v.after())) return false;
            }
            return true;
        }

        private boolean touches(Set<HtmlNode> any) {
            return !any.isEmpty() && steps.stream().anyMatch(s -> s.touched().stream().anyMatch(any::contains));
        }

        private void addTouched(Set<HtmlNode> to) {
            for (Step s : steps) to.addAll(s.touched());
        }
    }

    private static Set<HtmlNode> nodes() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    /** 利用者の入力が今 書き替えてよい編集の対象か。 */
    private final Predicate<HtmlNode> writable;
    private final Deque<Unit> done = new ArrayDeque<>();
    private final Deque<Unit> undone = new ArrayDeque<>();
    /** 今の操作の記録先（操作の外では null）。 */
    @Nullable
    private Unit open;

    EditHistory(Predicate<HtmlNode> writable) {
        this.writable = writable;
    }

    /**
     * 操作 1 つを行う: {@code body} の間の変更を 1 つの単位に記録する。別の操作の中なら（移動の 2 つの編集・受け手がした編集）、その単位に加わる。
     * {@code selection} は今の選択。
     */
    boolean record(Supplier<Selected> selection, BooleanSupplier body) {
        if (open != null) return body.getAsBoolean();
        Unit unit = open = new Unit(selection.get());
        try {
            return body.getAsBoolean();
        } finally {
            open = null;
            push(unit);
        }
    }

    /** 今の操作の記録先（{@link #record} の中だけで呼ぶ）。 */
    Unit unit() {
        return java.util.Objects.requireNonNull(open, "操作の外では記録できない");
    }

    /** 済んだ操作を積む（変更が無ければ何もしない）。やり直しは空になる。 */
    void push(Unit unit) {
        if (unit.isEmpty()) return;
        forgetRemoved();
        done.push(unit);
        while (done.size() > LIMIT) done.removeLast();
        undone.clear();
    }

    /** 文書から外した対象だけの操作を手放す。その前の、同じ節を変えた操作も、もう正しく戻せないので一緒に。 */
    private void forgetRemoved() {
        Set<HtmlNode> gone = nodes();
        for (Iterator<Unit> i = done.iterator(); i.hasNext();) {
            Unit u = i.next();
            if (u.targets.stream().anyMatch(HtmlNode::isConnected) && !u.touches(gone)) continue;
            u.addTouched(gone);
            i.remove();
        }
    }

    /**
     * 次に取り消す（{@code redo} ならやり直す）操作: 今 戻せる最も新しいもの（無いか、操作の途中なら null）。飛ばした操作の変えた節を、その前の操作も変えていれば、
     * それも飛ばす（順に戻さないと、別の文字を変えてしまう）。何も変えない問いで、イベントの受け手の後でもう 1 度聞ける。
     */
    @Nullable
    Unit next(boolean redo) {
        if (open != null) return null;
        Set<HtmlNode> skipped = nodes();
        for (Unit u : redo ? undone : done) {
            if (!u.touches(skipped) && u.usable(redo, writable)) return u;
            u.addTouched(skipped);
        }
        return null;
    }

    /** {@link #next} の操作 {@code unit} を取り消す（{@code redo} ならやり直す）。選択とイベントは呼び手が扱う。 */
    void apply(Unit unit, boolean redo) {
        (redo ? undone : done).remove(unit);
        unit.apply(redo);
        (redo ? done : undone).push(unit);
    }
}
