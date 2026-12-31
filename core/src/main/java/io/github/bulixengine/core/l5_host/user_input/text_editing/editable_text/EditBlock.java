package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.TextContent;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.WhiteSpaceProcessing;
import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * ブロック 1 つの中の、段落と子のブロックの並び（BX-381。{@link EditText} の枝）。{@link BoxNode} だけから作る不変の値で、箱が前回と同じ
 * （{@code ==}）ブロックは前回のものを使う。1 文字打って作り直すのは、その段落と、祖先のブロックの並びだけ。
 *
 * <p>何がブロックか・空白がまとまるか・何が 1 つの物かは、レイアウトが読むのと同じ箱の値で決める（タグの表を別に持たない）。</p>
 */
public final class EditBlock implements EditPart {
    /** 1 つの位置のある段落: 段落の始めの平文の位置 {@code base}、段落を直に持つブロック、段落の中の位置。 */
    public record Place(EditParagraph line, int base, EditBlock block, int at) {
        public int offset() {
            return base + at;
        }

        /** この位置の行の始めが、ブロックの中身の始めか。 */
        boolean startsBlock() {
            return line.lineStart(at) == 0 && block.parts[0] == line;
        }
    }

    public final BoxNode box;
    /** 段落とブロック（文書の順。キャレットの止まる所の無いブロックは入らない）。 */
    public final EditPart[] parts;
    /** {@link #parts} の始めの、このブロックの始めからの位置（並びの間には境目の改行が 1 つずつある）。 */
    final int[] start;
    private final int length;

    private EditBlock(BoxNode box, EditPart[] parts) {
        this.box = box;
        this.parts = parts;
        this.start = new int[parts.length];
        int at = 0;
        for (int i = 0; i < parts.length; i++) {
            start[i] = at;
            at += parts[i].length() + 1;
        }
        this.length = at - 1;
    }

    @Override
    public int length() {
        return length;
    }

    /** 編集の根の箱 {@code host} のブロック（中身が無くても、止まる所を 1 つ持つ）。 */
    static EditBlock host(BoxNode host, @Nullable EditBlock prev) {
        EditBlock b = of(host, prev);
        return b != null ? b : new EditBlock(host, new EditPart[] {hollow(host.node)});
    }

    /** 箱 {@code box} のブロック（止まる所が無ければ null）。{@code prev} は同じ節の前回のもの。 */
    @Nullable
    private static EditBlock of(BoxNode box, @Nullable EditBlock prev) {
        if (prev != null && prev.box == box) return prev;
        Walk w = new Walk(prev);
        w.children(box);
        w.edge();
        if (w.parts.isEmpty()) {
            if (!standsEmpty(box)) return null;
            w.parts.add(hollow(box.node));
        }
        return new EditBlock(box, w.parts.toArray(EditPart[]::new));
    }

    private static EditParagraph hollow(HtmlNode block) {
        EditParagraph.Builder b = new EditParagraph.Builder();
        b.mark(EditParagraph.EMPTY, block, null, -1, -1, 0);
        return b.build(false, false);
    }

    /** 中身の無いブロックが高さを持ち、キャレットが止まれるか（表のセル・印のあるリスト項目・自分の大きさを持つ箱）。 */
    private static boolean standsEmpty(BoxNode b) {
        return b.kind == BoxKind.TABLE_CELL || b.marker() != null || sized(b.style);
    }

    /** 中身が無くても高さを持つ箱か（自分の高さ・上下の余白・枠）。 */
    private static boolean sized(Style s) {
        return !s.facts.heightAuto || some(s.box.minHeight) || some(s.box.paddingTop) || some(s.box.paddingBottom) || some(s.box.borderTopWidth)
                || some(s.box.borderBottomWidth);
    }

    private static boolean isButton(BoxNode b) {
        return b.def.control() == ControlKind.BUTTON;
    }

    private static boolean some(long length) {
        return CssLength.isCalc(length) || CssLength.isLength(length) && CssLength.pixels(length) > 0;
    }

    // ---- 箱の種類 ----

    /** 段落を割る箱か（行の中に並ばない箱）。 */
    public static boolean isBlock(BoxNode b) {
        return b.kind != BoxKind.INLINE && b.kind != BoxKind.CONTENTS && b.kind != BoxKind.TEXT && b.kind != BoxKind.NONE && !b.kind.atomicInline();
    }

    /** 行の外に置く箱（float・絶対配置）か。前後の文字は同じ行に続く。 */
    static boolean isAside(BoxNode b) {
        return b.style.facts.floating || b.outOfFlowPositioned();
    }

