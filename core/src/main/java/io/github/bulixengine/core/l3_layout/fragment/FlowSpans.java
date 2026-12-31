package io.github.bulixengine.core.l3_layout.fragment;

import io.github.bulixengine.core.l2_document.box.BoxChildren;
import io.github.bulixengine.core.l2_document.box.BoxChunk;
import io.github.bulixengine.core.l2_document.box.value.BoxKind;
import io.github.bulixengine.core.l2_document.box.BoxNode;
import io.github.bulixengine.core.l3_layout.fragment.FlowEntry.Behind;

import java.util.Arrays;

/**
 * ブロックの流れの子を、1 つの {@link FlowChunk} にまとめる範囲へ分ける（1 回の整形の間だけの作業域。BX-369）。範囲は箱の塊（{@link BoxChunk}）ごとで、
 * インラインの連なりが境をまたぐ所だけ次の塊とつなぐ。中身が 2 塊以上の {@code display: contents} の箱は開いて、中身の塊ごとに分ける。
 *
 * <p>分け方は箱の種類とスタイルだけで決まり、整形の結果を見ない。見るのは境の前後の箱だけなので、費用は塊の数に比例する。連なりの決まりは
 * {@link FlowChunks} と同じ: 流れの外の箱だけの連なりは、文字か原子が続くときだけその行の中に入り（元がインライン水準でブロックの後ろでなければ、間の
 * float も一緒に。{@link FlowEntry.Behind}）、float だけかブロックが続けば閉じる。ブロックで終わるインライン（{@link InlineItems#endsWithBlock}）の後ろでも、流れの外の箱が続かなければ閉じる。</p>
 */
final class FlowSpans {
    private static final BoxChunk[] NONE = {};
    /**
     * 切れ端の後ろに残る連なり: 無い・流れの外の箱だけ・float を挟んでも行に入る流れの外の箱がある・インラインの中身がある（か、その後ろの続き）・
     * ブロックで終わるインラインがある（{@link InlineItems#endsWithBlock}。流れの外の箱が続けば {@link #INLINE}、それ以外なら閉じる）。
     */
    private static final int ENDED = -1, CLOSED = 0, OUT_OF_FLOW = 1, ITEMS = 2, INLINE = 3;
    /**
     * 切れ端の最初の中身（{@link #lead}・{@link #ahead}）: 無い・連なりの項目・float（{@link #ahead} では後ろに連なりの項目が続くもの）・流れの中の
     * ブロック・流れの外の箱（{@link #lead} だけ）。
     */
    private static final int EMPTY = 0, ITEM = 1, FLOAT = 2, BLOCK = 3, OOF = 4;

    private final BoxNode owner, skip;
    private final float cw;
    private final LayoutSession s;
    private final BoxChildren kids;
    /** 箱の塊の切れ端: 塊と、その中の {@code [from, to)}。全ての切れ端が箱の塊 1 つの全部なら（ほとんどの流れ）、配列を作らない（null）。 */
    private BoxChunk[] chunks;
    private int[] from, to;
    /** 範囲 k は {@code [start[k], start[k + 1])} 番目の切れ端。どの範囲も切れ端 1 つなら null。 */
    private int[] start;
    /** 切れ端から後ろの、流れの外の箱を除いて最初の中身（要るときに作る。{@link #next}）。 */
    private byte[] next;
    /** 切れ端の子を中に持つ {@code display: contents} の箱が並ぶ塊（外から。開いた箱が無ければ全体が null）。 */
    private BoxChunk[][] outer;
    private int pieces, count;
    /** {@code skip} のある切れ端（無ければ -1）。どの子が流れに入らないかは塊の外の事実なので、範囲の一部として鍵に入れる。 */
    private int skipAt = -1;
    /** 分けている所の前の中身（{@link FlowEntry#BEHIND}）。 */
    private Behind behind;

