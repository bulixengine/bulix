package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.user_input.drag_and_drop.DragTextEdit;
import io.github.bulixengine.core.l5_host.user_input.text_editing.TextEditController;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor.Taken;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText.Cut;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText.Row;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.event_objects.DragDataStore;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * でたらめな文書での、でたらめな編集の約束（BX-381）: どの編集も、平文の上の 1 つの置き換えと同じ結果になり、1 回の取り消しで元の木と選択へ戻る。
 *
 * <p>見込みは平文の文字列だけで立てる（{@link Model}）。DOM の分け方・つなぎ方のどこを間違えても、残る文字・物・行・キャレットのどれかが違ってくる。
 * Chrome と同じ結果かは、実測の表（{@link ContentEditableOperationsTest}）が見る。</p>
 */
class EditPropertyTest {
    /** 見込みと違ってよい、わけのある結果（件数も固定する）。 */
    enum Excuse {
        /** 空の項目の Enter は、行を足さずにリストを抜ける。 */
        LEAVES_THE_LIST,
        /** 行の外に置く箱（float・絶対配置）の横の空白は、箱が消えるか動くと、まとまり方が変わる。文字と行は同じ。 */
        BESIDE_AN_ASIDE,
        /** 行内の塊の中のブロックの境目は、塊の外の字とは行を分けない。文字と物は同じ。 */
        INSIDE_A_CLUSTER,
        /** 中身の無くなった行内の塊は、1 つの物になる。 */
        EMPTIED_CLUSTER
    }

