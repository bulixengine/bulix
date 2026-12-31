package io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history;

import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor.Selected;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 1 つのビューの取り消しとやり直しの履歴（BX-381）。入力欄も編集の根も、1 回の操作（移動・貼り付け・変換の確定ほか）を 1 つの単位として持つ。
 *
 * <p>単位は、その操作がした変更（{@link EditStep}）の並びと前後の選択。取り消しは変更を後ろから元に戻すので、節は同じ実体のまま戻り、スクリプトが
 * その間に足した兄弟も残る。履歴はビューに 1 本で、別の欄の編集も新しい順に戻る（どちらも Chrome と同じ）。</p>
 *
 * <p>操作を戻せるかは、今の文書だけで決まる（{@link #next}）: 変えた対象の全てに利用者が今 書き込め、全ての段が今の文書で行えること（{@link EditTrial} が、
 * 文書を変えずに確かめる）。1 段でも行えなければ何も変えず、飛ばして残す。編集を禁じた間も、ほかの対象の古い操作は戻せ、禁止を解けばまた戻せる（BX-387）。</p>
 */
public final class EditHistory {
    /** 残す操作の数（Chrome と同じ）。 */
    static final int LIMIT = 1000;

    /** 操作 1 つ。 */
    public static final class Unit {
        private final Selected before;
        private Selected after;
        private final List<EditStep> steps = new ArrayList<>(2);
        private final List<HtmlNode> targets = new ArrayList<>(1);

        public Unit(Selected before) {
            this.before = after = before;
        }

        public void add(EditStep done) {
            steps.add(done);
        }

        /** ここまでの変更の数。 */
        public int size() {
            return steps.size();
        }

        /** 編集 1 つを終えた後の選択（移動のように 2 つの編集でできた操作なら、最後のものが残る）。 */
        public void after(Selected now) {
            after = now;
            if (!targets.contains(now.target())) targets.add(now.target());
        }

        /** 操作が変えた編集の対象（変えた順）。 */
        public List<HtmlNode> targets() {
            return List.copyOf(targets);
        }

        /** 取り消した後（{@code redo} ならやり直した後）の選択。 */
        public Selected place(boolean redo) {
            return redo ? after : before;
        }

        boolean isEmpty() {
            return steps.isEmpty();
        }

        private boolean touches(Set<HtmlNode> any) {
            return !any.isEmpty() && steps.stream().anyMatch(s -> s.touched().stream().anyMatch(any::contains));
        }

        private void addTouched(Set<HtmlNode> to) {
            for (EditStep s : steps) to.addAll(s.touched());
        }
    }

    private static Set<HtmlNode> nodes() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    /** 利用者の入力が今 書き替えてよい編集の対象か。 */
    private final Predicate<HtmlNode> writable;
    /** 入力欄の値の書き手。 */
    private final BiConsumer<HtmlNode, String> write;
    /** 続いている変換（無ければ null）。ほかの操作の間は止まる。 */
    private final Supplier<Composition> composing;
    private final Deque<Unit> done = new ArrayDeque<>();
    private final Deque<Unit> undone = new ArrayDeque<>();
    /** 今の操作の記録先（操作の外では null）。 */
    @Nullable
    private Unit open;

    public EditHistory(Predicate<HtmlNode> writable, BiConsumer<HtmlNode, String> write, Supplier<Composition> composing) {
        this.writable = writable;
        this.write = write;
        this.composing = composing;
    }

    /** 編集 1 つを行う: 頁へ聞き、変えて記録し、頁へ知らせる。変わったか、使ったか。 */
    public boolean perform(TargetEditor.Edit edit) {
        return edit.ask() && record(edit::selected, () -> {
            if (!edit.make()) return false;
            resume();
            edit.tell();
            return true;
        });
    }

    /**
     * 操作 1 つを行う: {@code body} の間の変更を 1 つの単位に記録する。別の操作の中なら（受け手がした編集）、その単位に加わる。
     * {@code selection} は今の選択。
     */
    public boolean record(Supplier<Selected> selection, BooleanSupplier body) {
        if (open != null) return body.getAsBoolean();
        pause();
        Unit unit = open = new Unit(selection.get());
        try {
            return body.getAsBoolean();
        } finally {
            open = null;
            push(unit);
        }
    }

    /** 続いている変換を、ほかの操作（取り消しも）の前に止める。 */
    public void pause() {
        if (composing.get() != null) composing.get().pause();
    }

    /** 操作の変更が済んだので、続いている変換を続ける（頁のコードが動く前に。受け手はまた中身を替える）。 */
    public void resume() {
        if (composing.get() != null) composing.get().resume();
    }

    /** 今の操作の記録先（{@link #record} の中だけで呼ぶ）。 */
    public Unit unit() {
        return Objects.requireNonNull(open, "操作の外では記録できない");
    }

    /** 済んだ操作を積む（操作か変更が無ければ何もしない）。やり直しは空になる。 */
    public void push(@Nullable Unit unit) {
        if (unit == null || unit.isEmpty()) return;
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
    public Unit next(boolean redo) {
        if (open != null) return null;
        Set<HtmlNode> skipped = nodes();
        for (Unit u : redo ? undone : done) {
            if (!u.touches(skipped) && possible(u, u.steps, redo)) return u;
            u.addTouched(skipped);
        }
        return null;
    }

    private boolean possible(Unit unit, List<EditStep> steps, boolean redo) {
        return unit.targets.stream().allMatch(writable) && EditTrial.passes(steps, unit.targets, redo);
    }

    /** {@link #next} の操作 {@code unit} を取り消す（{@code redo} ならやり直す）。選択とイベントは呼び手が扱う。 */
    public void apply(Unit unit, boolean redo) {
        (redo ? undone : done).remove(unit);
        run(unit.steps, redo);
        (redo ? done : undone).push(unit);
        resume();
    }

    /**
     * まだ積んでいない操作 {@code unit} の、{@code from} 番目からの変更を元に戻し、記録からも消す（未確定の文字を無くすとき・移動の後の半分を行えないとき）。
     * 頁が間に文書を替えていて戻せなければ、何もしない。戻したか。
     */
    public boolean takeBack(Unit unit, int from) {
        List<EditStep> last = unit.steps.subList(from, unit.steps.size());
        if (!possible(unit, last, false)) return false;
        run(last, false);
        last.clear();
        return true;
    }

    private void run(List<EditStep> steps, boolean redo) {
        for (int i = 0, n = steps.size(); i < n; i++) steps.get(redo ? i : n - 1 - i).run(redo, write);
    }
}