    /**
     * {@code owner} の子を分ける。{@code skip} は流れに入らない子（fieldset の描画される legend。無ければ null）、{@code behind} は最初の子の前の中身とみなすもの、
     * {@code cw} は内容の幅。
     */
    FlowSpans(BoxNode owner, BoxNode skip, Behind behind, float cw, LayoutSession s) {
        this.owner = owner;
        this.skip = skip;
        this.behind = behind;
        this.cw = cw;
        this.s = s;
        this.kids = owner.flow;
        int n = kids.chunkCount();
        boolean cut = false; // 中身の長い display: contents の箱か、空の塊がある
        for (int c = 0; c < n && !cut; c++) cut = kids.chunk(c).hasLongContents() || kids.chunk(c).size() == 0;
        if (cut) {
            chunks = new BoxChunk[n];
            from = new int[n];
            to = new int[n];
            walk(kids, NONE);
        } else {
            pieces = n;
        }
        if (skip != null) for (int p = 0; p < pieces && skipAt < 0; p++) if (holds(p, skip)) skipAt = p;
        divide();
    }

    int count() {
        return count;
    }

    /** 範囲 {@code k} の最初の箱の塊。 */
    BoxChunk source(int k) {
        return chunk(first(k));
    }

    /** 範囲 {@code k} の最初の子（前回の塊を引く鍵。{@link PriorFlow}）。 */
    BoxNode head(int k) {
        return source(k).get(from(first(k)));
    }

    int size(int k) {
        int n = 0;
        for (int i = first(k), end = end(k); i < end; i++) n += to(i) - from(i);
        return n;
    }

    /** 範囲 {@code k} の切れ端の番号 {@code [first, end)}（{@link #chunk}・{@link #from}・{@link #to}）。 */
    int first(int k) {
        return start == null ? k : start[k];
    }

    int end(int k) {
        return first(k + 1);
    }

    BoxChunk chunk(int piece) {
        return chunks == null ? kids.chunk(piece) : chunks[piece];
    }

    int from(int piece) {
        return from == null ? 0 : from[piece];
    }

    int to(int piece) {
        return to == null ? kids.chunk(piece).size() : to[piece];
    }

    /** 切れ端を配列に写す（切れ端の範囲を写すか比べる前）。 */
    private void pack() {
        if (chunks != null) return;
        BoxChunk[] all = new BoxChunk[pieces];
        to = new int[pieces];
        for (int p = 0; p < pieces; p++) to[p] = (all[p] = kids.chunk(p)).size();
        from = new int[pieces];
        chunks = all;
    }

    /** 範囲 {@code k} の写し（{@link FlowEntry#span}。箱の塊 1 つの全部なら null）。 */
    Span span(int k) {
        int a = first(k), b = end(k);
        if (whole(a, b)) return null;
        pack();
        return new Span(Arrays.copyOfRange(chunks, a, b), Arrays.copyOfRange(from, a, b), Arrays.copyOfRange(to, a, b), outerOf(a, b), skipped(a, b));
    }

    /** 範囲 {@code k} が {@code s}（{@link #span} の写し）と同じ箱の塊の同じ範囲か。 */
    boolean same(int k, Span s) {
        int a = first(k), b = end(k);
        boolean whole = whole(a, b);
        if (s == null || whole) return s == null && whole;
        pack();
        return skipped(a, b) == s.skip && Arrays.equals(chunks, a, b, s.chunks, 0, s.chunks.length) && Arrays.equals(from, a, b, s.from, 0, s.from.length)
                && Arrays.equals(to, a, b, s.to, 0, s.to.length) && Arrays.equals(outerOf(a, b), s.outer);
    }

    private boolean whole(int a, int b) {
        return b - a == 1 && from(a) == 0 && to(a) == chunk(a).size() && (outer == null || outer[a].length == 0) && skipAt != a;
    }

    private boolean holds(int p, BoxNode n) {
        BoxChunk ch = chunk(p);
        for (int i = from(p), end = to(p); i < end; i++) if (ch.get(i) == n) return true;
        return false;
    }

    /** 切れ端 {@code [a, b)} の、流れに入らない子（無ければ null）。 */
    private BoxNode skipped(int a, int b) {
        return a <= skipAt && skipAt < b ? skip : null;
    }

    /** 切れ端 {@code [a, b)} の子を中に持つ箱が並ぶ塊（深さの違う切れ端をつないだ範囲は、同じ塊を 1 度だけ数えて合わせる）。 */
    private BoxChunk[] outerOf(int a, int b) {
        if (outer == null) return NONE;
        BoxChunk[] all = outer[a];
        for (int p = a + 1; p < b; p++) {
            if (outer[p] == outer[p - 1]) continue;
            for (BoxChunk c : outer[p]) {
                boolean in = false;
                for (BoxChunk h : all) in |= h == c;
                if (in) continue;
                all = Arrays.copyOf(all, all.length + 1);
                all[all.length - 1] = c;
            }
        }
        return all;
    }