    /** 編集できない部分（{@code contenteditable="false"}）の箱か。 */
    static boolean isIsland(BoxNode b) {
        return EditableDom.parseState(b.values.attr("contenteditable")) == EditableDom.State.FALSE;
    }

    /** 中へ入らず 1 つの物として扱う箱か: 編集できない部分・{@code <hr>}・画像ほかの置換要素・フォームの部品（中身を持つ {@code button} は除く）。 */
    public static boolean isAtom(BoxNode b) {
        ControlKind control = b.def.control();
        if (isIsland(b) || control != ControlKind.NONE && control != ControlKind.BUTTON || b.def.atomic() && control != ControlKind.BUTTON) return true;
        ElementRole role = b.def.role();
        return role == ElementRole.HOST || role == ElementRole.SCENE || role == ElementRole.SCENE_PANEL || role == ElementRole.AUDIO
                || role == ElementRole.METER || "hr".equals(b.node.tag);
    }

    // ---- 組み立て ----

    /** ブロック 1 つの子を文書の順に辿り、段落と子のブロックに分ける。 */
    private static final class Walk {
        /** 行の状態: まだ見える物が無い・最後がまとめる空白・それ以外。 */
        private static final int START = 0, SPACE = 1, CONTENT = 2;
        final List<EditPart> parts = new ArrayList<>();
        private final EditPart @Nullable [] before;
        private int cursor;
        /** 前回のブロックの節 → 並びの番号（順に当たらない節に着いてから作る）。 */
        @Nullable
        private Map<HtmlNode, Integer> places;
        private final EditParagraph.Builder line = new EditParagraph.Builder();
        private int state = START;
        /** 後ろに見える物が来れば出す空白（行の終わりなら消える）と、それを行に並べる箱。 */
        @Nullable
        private HtmlNode space, spaceBox;
        private int spaceRaw, spaceRawEnd, spaceShown, spaceShownEnd;
        /** 後ろに何か続けば行を割る改行（段落の終わりなら幅 0 の置き場）と、それを行に並べる箱。{@code <br>} は {@code breakRaw} が -1。 */
        @Nullable
        private HtmlNode pendingBreak, breakBox;
        private int breakRaw, breakRawEnd, breakShown;
        /** 待っている改行（文字の改行）が、空白をまとめない節のものか。 */
        private byte breakKind;
        /** 今いる行内の塊（{@code inline-block}）の節。 */
        @Nullable
        private HtmlNode inner;

        Walk(@Nullable EditBlock prev) {
            before = prev != null ? prev.parts : null;
        }

        void children(BoxNode parent) {
            BoxChildren kids = parent.children;
            for (int c = 0, n = kids.chunkCount(); c < n; c++) {
                BoxChunk chunk = kids.chunk(c);
                for (int i = 0, m = chunk.size(); i < m; i++) box(chunk.get(i));
            }
        }

        private void box(BoxNode b) {
            if (b.kind == BoxKind.NONE || b.kind == BoxKind.TABLE_COLUMN || b.def.role() == ElementRole.WBR) return;
            if (b.kind == BoxKind.TEXT) {
                text(b);
            } else if (b.def.role() == ElementRole.BR) {
                lineBreak(b.node, -1, -1, 0);
            } else if (isAtom(b)) {
                atom(b);
            } else if (isBlock(b)) {
                block(b);
            } else if (b.kind.atomicInline()) {
                cluster(b);
            } else {
                children(b);
            }
        }

        /** 節 {@code node} の前回のブロック（文書の順に引かれるので、ふつうは前に引いた物の次にある）。 */
        @Nullable
        private EditBlock prevOf(HtmlNode node) {
            if (before == null) return null;
            while (cursor < before.length && !(before[cursor] instanceof EditBlock)) cursor++;
            if (cursor < before.length && ((EditBlock) before[cursor]).box.node == node) return (EditBlock) before[cursor++];
            if (places == null) {
                places = new IdentityHashMap<>();
                for (int i = 0; i < before.length; i++) if (before[i] instanceof EditBlock e) places.put(e.box.node, i);
            }
            Integer at = places.get(node);
            if (at == null) return null;
            cursor = at + 1;
            return (EditBlock) before[at];
        }

        private void block(BoxNode b) {
            EditBlock block = of(b, prevOf(b.node));
            boolean aside = isAside(b);
            if (block == null && aside) return; // 止まる所の無い float・絶対配置の箱は、行を割らない
            int outer = state;
            if (aside) flushSpace(); // 行は後ろへ続くので、前の空白は見える
            edge();
            if (block != null) parts.add(block);
            if (aside) state = outer;
        }

