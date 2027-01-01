package io.github.bulixengine.core.l5_host.user_input.text_editing.contenteditable;

import io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands.EditDelete;
import io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands.EditInsert;
import io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands.EditSplit;
import io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands.EditTree;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.Composition;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditHistory;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditSnapshot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditOverlay;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditReader;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.LineSearch;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor.Selected;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines.Spot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText.Cut;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.TextEditing;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.PanelSpace;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlSelection;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.api.input.KeyCodes;
import io.github.bulixengine.api.transfer.DataTransfer;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * {@code contenteditable} の編集の根の編集（BX-381）。
 *
 * <p>どのコマンドも同じ道を通る（{@link HostEdit}）: 変える範囲を平文の上で決め（{@link EditText}）→ {@code beforeinput} → DOM を変え（{@link EditDelete}・
 * {@link EditInsert}・{@link EditSplit}）→ 組み直した平文の位置へキャレットを置き → {@code input}。DOM の変更は {@link EditTree} が 1 つずつ履歴へ
 * 記録するので、コマンドごとの取り消しは無い。選択は文書の {@link HtmlSelection} が持つ。</p>
 */
public final class HostEditor implements TargetEditor {
    /** 編集 1 つの DOM の変更: 平文の範囲 {@code at} を替え、その後のキャレットの平文の位置を返す（何も起きなければ負）。 */
    private interface Change {
        int apply(EditTree tree, EditText now, Cut at);
    }

    /**
     * 編集 1 つ。変える範囲 {@code aim} は行う時に求め直す（{@code beforeinput} の受け手が DOM や選択を変えていれば、その後の所に行う）。{@code selects} は、
     * キャレットの前に選んでおく文字の数（落とした文字列の長さ）。
     */
    private final class HostEdit implements Edit {
        private final HtmlNode host;
        private final String type;
        @Nullable
        private final String data;
        /** 貼るか落とす中身（{@code data} とどちらか一方。無ければ null）。 */
        @Nullable
        private final DataTransfer from;
        private final Function<EditText, Cut> aim;
        private final int selects;
        private final Change change;
        private EditText now;
        private Cut at;
        private boolean changed;

        HostEdit(HtmlNode host, String type, @Nullable String data, @Nullable DataTransfer from, Function<EditText, Cut> aim, int selects, Change change) {
            this.host = host;
            this.type = type;
            this.data = data;
            this.from = from;
            this.aim = aim;
            this.selects = selects;
            this.change = change;
        }

        @Override
        public boolean ask() {
            return stands() && events.before(host, type, data, from, false, at.start(), at.end());
        }

        @Override
        public boolean stands() {
            now = TargetEditor.writable(view, host) ? read(host) : null;
            at = now == null ? null : aim.apply(now);
            return at != null;
        }

        @Override
        public boolean make() {
            if (!stands()) return false;
            if (composing(host) != null) take(now, at);
            EditHistory.Unit unit = history.unit();
            int steps = unit.size(), caret = change.apply(new EditTree(document(), unit), now, at);
            if (caret >= 0) settle(host, caret, selects);
            changed = unit.size() > steps; // 変わらなければ、キャレットが動いただけ
            if (changed) unit.after(selected());
            return true;
        }

        @Override
        public void tell() {
            if (changed) events.after(host, type, data, from, false);
        }

        @Override
        public Selected selected() {
            return HostEditor.this.selected(host);
        }
    }

    private final EngineView view;
    private final EditReader reader;
    final DomInputEvents events;
    final EditHistory history;
    /** 続いている変換（無ければ null）。 */
    private final Supplier<Composition> composing;

    public HostEditor(EngineView view, EditReader reader, EditHistory history, Supplier<Composition> composing) {
        this.view = view;
        this.reader = reader;
        this.events = new DomInputEvents(view);
        this.history = history;
        this.composing = composing;
    }

    // ---- 読む ----

    /** {@code host} の今の平文（{@link EditReader#read}）。 */
    @Nullable
    EditText read(HtmlNode host) {
        return reader.read(host);
    }

    /** 状態の問いのための {@link #read}（{@link EditReader#peek}）。 */
    @Nullable
    EditText peek(HtmlNode host) {
        return reader.peek(host);
    }

    /** ビューの今の文書（編集の根から引かない。受け手が根を別のビューへ移すと、そのビューの文書になる）。 */
    HtmlDocument document() { return (HtmlDocument) view.domDocument(); }