    /** 塊にまとめた子の範囲と、その中の流れに入らない子（箱の塊は同一性で比べる）。 */
    record Span(BoxChunk[] chunks, int[] from, int[] to, BoxChunk[] outer, BoxNode skip) {
        int sources() {
            return chunks.length;
        }

        BoxChunk source(int i) {
            return chunks[i];
        }

        /** 範囲の子を文書の順に訪ねる。 */
        void forEach(java.util.function.Consumer<BoxNode> v) {
            for (int p = 0; p < chunks.length; p++) for (int i = from[p]; i < to[p]; i++) v.accept(chunks[p].get(i));
        }

        /** 範囲の最初の子。 */
        BoxNode head() {
            return chunks[0].get(from[0]);
        }
    }

    /** 箱の塊を切れ端にする（中身の長い {@code display: contents} の箱の前後で切り、中身は中身の塊ごと）。 */
    private void walk(BoxChildren kids, BoxChunk[] around) {
        for (int c = 0, n = kids.chunkCount(); c < n; c++) {
            BoxChunk ch = kids.chunk(c);
            int at = 0;
            if (ch.hasLongContents()) {
                for (int i = 0, m = ch.size(); i < m; i++) {
                    BoxNode b = ch.get(i);
                    if (b.kind != BoxKind.CONTENTS || b.flow.chunkCount() < 2 && !b.flow.hasLongContents()) continue;
                    piece(ch, at, i, around);
                    BoxChunk[] in = Arrays.copyOf(around, around.length + 1);
                    in[around.length] = ch;
                    walk(b.flow, in);
                    at = i + 1;
                }
            }
            piece(ch, at, ch.size(), around);
        }
    }

    private void piece(BoxChunk ch, int a, int b, BoxChunk[] around) {
        if (a == b) return;
        if (pieces == chunks.length) {
            chunks = Arrays.copyOf(chunks, pieces * 2);
            from = Arrays.copyOf(from, pieces * 2);
            to = Arrays.copyOf(to, pieces * 2);
        }
        if (around.length > 0 || outer != null) {
            if (outer == null) Arrays.fill(outer = new BoxChunk[chunks.length][], 0, pieces, NONE);
            else if (outer.length < chunks.length) outer = Arrays.copyOf(outer, chunks.length);
            outer[pieces] = around;
        }
        chunks[pieces] = ch;
        from[pieces] = a;
        to[pieces++] = b;
    }

    /** 切れ端を範囲にまとめる: 前の切れ端の後ろに残る連なりが、次の切れ端の頭へ続く所だけつなぐ。 */
    private void divide() {
        int run = CLOSED;
        for (int p = 0; p < pieces; p++) {
            boolean joined = run == ENDED ? leadFrom(p) == OOF : run == INLINE ? lead(chunk(p), from(p), to(p)) != BLOCK
                    : run != CLOSED && (next(p) == ITEM || run == ITEMS && next(p) == FLOAT);
            if (!joined) {
                if (start != null) start[count] = p;
                count++;
                run = CLOSED;
            } else if (start == null) { // ここまでの範囲は切れ端 1 つずつ
                start = new int[pieces + 1];
                for (int k = 0; k < count; k++) start[k] = k;
            }
            // 流れの外の箱だけの切れ端は、元の水準の違いが効く（float が続くか、行の中身の後ろの）ときだけ中を見る
            run = bare(chunk(p)) && run != ENDED && behind != Behind.INLINE && next(p + 1) != FLOAT ? Math.max(run, OUT_OF_FLOW) : trail(chunk(p), from(p), to(p), run);
        }
        if (start != null) start[count] = pieces;
    }

    /** 切れ端 {@code p} から後ろの、流れの外の箱を除いて最初の中身。 */
    private int next(int p) {
        if (p == pieces) return EMPTY;
        if (next == null) {
            next = new byte[pieces + 1];
            for (int i = pieces - 1; i > 0; i--) next[i] = (byte) (bare(chunk(i)) ? next[i + 1] : ahead(chunk(i), from(i), to(i), next[i + 1]));
        }
        return next[p];
    }

    private boolean absent(BoxNode b) {
        return b.kind == BoxKind.NONE || b == skip;
    }

