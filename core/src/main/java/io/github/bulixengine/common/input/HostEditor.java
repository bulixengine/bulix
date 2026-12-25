package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.common.input.TargetEditor.Selected;
import io.github.bulixengine.common.input.EditLines.Spot;
import io.github.bulixengine.common.input.EditText.Cut;
import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.view.PanelSpace;
import io.github.bulixengine.core.box.BoxKind;
import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.css.WritingModes;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.platform.window.KeyCodes;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * {@code contenteditable} の編集の根の編集（M6a-9）。
 *
 * <p>どのコマンドも同じ道を通る（{@link HostEdit}）: 変える範囲を平文の上で決め（{@link EditText}）→ {@code beforeinput} → DOM を変え（{@link EditDelete}・
 * {@link EditInsert}・{@link EditSplit}）→ 組み直した平文の位置へキャレットを置き → {@code input}。DOM の変更は {@link EditTree} が 1 つずつ履歴へ
 * 記録するので、コマンドごとの取り消しは無い。選択は文書の {@link HtmlSelection} が持つ。</p>
 */
final class HostEditor implements TargetEditor {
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
        private final Function<EditText, Cut> aim;
        private final int selects;
        private final Change change;
        private EditText now;
        private Cut at;
        private boolean changed;

        HostEdit(HtmlNode host, String type, @Nullable String data, Function<EditText, Cut> aim, int selects, Change change) {
            this.host = host;
            this.type = type;
            this.data = data;
            this.aim = aim;
            this.selects = selects;
            this.change = change;
        }

        @Override
        public boolean ask() {
            finish();
            return stands() && events.before(host, type, data, false, at.start(), at.end());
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
            EditHistory.Unit unit = history.unit();
            int steps = unit.size(), caret = change.apply(new EditTree((HtmlDocument) host.getOwnerDocument(), unit), now, at);
            if (caret >= 0) settle(host, caret, selects);
            changed = unit.size() > steps; // 変わらなければ、キャレットが動いただけ
            if (changed) unit.after(selected());
            return true;
        }

        @Override
        public void tell() {
            if (changed) events.after(host, type, data, false);
        }