        /** 1 つの物。1 行を占める物（ブロック）は自分だけの段落になる。行の外に置く物は、前後の空白のつながりを変えない。 */
        private void atom(BoxNode b) {
            boolean aside = isAside(b), block = isBlock(b) && !aside;
            int outer = state;
            if (block) edge();
            content();
            line.put(aside ? EditParagraph.ASIDE : EditParagraph.ATOM, b.node, inner, EditParagraph.OBJECT);
            if (aside) state = outer;
            if (!block) return;
            parts.add(line.build(true, isIsland(b)));
            state = START;
        }

        /**
         * 行内の塊: 中の行は塊の中だけで続く（端の空白は消え、塊の前後の空白は残る）。塊の最後の改行も、外に何か続けば 1 つの改行に数える（塊の中と
         * 外は、見た目が隣でも別の止まる所）。中に止まる所の無い塊は、見える大きさを持てば 1 つの物で、持たなければ何でもない。どれも Chrome と同じ。
         */
        private void cluster(BoxNode b) {
            if (!holds(b)) {
                if (!isButton(b) && !sized(b.style)) return;
                content();
                line.put(EditParagraph.ATOM, b.node, inner, EditParagraph.OBJECT);
                return;
            }
            flushSpace();
            HtmlNode outer = inner;
            inner = b.node;
            state = START;
            children(b);
            space = null;
            inner = outer;
            state = CONTENT;
        }

        /** 塊 {@code b} の中に、キャレットの止まる所（見える文字・改行・物・高さを持つ空のブロック）があるか。 */
        private static boolean holds(BoxNode b) {
            for (int i = 0, n = b.children.size(); i < n; i++) if (stops(b.children.get(i))) return true;
            return false;
        }

        private static boolean stops(BoxNode c) {
            if (c.kind == BoxKind.NONE || c.kind == BoxKind.TABLE_COLUMN || c.def.role() == ElementRole.WBR) return false;
            if (c.kind == BoxKind.TEXT) return !c.style.facts.whiteSpace.collapses() ? !c.text.isEmpty() : c.text.chars().anyMatch(ch -> ch != ' ');
            return c.def.role() == ElementRole.BR || isAtom(c) || (isBlock(c) ? standsEmpty(c) : c.kind.atomicInline() && (isButton(c) || sized(c.style))) || holds(c);
        }

        private void text(BoxNode b) {
            HtmlNode node = b.node;
            String raw = b.source();
            WhiteSpace ws = b.style.facts.whiteSpace;
            String s = WhiteSpaceProcessing.normalize(raw, ws);
            int[] from = WhiteSpaceProcessing.sources(raw, ws), shown = TextContent.transformed(s, b.text, b.style);
            boolean spaces = ws.collapses(), newlines = ws.preservesNewlines();
            byte kind = spaces ? EditParagraph.TEXT : EditParagraph.KEPT;
            for (int i = 0, n = s.length(); i < n; ) {
                char c = s.charAt(i);
                int r = from == null ? i : from[i], re = from == null ? i + 1 : from[i + 1];
                int v = shown == null ? i : shown[i], ve = shown == null ? i + 1 : shown[i + 1];
                if (c == '\n' && newlines) {
                    lineBreak(node, r, re, v);
                    breakKind = kind;
                    i++;
                } else if (c == ' ' && spaces) {
                    if (state == CONTENT) {
                        space = node;
                        spaceBox = inner;
                        spaceRaw = r;
                        spaceRawEnd = re;
                        spaceShown = v;
                        spaceShownEnd = ve;
                        state = SPACE;
                    }
                    i++;
                } else {
                    int e = i + 1;
                    if (from == null && shown == null) while (e < n && (s.charAt(e) != ' ' || !spaces) && (s.charAt(e) != '\n' || !newlines)) e++;
                    content();
                    line.text(kind, node, inner, s, i, e, r, re + e - i - 1, v, ve + e - i - 1);
                    i = e;
                }
            }
        }

        private void lineBreak(HtmlNode node, int raw, int rawEnd, int shown) {
            space = null; // 改行の前の空白は残らない
            flushBreak();
            pendingBreak = node;
            breakBox = inner;
            breakRaw = raw;
            breakRawEnd = rawEnd;
            breakShown = shown;
            state = START;
        }

        /** 行に見える物が来る: 待っている改行と空白を出す。 */
        private void content() {
            flushSpace();
            flushBreak();
            state = CONTENT;
        }