    /** 塊の中身が流れの外の箱（と空白・箱を作らない子）だけか。 */
    private static boolean bare(BoxChunk ch) {
        return !ch.hasInFlowBlock() && !ch.hasInline() && !ch.hasFloat();
    }

    /** 切れ端 {@code p} から後ろの最初の中身。 */
    private int leadFrom(int p) {
        int in = EMPTY;
        for (; p < pieces && in == EMPTY; p++) in = lead(chunk(p), from(p), to(p));
        return in;
    }

    /** {@code [a, b)} の最初の中身（畳まれる空白は飛ばす）。 */
    private int lead(BoxChunk ch, int a, int b) {
        for (int i = a; i < b; i++) {
            BoxNode n = ch.get(i);
            int in = EMPTY;
            if (n.kind == BoxKind.CONTENTS && !absent(n)) {
                for (int c = 0, m = n.flow.chunkCount(); c < m && in == EMPTY; c++) in = lead(n.flow.chunk(c), 0, n.flow.chunk(c).size());
            } else {
                in = !absent(n) && n.outOfFlowPositioned() ? OOF : one(n);
            }
            if (in != EMPTY) return in;
        }
        return EMPTY;
    }

    /** {@code [a, b)} の、流れの外の箱を除いて最初の中身（{@code next} は後ろの切れ端の分）。float は、後ろに連なりの項目が続かなければ {@link #BLOCK}。 */
    private int ahead(BoxChunk ch, int a, int b, int next) {
        for (int i = b - 1; i >= a; i--) { // 後ろから（中身の無い子は後ろの分をそのまま渡す）
            BoxNode n = ch.get(i);
            if (n.kind == BoxKind.CONTENTS && !absent(n)) {
                for (int c = n.flow.chunkCount() - 1; c >= 0; c--) next = ahead(n.flow.chunk(c), 0, n.flow.chunk(c).size(), next);
                continue;
            }
            int in = one(n);
            if (in == FLOAT) next = next == ITEM || next == FLOAT ? FLOAT : BLOCK;
            else if (in != EMPTY) next = in;
        }
        return next;
    }

    /** {@code display: contents} でない子の中身の種類（流れの外の箱は {@link #EMPTY}）。 */
    private int one(BoxNode n) {
        if (absent(n) || n.outOfFlowPositioned() || n.collapsibleWhitespace()) return EMPTY;
        return !n.kind.blockLevel() ? ITEM : Floats.is(n) ? FLOAT : BLOCK;
    }

    /** {@code [a, b)} の後ろに残る連なり（{@code run} は前から続く連なり）。最後の流れの中のブロックより後ろだけを見る。 */
    private int trail(BoxChunk ch, int a, int b, int run) {
        int i = b;
        while (i > a && !closes(ch.get(i - 1))) i--;
        if (i > a) run = after(ch.get(i - 1), CLOSED);
        for (; i < b; i++) run = after(ch.get(i), run);
        return run;
    }

    /** 後ろに残る連なりが前の連なりに依らない子か（流れの中のブロックを含むか、ブロックで終わるインライン）。 */
    private boolean closes(BoxNode n) {
        return !absent(n) && (n.kind == BoxKind.CONTENTS ? n.flow.hasInFlowBlock() : InlineItems.splits(n) || ends(n));
    }

    private boolean ends(BoxNode n) {
        return InlineItems.endsWithBlock(n, owner.style, cw, s);
    }

    /** 連なり {@code run} の後に子 {@code n} を並べた後の連なり。 */
    private int after(BoxNode n, int run) {
        if (absent(n)) return run;
        if (n.kind == BoxKind.CONTENTS) {
            for (int c = 0, m = n.flow.chunkCount(); c < m; c++) run = trail(n.flow.chunk(c), 0, n.flow.chunk(c).size(), run);
            return run;
        }
        if (n.outOfFlowPositioned()) {
            if (run == ENDED) return INLINE;
            return Math.max(run, !InlineItems.originallyInline(n) || behind == Behind.BLOCK ? OUT_OF_FLOW : behind == Behind.START ? ITEMS : INLINE);
        }
        if (Floats.is(n)) return run >= ITEMS ? run : CLOSED; // 行に入る中身の後ろの float は行の中
        if (n.kind.blockLevel()) {
            behind = Behind.BLOCK;
            return CLOSED;
        }
        if (n.collapsibleWhitespace()) return run;
        behind = Behind.INLINE;
        return ends(n) ? ENDED : INLINE;
    }
}