    /** {@code host} の中の選択（無ければ、始めに置く）。 */
    HtmlSelection selection(HtmlNode host) {
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        if (sel != null) return sel;
        sel = (HtmlSelection) document().getSelection();
        DomPoint p = DomSelectionNav.initialPoint(host);
        sel.collapse(p.node(), p.offset());
        return sel;
    }

    /** 選択の動く端の、キャレットの場所。 */
    private Spot focusSpot(EditText now, HtmlSelection sel) {
        return reader.spot(now, DomSelectionNav.focusPoint(sel));
    }

    /** 選択を {@code in} に替える編集の範囲（編集できる所に無ければ null）。 */
    @Nullable
    Cut chosen(EditText now, String in) {
        return cut(now, in, now.editRange(selection(now.host())));
    }

    /** 範囲 {@code r} を {@code in} に替える編集の範囲（イベントへ渡すのは {@code r} そのもの）。 */
    @Nullable
    static Cut cut(EditText now, String in, DomPoint @Nullable [] r) {
        return r == null ? null : now.selected(now.offsetOf(r[0]), now.offsetOf(r[1]), in, r[0], r[1]);
    }

    // ---- 選択を置く ----

    /** 選択の動く端を {@code to} へ置く（{@code extend} でなければ、選択を畳む）。 */
    private void place(EditText now, Spot to, boolean extend) {
        put(now.caretAt(to.at()), to, selection(now.host()), extend);
    }

    private void put(DomPoint p, Spot spot, HtmlSelection sel, boolean extend) {
        if (extend) sel.extend(p.node(), p.offset());
        else sel.collapse(p.node(), p.offset());
        reader.keep(p, spot);
    }

    // ---- 編集 ----

    private boolean edit(HtmlNode host, String type, @Nullable String data, Function<EditText, Cut> aim, Change change) {
        return history.perform(new HostEdit(host, type, data, null, aim, 0, change));
    }

    /** 変えた DOM を組み直し、キャレットを平文の {@code caret} に置く（その前の {@code selects} 文字を選ぶ）。 */
    void settle(HtmlNode host, int caret, int selects) {
        EditText now = read(host);
        if (now == null) return;
        if (selects > 0) {
            DomPoint from = now.pointAt(Math.max(0, caret - selects), false);
            selection(host).collapse(from.node(), from.offset());
        }
        place(now, new Spot(Math.clamp(caret, 0, now.length())), selects > 0);
    }

    /** 平文の範囲 {@code at} の文字を、利用者がこれから替える（同じ文字を打つなら DOM は変わらないが、もう変換の文字ではない）。 */
    private static void take(EditText now, Cut at) {
        for (int k = at.from(); k < at.to(); k++) {
            EditBlock.Place p = now.place(k);
            EditParagraph.Item it = p.line().item(p.at());
            if (it != null && it.isText()) ((HtmlText) it.node()).taken(it.raw(), it.rawEnd());
        }
    }

    /** 範囲を消し、キャレットの位置を返す（隣に消す物の無いキャレットなら -1: 何も起きない）。 */
    private int erase(EditTree tree, EditText now, Cut at) {
        HtmlSelection sel = selection(now.host());
        boolean stays = at.from() == at.to() && sel.isCollapsed() && at.from() == now.offsetOf(DomSelectionNav.focusPoint(sel));
        EditDelete.run(tree, now, at);
        return stays ? -1 : at.from();
    }

    /**
     * 平文の範囲 {@code at} を {@code s} に替え、入れた文字の終わりの位置を返す（{@code s} は {@link TextEditing#lines} の形で、入った文字はその長さだけ前から）。
     * 範囲の始めの文字の節に入っている分は、その節の中で替える（打った文字は、選んでいた文字と同じ太字やリンクの中に残る）。{@code exact} と {@code keeps} は
     * {@link EditDelete#run}。
     */
    int replace(EditTree tree, EditText now, Cut at, String s, boolean exact, @Nullable Predicate<HtmlNode> keeps) {
        int keep = s.isEmpty() ? at.from() : now.sameText(at.from(), at.to());
        EditDelete.run(tree, now, at, keep, exact, keeps);
        return write(tree, keep < at.to() && !s.isEmpty() ? read(now.host()) : now, at.from(), keep, s);
    }