        @Override
        public Selected selected() {
            return HostEditor.this.selected(host);
        }
    }

    /** 最後に置いたキャレットの、DOM の境界点では表せない分（折り返しのどちらの行に立つか・上下の移動が目指す位置）。選択が動けば効かない。 */
    private record Kept(DomPoint at, Spot spot) { }

    /**
     * 変換 1 回: 変更を溜める操作と、始めた平文の位置（{@code replaced} なら、始めに選択を置き換えた）と、今の未確定文字列の始め（1 行を占める物の隣で
     * 始めた文字は、その隣の新しい行に入る）。
     */
    private static final class Composition {
        final HtmlNode host;
        final EditHistory.Unit unit;
        final int start;
        final boolean replaced;
        int from;
        String text = "";
        int cursor;

        Composition(Selected before, Cut at) {
            host = before.target();
            unit = new EditHistory.Unit(before);
            start = from = at.from();
            replaced = at.from() < at.to();
        }

        int end() {
            return from + text.length();
        }
    }

    private final EngineView view;
    private final DomInputEvents events;
    private final EditHistory history;
    /** 最後に読んだ平文（箱の同じ部分を次に使う。フォーカスが離れたら捨てる）。 */
    @Nullable
    private EditText text;
    @Nullable
    private Kept kept;
    @Nullable
    private Composition composition;

    HostEditor(EngineView view, EditHistory history) {
        this.view = view;
        this.events = new DomInputEvents(view);
        this.history = history;
    }

    /** フォーカスが編集の根から離れた: 変換を終え、読んだ平文を捨てる。 */
    void leave() {
        finish();
        text = null;
        kept = null;
    }

    // ---- 読む ----

    /** {@code host} の今の平文（未反映の変更があれば組んでから。描かれていなければ null）。 */
    @Nullable
    private EditText read(HtmlNode host) {
        view.queryFrame();
        return shown(host);
    }

    /** {@code host} の、直近に組んだ平文。 */
    @Nullable
    private EditText shown(HtmlNode host) {
        BoxNode box = view.inputState().events.shows(host) ? view.boxOf(host) : null; // よその文書へ移った編集の根には触れない
        if (box == null || box.kind == BoxKind.NONE) return null;
        return text = EditText.of(box, text);
    }

    /** 状態の問いのための {@link #read}: 組むのは、編集の根の中か祖先に変更があるときだけ。 */
    @Nullable
    private EditText peek(HtmlNode host) {
        view.queryFrame(host);
        return shown(host);
    }

    /** {@code host} の中の選択（無ければ、始めに置く）。 */
    private static HtmlSelection selection(HtmlNode host) {
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        if (sel != null) return sel;
        sel = (HtmlSelection) host.getOwnerDocument().getSelection();
        DomPoint p = DomSelectionNav.initialPoint(host);
        sel.collapse(p.node(), p.offset());
        return sel;
    }

    /** 選択の動く端の、キャレットの場所。 */
    private Spot focusSpot(EditText now, HtmlSelection sel) {
        DomPoint p = DomSelectionNav.focusPoint(sel);
        int at = now.offsetOf(p);
        return kept != null && kept.at.equals(p) && kept.spot.at() == at ? kept.spot : new Spot(at);
    }

    /** 選択を {@code in} に替える編集の範囲（編集できる所に無ければ null）。 */
    @Nullable
    private static Cut chosen(EditText now, String in) {
        return cut(now, in, now.editRange(selection(now.host())));
    }

    /** 範囲 {@code r} を {@code in} に替える編集の範囲（イベントへ渡すのは {@code r} そのもの）。 */
    @Nullable
    private static Cut cut(EditText now, String in, DomPoint @Nullable [] r) {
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
        kept = new Kept(p, spot);
    }

    // ---- 編集 ----

    private boolean edit(HtmlNode host, String type, @Nullable String data, Function<EditText, Cut> aim, Change change) {
        return history.perform(new HostEdit(host, type, data, aim, 0, change));
    }

    /** 変えた DOM を組み直し、キャレットを平文の {@code caret} に置く（その前の {@code selects} 文字を選ぶ）。 */
    private void settle(HtmlNode host, int caret, int selects) {
        EditText now = read(host);
        if (now == null) return;
        if (selects > 0) {
            DomPoint from = now.pointAt(Math.max(0, caret - selects), false);
            selection(host).collapse(from.node(), from.offset());
        }
        place(now, new Spot(Math.clamp(caret, 0, now.length())), selects > 0);
    }

    /** 範囲を消し、キャレットの位置を返す（隣に消す物の無いキャレットなら -1: 何も起きない）。 */
    private static int erase(EditTree tree, EditText now, Cut at) {
        HtmlSelection sel = selection(now.host());
        boolean stays = at.from() == at.to() && sel.isCollapsed() && at.from() == now.offsetOf(DomSelectionNav.focusPoint(sel));
        EditDelete.run(tree, now, at);
        return stays ? -1 : at.from();
    }

    /**
     * 平文の範囲 {@code at} を {@code s} に替え、入れた文字の終わりの位置を返す。範囲の始めの文字の節に入っている分は、その節の中で替える（打った文字は、
     * 選んでいた文字と同じ太字やリンクの中に残る）。
     */
    private int replace(EditTree tree, EditText now, Cut at, String s) {
        int keep = s.isEmpty() ? at.from() : now.sameText(at.from(), at.to());
        EditDelete.run(tree, now, keep, at.to(), at.fills());
        return write(tree, keep < at.to() && !s.isEmpty() ? read(now.host()) : now, at.from(), keep, s);
    }

    /** 平文の {@code [from, to)}（空か、1 つの文字の節の中）へ {@code s} を書き、その終わりの位置を返す。{@code now} が無ければ（受け手が隠した）何もしない。 */
    private int write(EditTree tree, @Nullable EditText now, int from, int to, String s) {
        if (now == null || s.isEmpty()) return from;
        DomPoint end = EditInsert.text(tree, now, from, to, s);
        EditText then = read(now.host());
        return then == null ? from : then.offsetOf(end);
    }

    private static String lines(String s) {
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** 打つ文字列の改行は、Enter と同じ段落の分割になる（平文だけの編集の根では文字のまま）。 */
    @Override
    public boolean type(HtmlNode host, String s) {
        String[] parts = EditableDom.isPlaintextOnly(host) ? new String[] {lines(s)} : lines(s).split("\n", -1);
        return edit(host, "insertText", s, now -> chosen(now, s), (tree, now, cut) -> {
            int at = replace(tree, now, cut, parts[0]);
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
    public Edit insertion(HtmlNode host, String s, String inputType, @Nullable Place at) {
        String text = lines(s);
        return new HostEdit(host, inputType, EditableDom.isPlaintextOnly(host) ? text : null, now -> {
            if (!(at instanceof HostPlace place)) return chosen(now, text);
            DomPoint p = place.now();
            return p == null ? null : cut(now, text, now.editRange(p, p, p));
        }, at == null ? 0 : text.length(), (tree, now, cut) -> replace(tree, now, cut, text));
    }

    @Override
    public Edit deletion(Taken taken, String inputType, @Nullable Place goal) {
        HtmlNode host = taken.owner();
        return new HostEdit(host, inputType, null, now -> taken.stands() ? chosen(now, "") : null, 0, (tree, now, at) -> {
            DomPoint p = goal instanceof HostPlace place ? place.now() : null;
            int to = p == null ? at.from() : now.offsetOf(p), after = now.length() - to; // 置き場所より後ろの文字の数は、消しても変わらない
            EditText then = erase(tree, now, at) < 0 ? null : read(host);
            if (then == null) return -1;
            int caret = to > at.to() ? then.length() - after : Math.min(to, at.from());
            if (p != null) ((HostPlace) goal).move(then.caretAt(caret));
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
        if (key == KeyCodes.A && (mods & (KeyCodes.MOD_CONTROL | KeyCodes.MOD_SUPER)) != 0) {
            sel.selectAllChildren(host);
            return true;
        }
        return switch (key) {
            case KeyCodes.LEFT, KeyCodes.RIGHT, KeyCodes.UP, KeyCodes.DOWN, KeyCodes.HOME, KeyCodes.END -> move(host, sel, key, shift, word);
            case KeyCodes.BACKSPACE, KeyCodes.DELETE -> {
                int dir = key == KeyCodes.BACKSPACE ? -1 : 1;
                yield edit(host, (word ? "deleteWord" : "deleteContent") + (dir < 0 ? "Backward" : "Forward"), null, now -> beside(now, dir, word), HostEditor::erase);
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
    private static Cut beside(EditText now, int dir, boolean word) {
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
    private static int arrow(EditText now, int at, int key) {
        Style style = now.place(at).block().box.style;
        int flow = WritingModes.flowOf(style.inherited.writingMode), dir = key == KeyCodes.LEFT || key == KeyCodes.UP ? -1 : 1;
        if (WritingModes.isVertical(flow) != (key == KeyCodes.UP || key == KeyCodes.DOWN)) return WritingModes.blockFromRight(flow) ? -2 * dir : 2 * dir;
        return style.facts.rtl != WritingModes.lineLeftAtBottom(flow) ? -dir : dir;
    }

    // ---- IME ----

    @Override
    public boolean composing(HtmlNode host) {
        return composition != null && composition.host == host;
    }

    @Override
    public void compositionStart(HtmlNode host) {
        finish();
        events.composition(host, "compositionstart", "");
    }

    /**
     * 未確定文字列を替える: 前の未確定文字列（初めなら選択）を選んで打つのと同じ置き換えで、変更は変換の間 1 つの操作に溜まる。何も置き換えずに始めた
     * 変換が空になったら、溜めた変更を戻す（頁が間に中身を替えていて戻せなければ、文字だけを消す）。
     */
    @Override
    public void compositionUpdate(HtmlNode host, @Nullable String data, int cursor) {
        String s = data != null ? data : "";
        events.composition(host, "compositionupdate", s);
        EditText now = read(host);
        Cut cut = now == null ? null : composed(now, s);
        if (cut == null) return;
        events.before(host, "insertCompositionText", s, true, cut.start(), cut.end()); // 変換中の入力は取り消せない
        now = TargetEditor.writable(view, host) ? read(host) : null;
        cut = now == null ? null : composed(now, s);
        if (cut == null) return;
        if (composition == null) composition = new Composition(selected(host), cut);
        Composition c = composition;
        if (s.isEmpty() && !c.replaced && history.takeBack(c.unit, 0)) {
            c.from = c.start;
        } else {
            c.from = replace(new EditTree((HtmlDocument) host.getOwnerDocument(), c.unit), now, cut, s) - s.length();
        }
        c.text = s;
        c.cursor = Math.clamp(cursor, 0, s.length());
        settle(host, c.from + c.cursor, 0);
        c.unit.after(selected(host));
        events.after(host, "insertCompositionText", s, true);
    }

    /** {@code s} に替える未確定文字列の範囲（変換の始めなら今の選択）。スクリプトが文字列を変えていれば、そこまでを 1 つの操作にして始め直す。 */
    @Nullable
    private Cut composed(EditText now, String s) {
        Composition c = composition;
        if (c != null && c.host == now.host() && c.end() <= now.length()
                && now.text(c.from, c.end()).replace('\u00A0', ' ').equals(c.text.replace('\u00A0', ' '))) {
            return new Cut(c.from, c.end(), true, now.pointAt(c.from, false), now.caretAt(c.end()));
        }
        finish();
        return chosen(now, s);
    }

    @Override
    public void compositionEnd(HtmlNode host, @Nullable String data) {
        boolean active = composing(host);
        String committed = data != null ? data : active ? composition.text : "";
        if (active || !committed.isEmpty()) compositionUpdate(host, committed, committed.length());
        finish();
        events.composition(host, "compositionend", committed);
    }

    /** 変換の途中なら、そこまでの変更を 1 つの操作として履歴に積んで終える。 */
    void finish() {
        Composition c = composition;
        composition = null;
        if (c != null) history.push(c.unit);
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
        HtmlSelection sel = (HtmlSelection) host.getOwnerDocument().getSelection();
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
        return new HostPlace(host, now.caretAt(s != null ? s.at() : now.length()));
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
        return events.before(host, inputType, null, false, sel == null ? null : DomSelectionNav.startPoint(sel), sel == null ? null : DomSelectionNav.endPoint(sel));
    }

    @Override
    public void select(Selected to) {
        HtmlNode host = to.target();
        DomPoint a = inside(host, to.anchor()), b = inside(host, to.focus());
        selection(host).setBaseAndExtent(a.node(), a.offset(), b.node(), b.offset());
    }

    @Override
    public void sendInput(HtmlNode host, String inputType) {
        events.after(host, inputType, null, false);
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
        if (composition != null && composition.host != host) finish();
        if (DomSelectionNav.selectionInside(host) == null) {
            selection(host);
            ((HtmlDocument) host.getOwnerDocument()).takeSelectionChange(); // 今描いている重ね描きに入る
        }
        return selection(host).isCollapsed() && composition == null;
    }

    @Override
    public void overlay(OverlayOps out, HtmlNode host, boolean caret) {
        EditText now = peek(host);
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        if (now == null || sel == null) return;
        Composition c = composition != null && composition.host == host ? composition : null;
        EditOverlay.paint(out, new EditLines(view, now), now.offsetOf(DomSelectionNav.startPoint(sel)), now.offsetOf(DomSelectionNav.endPoint(sel)),
                c == null ? 0 : c.from, c == null ? 0 : c.end(), caret ? focusSpot(now, sel) : null);
    }

    @Override
    public float @Nullable [] caret(HtmlNode host) {
        EditText now = peek(host);
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        return now == null ? null : new EditLines(view, now).caret(sel != null ? focusSpot(now, sel) : new Spot(0));
    }

    @Override
    public EditSnapshot snapshot(HtmlNode host, float[] caret) {
        EditText now = shown(host);
        Selected sel = selected(host);
        int a = now.offsetOf(sel.anchor()), b = now.offsetOf(sel.focus()), start = Math.min(a, b), end = Math.max(a, b), n = EditSnapshot.AROUND;
        Composition c = composition != null && composition.host == host ? composition : null;
        return new EditSnapshot(start, end, b < a, c == null ? "" : c.text, c == null ? 0 : c.cursor, caret,
                now.text(Math.max(0, start - n), start), now.text(end, Math.min(now.length(), end + n)));
    }
}