    @Test
    void everyEditIsOneReplacementInTheText() {
        List<String> bad = new ArrayList<>();
        Map<Excuse, Integer> excused = new EnumMap<>(Excuse.class);
        for (int seed = 0; seed < 6_000; seed++) {
            Random r = new Random(seed);
            String html = EditLab.document(r), mode = r.nextInt(5) == 0 ? "plaintext-only" : "true";
            List<String> log = new ArrayList<>();
            try (EditLab lab = new EditLab(mode, html)) {
                String why = editAndUndo(lab, r, EditLab.EDITS, log, excused);
                if (why != null) bad.add(seed + " " + mode + " " + why + "\n    " + String.join("\n    ", log));
            } catch (RuntimeException e) {
                bad.add(seed + " " + mode + " " + e + " " + List.of(e.getStackTrace()).subList(0, 6) + "\n    " + String.join("\n    ", log));
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))));
        assertEquals(Map.of(Excuse.LEAVES_THE_LIST, 31, Excuse.BESIDE_AN_ASIDE, 6, Excuse.EMPTIED_CLUSTER, 1), excused, "わけのある結果の数が変わった");
    }

    /** 編集を何度か行い、1 回ごとに見込み・取り消し・やり直しを確かめ、最後に全部を取り消す。破れた約束を返す。 */
    @Nullable
    static String editAndUndo(EditLab lab, Random r, String[] edits, List<String> log, Map<Excuse, Integer> excused) {
        List<EditLab.Snapshot> trees = new ArrayList<>(List.of(lab.snapshot()));
        for (int k = 0, n = 1 + r.nextInt(6); k < n; k++) {
            int length = lab.text.length(), a = r.nextInt(length + 1), f = r.nextInt(2) == 0 ? a : r.nextInt(length + 1);
            if (k == 0 || r.nextInt(3) > 0) lab.select(lab.text.caretAt(a), lab.text.caretAt(f));
            String op = edits[r.nextInt(edits.length)];
            EditLab.Snapshot before = lab.snapshot();
            Model model = new Model(lab, op);
            lab.run(op);
            lab.read();
            EditLab.Snapshot after = lab.snapshot();
            log.add(before + "  " + op + " => " + after);
            String why = EditTextTest.difference(lab.text, EditText.of(lab.view.boxOf(lab.host), null));
            if (why == null) why = EditTextTest.violation(lab, lab.text);
            if (why == null) {
                why = model.mismatch(lab);
                Excuse excuse = why == null ? null : model.excuse(lab);
                if (excuse != null) {
                    excused.merge(excuse, 1, Integer::sum);
                    why = null;
                }
            }
            if (why == null && !after.sameTree(before)) why = undoAndRedo(lab, lab.host, before, after);
            if (why != null) return why;
            trees.add(after);
        }
        return undoAll(lab, lab.host, trees);
    }

    /** 直前の編集が、1 回の取り消しで元の節・文字・選択に戻り、1 回のやり直しで後へ戻るか（だめなら、その理由）。 */
    @Nullable
    private static String undoAndRedo(EditLab lab, HtmlNode target, EditLab.Snapshot before, EditLab.Snapshot after) {
        lab.run(target, "undo");
        EditLab.Snapshot now = lab.snapshot(target);
        if (!now.sameTree(before) || !now.selection().equals(before.selection())) return "取り消しで元に戻らない: " + now;
        lab.run(target, "redo");
        now = lab.snapshot(target);
        lab.read();
        return now.sameTree(after) && now.selection().equals(after.selection()) ? null : "やり直しで後に戻らない: " + now;
    }

    /**
     * 編集 1 回ごとの木 {@code trees}（最初と、各編集の後）を、取り消しが後ろから 1 つずつたどって最初に戻るか。中身を変えなかった編集（同じ文字に替えた・
     * 取り消した変換）は、履歴に載っても載らなくてもよい。
     */
    @Nullable
    private static String undoAll(EditLab lab, HtmlNode target, List<EditLab.Snapshot> trees) {
        int at = trees.size() - 1;
        for (int i = trees.size() - 1; i > 0; i--) {
            lab.run(target, "undo");
            EditLab.Snapshot now = lab.snapshot(target);
            int prev = at;
            while (prev > 0 && trees.get(prev).sameTree(trees.get(at))) prev--;
            if (now.sameTree(trees.get(prev))) at = prev;
            else if (!now.sameTree(trees.get(at))) return "続けた取り消しが、途中の木を飛ばす: " + now + " / " + trees.get(prev);
        }
        lab.read();
        return lab.snapshot(target).sameTree(trees.getFirst()) ? null : "全部を取り消しても、始めに戻らない: " + lab.snapshot(target);
    }

    // ------------------------------------------------------------------
    // 見込み
    // ------------------------------------------------------------------

    /**
     * 編集 1 回の見込み。変える範囲は {@link EditText} が決めたもの（{@link Cut}）で、結果はその範囲を文字列で置き換えたもの。文字列だけで決まらないのは
     * 次の 3 つだけ: 1 行を占める物はいつも自分の行にある（{@link #apart}）・消えないセルの間には行が残る（{@link #seam}）・物の横から入れた文字は、物が
     * あるためだけに分かれている隣の行に加わる。
     */
    private static final class Model {
        /** 1 行を占める物（{@code <hr>}・ブロックの画像・編集できないブロック）の印。 */
        private static final char SOLID = '\uE000';
        private final EditText was;
        private final String op;
        private final String before;
        private final boolean asides, clusters;
        /** 変わる範囲（何も変わらなければ、キャレットの位置で空）。 */
        private int from, to;
        private String want;
        /** 編集の後のキャレットの位置（負なら、動かない）。 */
        private int caret = -1;

        Model(EditLab lab, String op) {
            this.was = lab.text;
            this.op = op;
            this.before = want = marked(was);
            this.asides = has(was.root.box, EditBlock::isAside);
            this.clusters = has(was.root.box, b -> b.kind.atomicInline() && has(b, EditBlock::isBlock));
            DomPoint[] range = was.editRange(lab.selection());
            if (range == null) return; // 編集できない部分から始まる選択: 何も変わらない
            boolean cancelled = op.equals("ime cancel");
            String in = EditLab.inserted(op);
            int a = was.offsetOf(range[0]), z = was.offsetOf(range[1]);
            Cut cut = was.selected(a, z, cancelled ? "k" : in, range[0], range[1]);
            if (a == z && (op.endsWith("Backspace") || op.endsWith("Delete"))) {
                Cut one = was.deletion(cut.from(), op.endsWith("Backspace") ? -1 : 1, op.startsWith("Ctrl"));
                if (one != null) cut = one;
            }
            from = cut.from();
            to = cut.to();
            if (from == to && in.isEmpty()) {
                if (from != a) caret = from; // 隣の行の端へ移るだけ
                return;
            }
            replace(cut, cancelled ? "k" : in);
            if (cancelled) { // 選択を置き換えた変換は、入れた文字だけが消える（選択は消えたまま）
                want = want.substring(0, --caret) + want.substring(caret + 1);
            }
        }

        private void replace(Cut cut, String in) {
            boolean empty = from == to, solid = empty && was.place(from).line().solid, enter = op.equals("Enter");
            int at = from;
            if (solid && !enter) {
                Row row = was.row(from, 0, 0);
                int dir = from == row.base() ? -1 : 1;
                if (row.abuts(dir) && !divided(row, dir)) at += dir;
            }
            String rest = empty ? before : apart(before.substring(0, from) + seam(cut) + before.substring(to));
            if (!empty && cut.fills() && !in.isEmpty() && from > 0 && rest.charAt(from - 1) == SOLID) { // 物の後ろから始まる範囲: 残る次の行の始めに入る
                Row p = was.edge(from, from, to, true), q = was.edge(to, from, to, true);
                if (p.block() == q.block() && !q.solid() && to < was.lineEnd(to)) at++;
            }
            want = apart(rest.substring(0, at) + in + rest.substring(at));
            caret = at + in.length();
            if (solid && in.equals("\n")) caret = from + 1; // 物の後ろなら足した空の行に、前なら元の所に立つ
            else if (at > 0 && !in.isEmpty() && in.charAt(0) != '\n' && before.charAt(at - 1) == SOLID) caret++; // 物の後ろの新しい行に入る
        }

        /** 結果が見込みと違えば、その違い。 */
        @Nullable
        String mismatch(EditLab lab) {
            String got = marked(lab.text);
            if (!got.equals(want)) return "平文 " + shown(want) + " のはずが " + shown(got);
            int focus = lab.focus();
            // 同じ境界点の 2 つの位置は区別しない。編集できない部分の横には止まれず、そこの境界点が指す隣の行に立つ
            boolean same = caret < 0 || focus == caret || lab.text.caretAt(caret).equals(lab.text.caretAt(focus)) || lab.text.offsetOf(lab.text.caretAt(caret)) == focus;
            return same ? null : "キャレット " + caret + " のはずが " + focus + "（" + shown(got) + "）";
        }

        /** 見込みと違う結果に、認めたわけがあるか。 */
        @Nullable
        Excuse excuse(EditLab lab) {
            String got = marked(lab.text);
            if (asides && want.replace(" ", "").equals(got.replace(" ", ""))) return Excuse.BESIDE_AN_ASIDE;
            if (op.equals("Enter") && got.equals(before.substring(0, from) + before.substring(to))) return Excuse.LEAVES_THE_LIST;
            if (clusters && want.replaceAll("[\\n ]", "").equals(got.replaceAll("[\\n ]", ""))) return Excuse.INSIDE_A_CLUSTER;
            String object = String.valueOf(EditParagraph.OBJECT), letters = "[\\n " + object + "]";
            return want.replaceAll(letters, "").equals(got.replaceAll(letters, "")) && count(got) == count(want) + 1 ? Excuse.EMPTIED_CLUSTER : null;
        }

        private static long count(String s) {
            return s.chars().filter(c -> c == EditParagraph.OBJECT).count();
        }

        /** 物の行 {@code row} と隣の行の間に、中身の無いブロックがあるか（あれば、物の横から入れる文字は新しい行になる）。 */
        private boolean divided(Row row, int dir) {
            HtmlNode own = row.line().item(0).node(), side = was.nodeAt(dir < 0 ? row.base() - 1 : row.end() + 1);
            return was.divider(dir < 0 ? side : own, dir < 0 ? own : side) != null;
        }

        /** 平文の、改行しない空白をふつうの空白にし、1 行を占める物に印を付けたもの。 */
        private static String marked(EditText t) {
            StringBuilder b = new StringBuilder(t.text().replace('\u00A0', ' '));
            for (int i = 0; i < b.length(); i++) if (b.charAt(i) == EditParagraph.OBJECT && t.place(i).line().solid) b.setCharAt(i, SOLID);
            return b.toString();
        }

        /** 1 行を占める物の前後に、必ず改行を置く。 */
        private static String apart(String s) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i), prev = i == 0 ? '\n' : s.charAt(i - 1);
                if (prev != '\n' && c != '\n' && (c == SOLID || prev == SOLID)) b.append('\n');
                b.append(c);
            }
            return b.toString();
        }

        /**
         * 範囲 {@code cut} の消えた所に残る改行: 両端が別のセルにあれば、端の行に残る中身と、間の丸ごと覆われたセル（空の行 1 つずつ）は、どれも別の行の
         * まま。
         */
        private String seam(Cut cut) {
            boolean fills = cut.fills();
            if (from == to || was.edge(from, from, to, fills).cell() == was.edge(to, from, to, fills).cell()) return "";
            Set<HtmlNode> covered = Collections.newSetFromMap(new IdentityHashMap<>());
            for (int i = from; i <= to; i++) {
                for (EditText.Level l : was.levels(i)) {
                    boolean ends = l.base() <= from && from <= l.end() || l.base() <= to && to <= l.end();
                    if (EditBlock.isTable(l.block().box.kind) && from <= l.base() && l.end() <= to && !(fills && ends)) break; // 表ごと消える
                    if (l.isCell() && !ends) {
                        covered.add(l.node());
                        break;
                    }
                }
            }
            HtmlNode first = was.edge(from, from, to, fills).cell(), last = was.edge(to, from, to, fills).cell();
            boolean emptied = false; // 終わりのセルに、ほかの行が残らない
            for (EditText.Level l : was.levels(to)) {
                if (l.isCell() && l.node() == last) emptied = l.end() == to && !DomSelectionNav.isInside(last, first);
            }
            int lines = covered.size();
            if (from > was.lineStart(from) || fills || first != was.host()) lines++;
            if (to < was.lineEnd(to) || emptied) lines++;
            return "\n".repeat(Math.max(0, lines - 1));
        }

        private static String shown(String text) {
            return EditLab.shown(text).replace(SOLID, '#');
        }

        /** 箱 {@code b} の中（{@code b} は含まない）に、{@code what} に当たる箱があるか。 */
        private static boolean has(BoxNode b, Predicate<BoxNode> what) {
            for (int i = 0; i < b.children.size(); i++) {
                BoxNode c = b.children.get(i);
                if (what.test(c) || has(c, what)) return true;
            }
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 移動と、履歴の共有
    // ------------------------------------------------------------------

    /** 選んだ文字を引いて別の所へ落とすのも、1 つの編集: ほかの文字と物の並びは変わらず、1 回の取り消しで戻る。 */
    @Test
    void draggingIsOneEdit() {
        List<String> bad = new ArrayList<>();
        int moved = 0;
        for (int seed = 0; seed < 3_000; seed++) {
            Random r = new Random(seed);
            String html = EditLab.document(r);
            try (EditLab lab = new EditLab("true", html)) {
                EditText was = lab.text;
                int a = r.nextInt(was.length() + 1), f = r.nextInt(was.length() + 1);
                lab.select(was.caretAt(a), was.caretAt(f));
                Taken picked = picked(lab, lab.host);
                if (picked == null) continue;
                EditLab.Snapshot before = lab.snapshot();
                DomPoint[] range = was.editRange(lab.selection());
                String rest = letters(was.text(0, was.offsetOf(range[0])) + was.text(was.offsetOf(range[1]), was.length())), text = letters(picked.text());
                boolean done = drop(lab, picked, lab.host, r.nextInt(300), r.nextInt(120));
                lab.read();
                EditLab.Snapshot after = lab.snapshot();
                String now = letters(lab.text.text()), why = null;
                if (!done) why = after.sameTree(before) ? null : "落とせないのに、変わった";
                else if (!isInserted(now, rest, text)) why = "文字が変わった: " + rest + " + " + text + " → " + now;
                else if (!letters(lab.text.text(lab.text.offsetOf(DomSelectionNav.startPoint(lab.selection())), lab.focus())).equals(text)) why = "落とした文字が選ばれていない";
                else if (!after.sameTree(before)) {
                    moved++;
                    why = undoAndRedo(lab, lab.host, before, after);
                }
                if (why != null) bad.add(seed + " " + why + "\n    " + before + " => " + after);
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))));
        assertTrue(moved > 500, "動かした数が少ない: " + moved);
    }

    private static DragTextEdit drags(EditLab lab) {
        return new DragTextEdit(lab.view, lab.edit, lab.input.focus());
    }

    /** 対象 {@code target} の選択の上（キャレットの所）を押して引いた選択（選択が無いか、画面に無ければ null）。 */
    @Nullable
    private static Taken picked(EditLab lab, HtmlNode target) {
        float[] caret = lab.edit.caretRect(target);
        return caret == null || drags(lab).selectedAt(target, caret[0], caret[1] + caret[3] / 2) == null ? null : drags(lab).pick(target);
    }

    /** 引いた選択を {@code to} の点へ落とす（受け手の無い {@code dragover} と {@code drop} と同じ順に聞く）。落とせたか。 */
    private static boolean drop(EditLab lab, Taken picked, HtmlNode to, double x, double y) {
        DragDataStore data = new DragDataStore(DragDataStore.Mode.READ_WRITE);
        data.putString("text/plain", picked.text());
        String effect = drags(lab).effect(to, x, y, data, picked);
        DragTextEdit.Aim aim = effect.equals("none") ? null : drags(lab).aim(to, x, y, picked);
        return aim != null && !drags(lab).drop(aim, data, effect, picked).equals("none");
    }

    static String letters(String s) {
        return s.replaceAll("[\\s\u00A0]", "");
    }

    /** {@code now} が、{@code rest} のどこかに {@code text} を入れたものか。 */
    static boolean isInserted(String now, String rest, String text) {
        for (int i = 0; i <= rest.length(); i++) if (now.equals(rest.substring(0, i) + text + rest.substring(i))) return true;
        return false;
    }

    /** 履歴は文書に 1 本: 入力欄と編集の根のどれを変えても（欄の間の移動も）、新しい順に 1 回ずつ戻り、やり直せる。 */
    @Test
    void everyTargetSharesOneHistory() {
        List<String> bad = new ArrayList<>();
        for (int seed = 0; seed < 400; seed++) {
            Random r = new Random(seed);
            try (EditLab lab = new EditLab("true", EditLab.document(r), "<input id=line value='one two'><textarea id=lines>ab\ncd</textarea><p id=plain contenteditable=plaintext-only>x y</p>")) {
                List<HtmlNode> targets = List.of(lab.host, lab.view.findNode("line"), lab.view.findNode("lines"), lab.view.findNode("plain"));
                List<String> log = new ArrayList<>();
                String why = editEverywhere(lab, targets, r, log);
                if (why != null) bad.add(seed + " " + why + "\n    " + String.join("\n    ", log));
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))));
    }

    @Nullable
    private static String editEverywhere(EditLab lab, List<HtmlNode> targets, Random r, List<String> log) {
        List<EditLab.Snapshot> trees = new ArrayList<>(List.of(lab.snapshot()));
        for (int k = 0; k < 8; k++) {
            HtmlNode target = targets.get(r.nextInt(targets.size()));
            lab.input.focus().focus(target, false);
            lab.view.queryFrame();
            select(lab, target, r);
            EditLab.Snapshot before = lab.snapshot(target);
            Taken picked = r.nextInt(4) == 0 ? picked(lab, target) : null;
            HtmlNode to = targets.get(r.nextInt(targets.size()));
            String op = picked != null ? "drag to " + to.getAttributeOr("id", "") : EditLab.EDITS[r.nextInt(EditLab.EDITS.length)];
            if (picked == null) lab.run(target, op);
            else drop(lab, picked, to, 20 + r.nextInt(100), 10);
            lab.view.queryFrame();
            EditLab.Snapshot after = lab.snapshot(picked == null ? target : to);
            log.add(before + "  " + op + " => " + after);
            if (!after.sameTree(before)) {
                HtmlNode focused = lab.input.focus().focused();
                lab.run(focused, "undo");
                EditLab.Snapshot back = lab.snapshot(target);
                if (!back.sameTree(before) || !back.selection().equals(before.selection())) return "取り消しで元に戻らない: " + back;
                lab.run(target, "redo");
                if (lab.input.focus().focused() != focused) return "やり直しで、フォーカスが後の欄へ戻らない";
                if (!lab.snapshot(target).sameTree(after)) return "やり直しで後に戻らない: " + lab.snapshot(target);
            }
            trees.add(after);
        }
        return undoAll(lab, targets.get(r.nextInt(targets.size())), trees);
    }

    /** 対象の中のでたらめな範囲を選ぶ。 */
    private static void select(EditLab lab, HtmlNode target, Random r) {
        boolean field = TextEditController.isTextField(target);
        EditText text = field ? null : EditText.of(lab.view.boxOf(target), null);
        int n = field ? TextControls.value(target).length() : text.length(), a = r.nextInt(n + 1), f = r.nextBoolean() ? a : r.nextInt(n + 1);
        if (field) {
            lab.edit.placeCaret(target, a, false);
            lab.edit.placeCaret(target, f, true);
        } else {
            lab.select(text.caretAt(a), text.caretAt(f));
        }
    }
}