    /** 平文の {@code [from, to)}（空か、1 つの文字の節の中）へ {@code s} を書き、その終わりの位置を返す。{@code now} が無ければ（受け手が隠した）何もしない。 */
    private int write(EditTree tree, @Nullable EditText now, int from, int to, String s) {
        if (now == null || s.isEmpty()) return from;
        DomPoint end = EditInsert.text(tree, now, from, to, s);
        EditText then = read(now.host());
        return then == null ? from : then.offsetOf(end);
    }

    /** 打つ文字列の改行は、Enter と同じ段落の分割になる（平文だけの編集の根では文字のまま）。 */
    @Override
    public boolean type(HtmlNode host, String s) {
        String lines = TextEditing.lines(s);
        String[] parts = EditableDom.isPlaintextOnly(host) ? new String[] {lines} : lines.split("\n", -1);
        return edit(host, "insertText", s, now -> chosen(now, s), (tree, now, cut) -> {
            int at = replace(tree, now, cut, parts[0], false, null);
            for (int i = 1; i < parts.length; i++) {
                EditText then = read(host);
                if (then == null) break;
                at = EditSplit.run(tree, then, at);
                at = write(tree, read(host), at, at, parts[i]);
            }
            return at;
        });
    }

    /** 改行は {@code <br>} になる（平文だけの編集の根では文字のまま）。 */
    @Override
    public Edit insertion(HtmlNode host, String s, String inputType, @Nullable Place at, DataTransfer from) {
        String text = TextEditing.lines(s);
        boolean plain = EditableDom.isPlaintextOnly(host);
        return new HostEdit(host, inputType, plain ? text : null, plain ? null : from, now -> {
            if (!(at instanceof HostPoint place)) return chosen(now, text);
            DomPoint p = place.now();
            return p == null ? null : cut(now, text, now.editRange(p, p, p));
        }, at == null ? 0 : text.length(), (tree, now, cut) -> replace(tree, now, cut, text, false, null));
    }

    @Override
    public Edit deletion(Taken taken, String inputType, @Nullable Place goal) {
        HtmlNode host = taken.owner();
        return new HostEdit(host, inputType, null, null, now -> taken.stands() ? chosen(now, "") : null, 0, (tree, now, at) -> {
            DomPoint p = goal instanceof HostPoint place ? place.now() : null;
            int to = p == null ? at.from() : now.offsetOf(p), after = now.length() - to; // 置き場所より後ろの文字の数は、消しても変わらない
            EditText then = erase(tree, now, at) < 0 ? null : read(host);
            if (then == null) return -1;
            int caret = to > at.to() ? then.length() - after : Math.min(to, at.from());
            if (p != null) ((HostPoint) goal).move(then.caretAt(caret));
            return caret;
        });
    }

    @Override
    @Nullable
    public Taken take(HtmlNode host) {
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        return sel == null || sel.isCollapsed() ? null : new HostTaken(host, sel);
    }

    // ---- キー ----

    @Override
    public boolean key(HtmlNode host, int key, int mods) {
        boolean shift = (mods & KeyCodes.MOD_SHIFT) != 0, word = (mods & (KeyCodes.MOD_CONTROL | KeyCodes.MOD_ALT)) != 0;
        HtmlSelection sel = selection(host);
        if (key == KeyCodes.A && Keys.isCommand(mods)) {
            sel.selectAllChildren(host);
            return true;
        }
        return switch (key) {
            case KeyCodes.LEFT, KeyCodes.RIGHT, KeyCodes.UP, KeyCodes.DOWN, KeyCodes.HOME, KeyCodes.END -> move(host, sel, key, shift, word);
            case KeyCodes.BACKSPACE, KeyCodes.DELETE -> {
                int dir = key == KeyCodes.BACKSPACE ? -1 : 1;
                yield edit(host, (word ? "deleteWord" : "deleteContent") + (dir < 0 ? "Backward" : "Forward"), null, now -> beside(now, dir, word), this::erase);
            }
            case KeyCodes.ENTER, KeyCodes.KP_ENTER -> {
                boolean line = shift || EditableDom.isPlaintextOnly(host);
                yield edit(host, line ? "insertLineBreak" : "insertParagraph", null, now -> chosen(now, "\n"), (tree, now, at) -> {
                    EditDelete.run(tree, now, at);
                    EditText then = at.from() < at.to() ? read(host) : now;
                    if (then == null) return at.from();
                    if (!line) return EditSplit.run(tree, then, at.from());
                    EditInsert.newline(tree, then, at.from());
                    return at.from() + 1;
                });
            }
            default -> false;
        };
    }

