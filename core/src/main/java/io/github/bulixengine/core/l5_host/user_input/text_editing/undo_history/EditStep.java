package io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** 取り消しとやり直しのできる変更 1 つ（{@link EditHistory}。BX-387）。行う前に {@link EditTrial} が、今の文書が記録のとおりかを確かめるので、行う側は確かめない。 */
public sealed interface EditStep {
    /** 変えた節（この節を変えた新しい操作を残したまま、この変更だけを戻すことはできない）。 */
    List<HtmlNode> touched();

    /** 元に戻す（{@code redo} ならもう 1 度行う）。{@code write} は入力欄の値の書き手。 */
    void run(boolean redo, BiConsumer<HtmlNode, String> write);

    /** 節の置き場所: 親と、その時の隣。 */
    record Spot(HtmlNode parent, @Nullable HtmlNode prev, @Nullable HtmlNode next) {
        /** {@code node} の今の場所（親が無ければ null）。 */
        @Nullable
        public static Spot of(HtmlNode node) {
            HtmlNode parent = node.parent();
            return parent == null ? null : new Spot(parent, (HtmlNode) node.getPreviousSibling(), (HtmlNode) node.getNextSibling());
        }

        /** 今の子の並びで、この場所の後ろに来る節（無ければ末尾で null）。スクリプトが間に足した兄弟は残る。 */
        @Nullable
        private HtmlNode follower() {
            return next != null && next.parent() == parent ? next : prev != null && prev.parent() == parent ? (HtmlNode) prev.getNextSibling() : null;
        }
    }

    /**
     * 節 1 つを {@code from} から {@code to} へ動かした（{@code from} が無ければ新しく入れ、{@code to} が無ければ外した）。{@code content} は、その時の中身の
     * 指紋（{@link EditTrial#content}）。
     */
    record Placed(HtmlNode node, @Nullable Spot from, @Nullable Spot to, long content) implements EditStep {
        @Override
        public List<HtmlNode> touched() {
            List<HtmlNode> out = new ArrayList<>(3);
            out.add(node);
            if (from != null) out.add(from.parent);
            if (to != null) out.add(to.parent);
            return out;
        }

        @Override
        public void run(boolean redo, BiConsumer<HtmlNode, String> write) {
            Spot at = redo ? to : from;
            if (node.parent() != null) node.parent().removeChild(node);
            if (at != null) at.parent.insertBefore(node, at.follower());
        }
    }

    /**
     * 文字の持ち主（文字の節か、値を持つ入力欄）の {@code at} からの {@code removed} を {@code inserted} に替えた。{@code before} と {@code after} は、前後の
     * 文字全体のハッシュ。文字は外からも替わるので、今の文字が記録と違えば戻せない（位置と長さだけで書き換えると、別の文字を消す）。
     */
    record Replaced(HtmlNode holder, int at, String removed, String inserted, int before, int after) implements EditStep {
        /** 文字全体が {@code was} から {@code now} に替わった（替わった所だけを持つ）。 */
        public static Replaced of(HtmlNode holder, String was, String now) {
            int from = 0, n = Math.min(was.length(), now.length()), end = 0;
            while (from < n && was.charAt(from) == now.charAt(from)) from++;
            while (end < n - from && was.charAt(was.length() - 1 - end) == now.charAt(now.length() - 1 - end)) end++;
            return new Replaced(holder, from, was.substring(from, was.length() - end), now.substring(from, now.length() - end), was.hashCode(), now.hashCode());
        }

        /** 持ち主の今の文字。 */
        static String text(HtmlNode holder) {
            return holder instanceof HtmlText t ? t.getData() : TextControls.value(holder);
        }

        @Override
        public List<HtmlNode> touched() {
            return List.of(holder);
        }

        /** 今の文字が、この変更を取り消す（{@code redo} ならやり直す）前のままか。 */
        boolean matches(boolean redo) {
            String now = text(holder);
            return now.hashCode() == (redo ? before : after) && now.startsWith(redo ? removed : inserted, at);
        }

        @Override
        public void run(boolean redo, BiConsumer<HtmlNode, String> write) {
            String was = redo ? removed : inserted, now = redo ? inserted : removed;
            if (holder instanceof HtmlText t) {
                t.replaceData(at, was.length(), now);
            } else {
                String v = TextControls.value(holder);
                write.accept(holder, v.substring(0, at) + now + v.substring(at + was.length()));
                TextControls.rewritten(holder, v, at, at + was.length(), now);
            }
        }
    }
}
