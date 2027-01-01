package io.github.bulixengine.whole_page.text_composition;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 変換の約束（{@code Composition}）の、エンジンに依らない写し（BX-393）。文字を 1 字ずつ実体（{@link Cell}）として並べ、誰が入れたかを実体で追う。エンジンの印も DOM の範囲も
 * 使わず、文字列の比較もしない（頁が値を元に戻したかだけは、値そのものが同じかで見る）。
 *
 * <p>利用者の入力 1 つは、送られるはずのイベントと、その間に起きる変更の列（{@link #todo}）。試験は、実際に届いたイベントで列を進め、受け手の中で頁の変更を挟む。</p>
 */
final class CompositionModel {
    /** 文字 1 つ（コードポイント）。{@code s} が空なら、位置だけを表す印。 */
    static final class Cell {
        final String s;

        Cell(String s) {
            this.s = s;
        }
    }

    /** 欄か（未確定の文字は値に入らない）。 */
    private final boolean field;
    private List<Cell> cells;
    /** 選択（文字の数。UTF-16）。頁の変更の後は、実際の選択を写す（{@link #sync}）。 */
    int anchor, focus;
    /** 頁の組み直しで、キャレットが文字の節から外れているか。 */
    private boolean strayed, redrawn;

    /** 変換の途中か（IME の側）と、対象がまだ受けているか。 */
    private boolean converting, alive;
    String text = "";
    /** 入れた文字（編集の根）か、置き換える所（欄。値の中の文字か、位置の印）。 */
    private List<Cell> own = List.of();
    /** 始めに選んでいた文字か、位置の印（編集の根）。頁が節を組み直したら、同じ中身の同じ所を選び直しているときだけ（{@code reselect}）。 */
    private List<Cell> start = List.of();
    private boolean reselect;
    private int startFrom, startTo;
    /** 始めの位置が、文字の節の中でなく編集の根の子の間だったか（中身を丸ごと替えると、消えずに先頭へ寄る）。 */
    private boolean loose;
    /** 欄: 置き換える所を最後に知った時の値。 */
    private List<Cell> known;
    /** 編集の根: 最後に文字を入れた時の全体。 */
    private String written = "";

    final Deque<Object> todo = new ArrayDeque<>();
    /** 破れた約束。 */
    final List<String> wrong = new ArrayList<>();

    CompositionModel(boolean field, String value, int from, int to) {
        this.field = field;
        this.cells = cells(value);
        this.anchor = from;
        this.focus = to;
    }

    static List<Cell> cells(String s) {
        return s.codePoints().mapToObj(c -> new Cell(Character.toString(c))).collect(Collectors.toCollection(ArrayList::new));
    }

    private static String string(List<Cell> cells) {
        return cells.stream().map(c -> c.s).collect(Collectors.joining());
    }

    String value() {
        return string(cells);
    }

    boolean composing() {
        return converting && alive && !text.isEmpty() && (field || mine());
    }

    /** 持ち主の {@code [a, b)} の中の {@code [from, to)} を同じ文字に書き直したのが、何も変えないか: 持ち主の全体か、その中の変換の文字（置き換える所）の続きのどれより広い。 */
    boolean wider(int from, int to, int a, int b) {
        if (from == a && to == b) return true;
        List<Cell> mine = !field && text.isEmpty() ? start : own;
        boolean any = false;
        for (int i = 0, n = cells.size(), x = 0; i < n; ) {
            int y = x;
            boolean run = false;
            for (; i < n && (mine.contains(cells.get(i)) || run && cells.get(i).s.isEmpty()); i++, run = true) y += cells.get(i).s.length();
            if (run && y >= a && x <= b && (x < y ? from < y && x < to : from <= x && x <= to)) {
                x = Math.max(x, a);
                if (x < from || Math.min(y, b) > to || x == from && Math.min(y, b) == to) return false;
                any = true;
            }
            x = y;
            if (!run) x += cells.get(i++).s.length();
        }
        return any;
    }

    // ---- 位置 ----

    /** 文字の数 {@code at} の所の、並びの番号。同じ所に印があれば、その {@code after} なら後ろ、でなければ前。 */
    private int index(int at, boolean after) {
        int i = 0, n = 0;
        while (i < cells.size() && n < at) n += cells.get(i++).s.length();
        if (n != at) throw new IllegalStateException("文字の途中: " + at + " / " + value());
        while (after && i < cells.size() && cells.get(i).s.isEmpty()) i++;
        return i;
    }

    private int offset(Cell c) {
        return string(cells.subList(0, cells.indexOf(c))).length();
    }

    /** 編集の根の、未確定の文字がそのまま残っているか。 */
    private boolean mine() {
        return !text.isEmpty() && whole(own) && string(own).length() == text.length();
    }

    /** {@code part} が、間に何も挟まずに全て残っているか。 */
    private boolean whole(List<Cell> part) {
        if (part.isEmpty()) return false;
        int i = cells.indexOf(part.getFirst());
        if (i < 0) return false;
        for (Cell c : part) {
            while (i < cells.size() && cells.get(i) != c && cells.get(i).s.isEmpty()) i++;
            if (i >= cells.size() || cells.get(i++) != c) return false;
        }
        return true;
    }

    private int lo() {
        return Math.min(anchor, focus);
    }

    private int hi() {
        return Math.max(anchor, focus);
    }

    /** 並びの {@code [i, j)} の文字を {@code in} に替える（ほかの印は残す）。 */
    private void splice(int i, int j, List<Cell> in) {
        List<Cell> kept = cells.subList(i, j).stream().filter(c -> c.s.isEmpty()).toList();
        cells.subList(i, j).clear();
        cells.addAll(i, in);
        cells.addAll(i, kept);
    }

    // ---- 頁の変更 ----

    /** 位置 {@code from}〜{@code to} を {@code s} に替える（同じ位置なら足す）。中にあった位置の印は消える。{@code quiet} は、同じ文字の書き直しで、何も変わらないもの。 */
    void replace(int from, int to, String s, boolean quiet) {
        if (field && known != cells) known = null; // 値を丸ごと替えた後: もう付いて行けない
        if (!field && whole(start)) shiftStart(from, to);
        if (quiet) return;
        if (from == to) {
            cells.addAll(index(from, true), cells(s));
            return;
        }
        int i = index(from, true), j = index(to, false);
        cells.subList(i, j).clear();
        cells.addAll(i, cells(s));
    }

    /** 編集の根の、始めの位置（印）は DOM の範囲の端と同じに動く: 書き直された所の中なら、その始めへ寄る。 */
    private void shiftStart(int from, int to) {
        int a = offset(start.getFirst());
        if (a != end(start) || a <= from || a > to) return;
        cells.remove(start.getFirst());
        cells.add(index(from, false), start.getFirst());
    }

    /** 中身の全体を {@code s} にする。 */
    void set(String s) {
        if (field) {
            if (s.equals(value())) return;
            cells = known != null && s.equals(string(known)) ? known : new ArrayList<>(cells(s));
            return;
        }
        boolean mine = mine(), kept = loose && whole(start);
        if (s.equals(value()) && (!mine || s.equals(written))) { // 節を組み直しただけ
            redrawn |= mine;
            reselect = !loose;
        } else {
            cells = cells(s);
        }
        if (kept) {
            cells.removeAll(start);
            cells.addAll(0, start);
        }
    }

    /**
     * 編集の根の、隣り合う文字の節 {@code [x, y)} と {@code [y, z)} を、前の節へまとめた。後ろの節の文字は頁が書き直したことになるが、全体が変わらず、変換の文字だけを
     * 書いたのでもなければ、組み直しただけ。
     */
    void merge(int x, int y, int z) {
        if (y == z) return;
        List<Cell> moved = List.copyOf(cells.subList(index(y, true), index(z, false))), all = cells.subList(index(x, true), index(z, false));
        if (moved.stream().noneMatch(own::contains) || !whole(own)) return;
        boolean only = own.containsAll(all.stream().filter(c -> !c.s.isEmpty()).toList()) && all.size() < value().codePointCount(0, value().length());
        if (value().equals(written) && !only) redrawn = true;
        else replace(y, z, string(moved), false);
    }

    /** 編集の根の節を、中身を変えずに組み直した。 */
    void redraw() {
        set(value());
    }

    /** 実際の選択を写す。 */
    void sync(int anchor, int focus, boolean strayed) {
        this.anchor = anchor;
        this.focus = focus;
        this.strayed = strayed;
    }

    /** 対象を外して戻した。 */
    void removed() {
        alive = false;
    }

    // ---- 利用者の入力 ----

    /** 届いたイベント。 */
    void event(String event) {
        for (Object next = todo.poll(); next != null; next = todo.poll()) {
            if (next instanceof Runnable r) {
                r.run();
                continue;
            }
            if (!next.equals(event)) wrong.add(event + " の所で " + next + " のはず");
            return;
        }
        wrong.add("余分な " + event);
    }

    /** 入力 1 つが済んだ。 */
    void finish() {
        for (Object next = todo.poll(); next != null; next = todo.poll()) {
            if (next instanceof Runnable r) r.run();
            else wrong.add("来ない " + next);
        }
    }

    /** 次にすることを、先頭へ足す。 */
    private void next(Object... steps) {
        for (int i = steps.length - 1; i >= 0; i--) todo.addFirst(steps[i]);
    }

    void start() {
        Runnable begin = () -> {
            begin();
            next("compositionstart()");
        };
        next((Runnable) this::leave, begin);
    }

    private void begin() {
        converting = alive = true;
        anchor();
    }

    /** 今の選択を、最初の文字の入る所にする。 */
    private void anchor() {
        text = "";
        own = List.of();
        if (lo() == hi()) {
            start = List.of(new Cell(""));
            cells.addAll(index(lo(), false), start);
            loose = strayed;
        } else {
            loose = false;
            start = List.copyOf(cells.subList(index(lo(), true), index(hi(), false)).stream().filter(c -> !c.s.isEmpty()).toList());
        }
        reselect = false;
        startFrom = lo();
        startTo = hi();
        known = cells;
        if (field) own = start;
        written = value();
    }

    void update(String s, int cursor) {
        if (!converting) {
            begin();
        } else if (!alive) {
            return;
        }
        if (!field) {
            write(s, cursor, false);
            return;
        }
        boolean fresh = text.isEmpty();
        next((Runnable) () -> text = s, "compositionupdate(" + s + ")", (Runnable) () -> {
            if (alive && !s.isEmpty()) aim(fresh);
        });
    }

    /** 欄: 文字の入る所を決める。 */
    private void aim(boolean fresh) {
        if (whole(own) && known == cells && (!fresh || lo() <= offset(own.getFirst()) && end(own) <= hi())) return;
        own = List.of(new Cell(""));
        cells.addAll(index(focus, false), own);
        known = cells;
    }

    private int end(List<Cell> part) {
        return offset(part.getLast()) + part.getLast().s.length();
    }

    /** 編集の根の、未確定の文字の置き換え。 */
    private void write(String s, int cursor, boolean ending) {
        next("compositionupdate(" + s + ")", (Runnable) () -> {
            if (!ending && !alive || !writes(s)) return;
            next("beforeinput", (Runnable) () -> {
                if (!ending && !alive || !writes(s)) return;
                put(s, cursor);
                next("input");
            });
        });
    }

    private boolean writes(String s) {
        return !s.isEmpty() || mine();
    }

    /** 始めに選んでいた物が、今の選択の中にそのままあるか。 */
    private boolean starts() {
        return whole(start) && (reselect ? lo() == startFrom && hi() == startTo && value().equals(written) : lo() <= offset(start.getFirst()) && end(start) <= hi());
    }

    private void put(String s, int cursor) {
        List<Cell> in = cells(s);
        boolean mine = mine(), first = !mine && text.isEmpty() && starts();
        int i, at;
        if (mine || first) {
            List<Cell> out = mine ? own : start;
            at = offset(out.getFirst());
            boolean caret = lo() == hi() && (lo() >= at && lo() <= end(out) || redrawn && strayed);
            int a = anchor, f = focus, n = string(out).length();
            i = cells.indexOf(out.getFirst());
            splice(i, cells.indexOf(out.getLast()) + 1, in);
            if (s.isEmpty() && !caret) {
                anchor = a <= at ? a : a <= at + n ? at : a - n;
                focus = f <= at ? f : f <= at + n ? at : f - n;
            } else {
                anchor = focus = at + cursor;
            }
        } else {
            at = focus;
            cells.addAll(index(at, false), in);
            anchor = focus = at + cursor;
        }
        strayed = redrawn = false;
        text = s;
        own = in;
        written = value();
        if (s.isEmpty()) emptied(at);
    }

    /** 編集の根の未確定の文字が無くなった: 次の文字は、あった所から。 */
    private void emptied(int at) {
        text = "";
        start = List.of(new Cell(""));
        cells.addAll(index(at, false), start);
        loose = value().isEmpty();
        reselect = false;
        startFrom = startTo = at;
    }

    /** 確定（空なら取り消し）。 */
    void end(String s) {
        if (!converting) {
            if (s.isEmpty()) return;
            begin();
        }
        converting = false;
        if (!alive) return;
        if (!field) {
            alive = false; // 受け手が離れても外しても、2 度は終わらず、書ける間は最後まで行う
            if (!s.isEmpty() || !text.isEmpty()) write(s, s.length(), true);
            todo.addLast("compositionend(" + s + ")");
            todo.addLast((Runnable) this::over);
            return;
        }
        int[] sel = {0, 0};
        boolean fresh = text.isEmpty();
        next((Runnable) () -> {
            sel[0] = anchor;
            sel[1] = focus;
            alive = false;
        }, "compositionend(" + s + ")", (Runnable) () -> {
            if (!s.isEmpty()) commit(s, fresh, sel);
        });
    }

    private void over() {
        alive = false;
        text = "";
    }

    /** 欄: 確定した文字を値へ入れる（{@code sel} は、頁へ知らせる前の選択。null なら、離れるときの確定）。 */
    private void commit(String s, boolean fresh, int[] sel) {
        if (sel != null) aim(fresh);
        else if (!whole(own) || known != cells) return;
        next("beforeinput", (Runnable) () -> {
            if (sel != null) aim(fresh);
            else if (!whole(own) || known != cells) return;
            String was = value();
            int from = offset(own.getFirst()), to = end(own), after = from + s.length(), d = after - to, i = cells.indexOf(own.getFirst());
            splice(i, cells.indexOf(own.getLast()) + 1, cells(s));
            boolean follows = sel != null ? anchor == sel[0] && focus == sel[1] : lo() == from && hi() == to;
            if (follows) {
                anchor = focus = after;
            } else {
                boolean forward = anchor <= focus, caret = anchor == focus;
                int l = lo(), h = hi();
                int a = l >= to ? l + d : l <= from ? l : after, b = caret ? a : h <= from ? h : h >= to ? h + d : after;
                anchor = forward ? a : b;
                focus = forward ? b : a;
            }
            over();
            if (!was.equals(value())) next("input");
        });
    }

    /** 対象を離れる。 */
    void leave() {
        if (!alive) return;
        boolean mine = field ? !text.isEmpty() && whole(own) && known == cells : mine();
        String left = mine ? text : "";
        alive = false;
        next("compositionend(" + left + ")", (Runnable) () -> {
            if (field && mine) commit(left, false, null);
            else over();
        });
    }

    /** 文字を打つ（変換の途中でも、変換とは別の編集）。 */
    void type(String s) {
        next(s.codePoints().mapToObj(c -> (Runnable) () -> edit(Character.toString(c))).toArray());
    }

    /** 今の選択を {@code s} に替える（空なら、選択か、キャレットの前の 1 字を消す）。 */
    void edit(String s) {
        next("beforeinput", (Runnable) () -> {
            int from = lo(), to = hi();
            if (s.isEmpty() && !canErase()) {
                if (converting && alive && text.isEmpty()) anchor(); // 何も消えなくても、利用者はそこで編集した
                return;
            }
            String was = value();
            if (s.isEmpty() && from == to) {
                int i = index(from, false) - 1;
                while (i >= 0 && cells.get(i).s.isEmpty()) i--;
                from -= cells.get(i).s.length();
            }
            List<Cell> had = List.copyOf(cells);
            replace(from, to, s, false);
            anchor = focus = from + s.length();
            strayed = value().isEmpty();
            if (converting && alive) {
                if (text.isEmpty()) anchor();
                else resume(had, from);
            }
            if (!was.equals(value())) next("input"); // 選んでいた文字と同じ文字なら、何も変わらない
        });
    }

    /** 利用者のほかの編集（{@code at} から）の後: 欄で入る所の文字を全部替えていれば、その前。編集の根で未確定の文字を消していれば、残りが未確定の文字。 */
    private void resume(List<Cell> had, int at) {
        own = own.stream().filter(c -> !had.contains(c) || cells.contains(c)).toList();
        if (field) {
            if (own.isEmpty() && known == cells) {
                own = List.of(new Cell(""));
                cells.addAll(index(at, false), own);
            }
            aim(false);
            return;
        }
        if (own.isEmpty()) emptied(focus);
        else if (whole(own)) text = string(own);
        else return;
        written = value();
    }

    boolean canErase() {
        return lo() < hi() || lo() > 0;
    }
}