    /** Backspace（{@code dir} が負）か Delete が消す範囲: 選択に中身があればそれ、無ければキャレットの隣（消す物が無ければ空の範囲）。 */
    @Nullable
    private Cut beside(EditText now, int dir, boolean word) {
        Cut sel = chosen(now, "");
        if (sel == null || sel.from() < sel.to() || !selection(now.host()).isCollapsed() && now.offsetOf(sel.start()) < now.offsetOf(sel.end())) return sel;
        Cut one = now.deletion(sel.from(), dir, word);
        return one != null ? one : sel;
    }

    /** キャレットのキー。 */
    private boolean move(HtmlNode host, HtmlSelection sel, int key, boolean shift, boolean word) {
        EditText now = read(host);
        if (now == null) return true;
        Spot from = focusSpot(now, sel), to;
        if (key == KeyCodes.HOME || key == KeyCodes.END) {
            boolean end = key == KeyCodes.END;
            to = word ? new Spot(end ? now.length() : 0) : new EditLines(view, now).lineEdge(from, end);
        } else {
            int step = arrow(now, from.at(), key);
            if (Math.abs(step) == 2) to = LineSearch.move(new EditLines(view, now), from, step / 2);
            else if (!shift && !sel.isCollapsed()) to = new Spot(now.offsetOf(step < 0 ? DomSelectionNav.startPoint(sel) : DomSelectionNav.endPoint(sel)));
            else to = new Spot(word ? now.stepWord(from.at(), step) : now.move(from.at(), step));
        }
        boolean stays = to.at() == from.at() && (shift || sel.isCollapsed()); // 動かなければ、置いてある境界点のまま
        put(stays ? DomSelectionNav.focusPoint(sel) : now.caretAt(to.at()), to, sel, shift);
        return true;
    }

    /** 画面の矢印のキーの、位置 {@code at} の行での向き: 行の中を前（-1）か後ろ（1）へ、または前の行（-2）か後ろの行（2）へ。 */
    public static int arrow(EditText now, int at, int key) {
        Style style = now.place(at).block().box.style;
        int flow = WritingModes.flowOf(style.inherited.writingMode), dir = key == KeyCodes.LEFT || key == KeyCodes.UP ? -1 : 1;
        if (WritingModes.isVertical(flow) != (key == KeyCodes.UP || key == KeyCodes.DOWN)) return WritingModes.blockFromRight(flow) ? -2 * dir : 2 * dir;
        return style.facts.rtl != WritingModes.lineLeftAtBottom(flow) ? -dir : dir;
    }

    // ---- IME ----

    /** {@code c} が、まだ続いている変換か。 */
    boolean composes(Composition c) {
        return composing.get() == c;
    }

    /** {@code host} で続いている変換（無ければ null）。 */
    @Nullable
    private Composition composing(HtmlNode host) {
        Composition c = composing.get();
        return c != null && c.target() == host ? c : null;
    }

    boolean writable(HtmlNode host) {
        return TargetEditor.writable(view, host);
    }

    boolean focused(HtmlNode host) {
        return view.interactionState().focusedNode() == host;
    }

    // ---- ポインタ ----

    @Nullable
    private Spot spotAt(@Nullable EditText now, double x, double y) {
        double[] p = now == null ? null : PanelSpace.toLayout(view, now.host(), x, y);
        return p == null ? null : LineSearch.hit(new EditLines(view, now), (float) p[0], (float) p[1]);
    }

    @Override
    public int hit(HtmlNode host, double x, double y) {
        Spot s = spotAt(read(host), x, y);
        return s == null ? -1 : s.at();
    }

    @Override
    public boolean press(HtmlNode host, double x, double y, int count) {
        EditText now = read(host);
        Spot s = spotAt(now, x, y);
        if (s == null) return false;
        HtmlSelection sel = (HtmlSelection) document().getSelection();
        if (count == 1) {
            put(now.caretAt(s.at()), s, sel, false);
            return true;
        }
        int[] r = count == 2 ? now.wordRange(s.at()) : new int[] {now.lineStart(s.at()), now.lineEnd(s.at())};
        DomPoint from = now.pointAt(r[0], false), to = now.caretAt(r[1]);
        sel.setBaseAndExtent(from.node(), from.offset(), to.node(), to.offset());
        return true;
    }

