package io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history;

import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditStep.Placed;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditStep.Replaced;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditStep.Spot;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 取り消し（やり直し）の下見 1 回（BX-387）: 操作の全ての段を、文書を変えずに順に行ってみて、どれも今の文書で行えるかを答える。
 *
 * <p>段は前の段の結果の上で行うので、ここまでの段が動かした節の親と、替えた文字だけを重ねて持つ（ほかは今の文書を読む）。前の段が文書へ戻す節は、戻った後の所で
 * 確かめる。段が行えるのは、変える所が文書の中の書き込める対象の中にあり、文字と節の場所が記録のとおりで、文書に出入りする節の中身も記録のとおりのとき。
 * 頁が替えた所を位置だけで書き換えたり、頁の足した中身ごと節を外したりしない。</p>
 */
public final class EditTrial {
    /** ここまでの段が動かした節の親（外していれば null）。 */
    private final Map<HtmlNode, HtmlNode> parents = new IdentityHashMap<>();
    /** {@link #parents} の逆: 段が動かしてきた子。 */
    private final Map<HtmlNode, Set<HtmlNode>> arrived = new IdentityHashMap<>();
    /** ここまでの段が替えた文字の、全体のハッシュ。 */
    private final Map<HtmlNode, Integer> texts = new IdentityHashMap<>();

    private EditTrial() { }

    /** {@code targets} を変えた段 {@code steps} を、今の文書で全て取り消せるか（{@code redo} なら、やり直せるか）。 */
    static boolean passes(List<EditStep> steps, List<HtmlNode> targets, boolean redo) {
        EditTrial trial = new EditTrial();
        for (int i = 0, n = steps.size(); i < n; i++) {
            boolean ok = switch (steps.get(redo ? i : n - 1 - i)) {
                case Placed p -> trial.move(p.node(), redo ? p.from() : p.to(), redo ? p.to() : p.from(), p.content(), targets);
                case Replaced r -> trial.replace(r, redo, targets);
            };
            if (!ok) return false;
        }
        return true;
    }

    /**
     * {@code node} の中身の指紋: 自身と中の全ての節の、名前と文字（値を持つ部品なら値）の和。並びとほかの属性は見ない（段落に番号の属性を付ける頁でも、段落を分けたのを
     * 取り消せる）。
     */
    public static long content(HtmlNode node) {
        return new EditTrial().sum(node);
    }

    // ---- 段 ----

    private boolean move(HtmlNode node, @Nullable Spot from, @Nullable Spot to, long content, List<HtmlNode> targets) {
        if (parent(node) != (from == null ? null : from.parent()) || from != null && !within(from.parent(), null, targets)) return false;
        if (to != null && !(within(to.parent(), node, targets) && known(to))) return false;
        if ((from == null || to == null) && sum(node) != content) return false;
        if (from != null && arrived.containsKey(from.parent())) arrived.get(from.parent()).remove(node);
        parents.put(node, to == null ? null : to.parent());
        if (to != null) arrived.computeIfAbsent(to.parent(), p -> Collections.newSetFromMap(new IdentityHashMap<>())).add(node);
        return true;
    }

    private boolean replace(Replaced r, boolean redo, List<HtmlNode> targets) {
        Integer now = texts.get(r.holder());
        if (!within(r.holder(), null, targets) || !(now == null ? r.matches(redo) : now == (redo ? r.before() : r.after()))) return false;
        texts.put(r.holder(), redo ? r.after() : r.before());
        return true;
    }

    // ---- ここまでの段を行った文書 ----

    @Nullable
    private HtmlNode parent(HtmlNode node) {
        return parents.containsKey(node) ? parents.get(node) : node.parent();
    }

    /** {@code node} が文書の中の、どれかの対象の編集できる所にあるか（{@code moving} の中は、それを動かした先にはならない）。 */
    private boolean within(HtmlNode node, @Nullable HtmlNode moving, List<HtmlNode> targets) {
        boolean found = false;
        for (HtmlNode n = node, up; n != moving; n = up) {
            found |= targets.contains(n);
            if (!found && EditableDom.ownState(n) == EditableDom.State.FALSE) return false;
            up = parent(n);
            if (up == null) return found && n instanceof HtmlDocument;
        }
        return false;
    }

    /** 場所が分かるか: その時の隣のどちらかが、まだ同じ親の中にある（隣が無かったなら、親の中のどこでもよい）。 */
    private boolean known(Spot at) {
        return at.next() == null && at.prev() == null || at.next() != null && parent(at.next()) == at.parent()
                || at.prev() != null && parent(at.prev()) == at.parent();
    }

    private long sum(HtmlNode top) {
        long sum = 0;
        Deque<HtmlNode> rest = new ArrayDeque<>();
        for (HtmlNode n = top; n != null; n = rest.poll()) {
            boolean holds = n instanceof HtmlText || n.definition().valueControl();
            sum += mix((long) n.tag.hashCode() << 32 | (holds ? texts.getOrDefault(n, Replaced.text(n).hashCode()) : 0) & 0xFFFFFFFFL);
            for (HtmlNode c : n.children()) if (!parents.containsKey(c)) rest.push(c);
            rest.addAll(arrived.getOrDefault(n, Set.of()));
        }
        return sum;
    }

    /** 和をとっても打ち消し合わないように、ビットを混ぜる。 */
    private static long mix(long v) {
        v = (v ^ v >>> 30) * 0xBF58476D1CE4E5B9L;
        v = (v ^ v >>> 27) * 0x94D049BB133111EBL;
        return v ^ v >>> 31;
    }
}