        /** 待っている空白を出す（前に改行も待っていれば、その改行は塊の最後のもので、空白はその塊の後ろにある）。 */
        private void flushSpace() {
            if (space == null) return;
            flushBreak();
            line.text(EditParagraph.TEXT, space, spaceBox, " ", 0, 1, spaceRaw, spaceRawEnd, spaceShown, spaceShownEnd);
            space = null;
        }

        private void flushBreak() {
            if (pendingBreak == null) return;
            if (breakRaw < 0) line.put(EditParagraph.BREAK, pendingBreak, breakBox, '\n');
            else line.text(breakKind, pendingBreak, breakBox, "\n", 0, 1, breakRaw, breakRawEnd, breakShown, breakShown + 1);
            pendingBreak = null;
        }

        /** ブロックの境目: 段落を閉じる。 */
        void edge() {
            space = null;
            if (pendingBreak != null) line.mark(EditParagraph.HOLDER, pendingBreak, breakBox, breakRaw, breakRawEnd, breakShown);
            pendingBreak = null;
            if (!line.isEmpty()) parts.add(line.build(false, false));
            state = START;
        }
    }

    // ---- DOM → 位置 ----

    /** 境界点 {@code p} のある段落と、その中の位置。{@code base} はこのブロックの始めの位置。 */
    Place locate(DomPoint p, int base) {
        int lo = 0, hi = parts.length; // 始めが p より前にある部分の数
        while (lo < hi) {
            int m = (lo + hi) >>> 1;
            if (DomSelectionNav.compare(startOf(m), p) < 0) lo = m + 1;
            else hi = m;
        }
        if (lo > 0) {
            int at = base + start[lo - 1];
            if (parts[lo - 1] instanceof EditParagraph par) {
                int k = par.offsetOf(p);
                if (k < par.length() || lo == parts.length || par.holds(p.node()) || endsAt(par, p, lo)) return new Place(par, at, this, k);
            } else if (DomSelectionNav.isInside(((EditBlock) parts[lo - 1]).box.node, p.node())) {
                return ((EditBlock) parts[lo - 1]).locate(p, at);
            }
        }
        // ブロックの間の点は次の行の始め。最後か、隣に止まれない部分の手前なら、前の行の終わり（表の中の行を除く）
        boolean back = lo == parts.length || lo > 0 && parts[lo] instanceof EditParagraph p1 && p1.island
                && !(parts[lo - 1] instanceof EditBlock b && isTable(b.box.kind));
        return place(back ? lo == parts.length ? length : start[lo] - 1 : start[lo], base);
    }

    static boolean isTable(BoxKind k) {
        return k == BoxKind.TABLE || k == BoxKind.INLINE_TABLE;
    }

    private DomPoint startOf(int part) {
        return parts[part] instanceof EditParagraph par ? par.start() : DomSelectionNav.beforeNode(((EditBlock) parts[part]).box.node);
    }

    /**
     * 段落 {@code par} の中身の後ろ、次の部分 {@code next} の手前の点 {@code p} が、段落の終わりか（でなければ次の部分の始め）。行の中身の後ろの
     * 点はその行の終わり（{@code <hr>} の手前の点は、行の終わりに別の点があるなら {@code <hr>} の手前）。1 行を占める物の行は、物のすぐ後ろの点
     * だけ（次の行の空の {@code <br>} や画像の手前と同じ点なら、次の行）。編集できないブロックの後ろは、止まる所の無いその行でなく次の行。
     */
    private boolean endsAt(EditParagraph par, DomPoint p, int next) {
        boolean starts = p.equals(startOf(next)), line = parts[next] instanceof EditParagraph n && !n.solid;
        if (starts && line) return false;
        if (par.solid) return !par.island && p.equals(EditParagraph.after(par.item(0)));
        return !starts || p.offset() > 0 && (parts[next] instanceof EditBlock || p.equals(par.point(par.length(), true)));
    }

    /** このブロックの始めから {@code at} の位置のある、並びの番号。 */
    int partAt(int at) {
        int lo = 0, hi = parts.length - 1;
        while (lo < hi) {
            int m = (lo + hi + 1) >>> 1;
            if (start[m] <= at) lo = m;
            else hi = m - 1;
        }
        return lo;
    }

    /** このブロックの始めから {@code at} の位置の段落（{@code base} はこのブロックの始めの位置）。 */
    Place place(int at, int base) {
        EditBlock b = this;
        while (true) {
            int i = b.partAt(at);
            at -= b.start[i];
            base += b.start[i];
            if (b.parts[i] instanceof EditParagraph par) return new Place(par, base, b, at);
            b = (EditBlock) b.parts[i];
        }
    }
}