    @Override
    public boolean drag(HtmlNode host, double x, double y) {
        EditText now = read(host);
        Spot s = spotAt(now, x, y);
        if (s != null) place(now, s, true);
        return s != null;
    }

    @Override
    public boolean covers(HtmlNode host, double x, double y) {
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        EditText now = sel == null || sel.isCollapsed() ? null : read(host);
        DomPoint[] r = now == null ? null : now.editRange(sel);
        Spot s = r == null ? null : spotAt(now, x, y);
        return s != null && s.at() >= now.offsetOf(r[0]) && s.at() <= now.offsetOf(r[1]);
    }

    @Override
    @Nullable
    public Place placeAt(HtmlNode host, double x, double y) {
        EditText now = read(host);
        if (now == null) return null;
        Spot s = spotAt(now, x, y);
        return new HostPoint(host, now.caretAt(s != null ? s.at() : now.length()));
    }

    // ---- 取り消し・やり直し ----

    @Override
    public Selected selected(HtmlNode host) {
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        DomPoint none = sel == null ? DomSelectionNav.initialPoint(host) : null;
        return new Selected(host, sel == null ? none : DomSelectionNav.anchorPoint(sel), sel == null ? none : DomSelectionNav.focusPoint(sel));
    }

    @Override
    public boolean allows(HtmlNode host, String inputType) {
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        return events.before(host, inputType, null, null, false, sel == null ? null : DomSelectionNav.startPoint(sel), sel == null ? null : DomSelectionNav.endPoint(sel));
    }

    @Override
    public void select(Selected to) {
        HtmlNode host = to.target();
        DomPoint a = inside(host, to.anchor()), b = inside(host, to.focus());
        selection(host).setBaseAndExtent(a.node(), a.offset(), b.node(), b.offset());
    }

    @Override
    public void sendInput(HtmlNode host, String inputType) {
        events.after(host, inputType, null, null, false);
    }

    /** 境界点 {@code p}（スクリプトがその後 DOM を変えていれば、編集の根の中の近い点）。 */
    private static DomPoint inside(HtmlNode host, DomPoint p) {
        return DomSelectionNav.isInside(host, p.node()) ? new DomPoint(p.node(), Math.min(p.offset(), DomSelectionNav.size(p.node())))
                : DomSelectionNav.initialPoint(host);
    }

    // ---- 描画と状態 ----

    /** 選択が編集の根の中に無ければ始めに置く（スクリプトが置いた選択は変えない）。 */
    @Override
    public boolean focus(HtmlNode host) {
        if (DomSelectionNav.selectionInside(host) == null) {
            selection(host);
            (document()).takeSelectionChange(); // 今描いている重ね描きに入る
        }
        return selection(host).isCollapsed() && composing(host) == null;
    }

    @Override
    public void overlay(OverlayOps out, HtmlNode host, boolean caret) {
        EditText now = peek(host);
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        if (now == null || sel == null) return;
        Composition c = composing(host);
        int[] own = c == null ? null : c.place();
        EditOverlay.paint(out, new EditLines(view, now), now.offsetOf(DomSelectionNav.startPoint(sel)), now.offsetOf(DomSelectionNav.endPoint(sel)),
                own == null ? 0 : own[0], own == null ? 0 : own[1], caret ? focusSpot(now, sel) : null);
    }

    @Override
    public float @Nullable [] caret(HtmlNode host) {
        EditText now = peek(host);
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        return now == null ? null : new EditLines(view, now).caret(sel != null ? focusSpot(now, sel) : new Spot(0));
    }

    @Override
    public EditSnapshot snapshot(HtmlNode host, float[] caret) {
        EditText now = reader.shown(host);
        Selected sel = selected(host);
        int a = now.offsetOf(sel.anchor()), b = now.offsetOf(sel.focus()), start = Math.min(a, b), end = Math.max(a, b), n = EditSnapshot.AROUND;
        Composition c = composing(host);
        String composed = c == null || c.place() == null ? "" : c.text(); // 頁が書き替えて、もう自分の文字と分からなければ無い
        return new EditSnapshot(start, end, b < a, composed, composed.isEmpty() ? 0 : c.cursor(), caret,
                now.text(Math.max(0, start - n), start), now.text(end, Math.min(now.length(), end + n)));
    }
}
