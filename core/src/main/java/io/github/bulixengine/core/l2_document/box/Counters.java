package io.github.bulixengine.core.l2_document.box;

import io.github.bulixengine.core.l2_document.box.value.CounterReads;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.value.NumericValues;
import io.github.bulixengine.core.l2_document.css.style.Style;
import io.github.bulixengine.core.l2_document.dom.node.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.value.NodeType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CSS のカウンタの実体の積み上げ（Engine v3 BX-181。旧 {@code BoxTreeBuilder.Counters} のアルゴリズムの移植）。
 * {@link BoxTreeCompiler} が文書順に辿りながら、要素ごとに {@code counter-reset} → {@code counter-increment} → {@code counter-set}
 * を当てる（CSS Lists 3 の順）。同名の実体は後から作られたもの（内側）が見え、{@code counters()} は外側から全部を読む。
 * {@code counter-reset} の有効範囲は要素自身・子孫・後続の兄弟とその子孫なので、親の子を数え終えたら {@link #release} で閉じる。
 *
 * <p>実体を作るとき（{@code counter-reset}・範囲に無い名前の増減と設定）、いちばん内側の同名の実体を作ったのが自分か前の兄弟
 * （{@link #mark} から後に積んだ実体。親の {@code ::before} を含む）なら、入れ子にせずその実体を置き換える（CSS Lists 3 §4.4.1 の
 * instantiate a counter）。同じ宣言に同じ名前が並ぶと、{@code counter-increment} は全部を足し、{@code counter-reset}・
 * {@code counter-set} は最後の 1 つだけを当てる（§4.1〜§4.3）。値は int の範囲に収め、増やすと範囲を超える増減は当てない（Blink と同じ）。
 * {@code display: contents} の要素は呼び手が当てず、範囲も閉じない（子は親の子の並びの兄弟として数える）。BX-345 ⑧。</p>
 *
 * <p>1 回のコンパイルの間だけ使う作業域（コンパイラの実例に閉じる）。カウンタを使う文書（{@link #counted}）は、全体を組むときに文書順に積み上げる
 * （{@link #counting}）。変わった所だけを組むときは部分木を飛ばすので積み上げず、生成内容は前回に読んだ番号のまま組む（{@link #following}。番号を
 * 動かし得る変化は {@link #moved} に覚え、組み終えた木の上で {@link CounterPass} が積み上げて直す。BX-412）。カウンタを使わない文書では、生成内容が
 * 番号か引用符の深さを読んだことだけを覚える（{@link #asked}）。読まれたら、コンパイラが数えて組み直す（不具合 49。以前は 0 を番号の代わりにした）。</p>
 */
final class Counters {
    /** リスト項目が暗黙に数えるカウンタ（CSS Lists 3）。 */
    static final String LIST_ITEM = "list-item";

    private final List<String> names = new ArrayList<>();
    private final List<Integer> values = new ArrayList<>();
    /** 逆順に数える {@code list-item}（{@code <ol reversed>}）の実体の位置。 */
    private final Set<Integer> reversed = new HashSet<>();
    /** 今の子の並びの最初の実体の位置（ここから後は前の兄弟と自分が作った実体）と、外側の並びのその位置の積み上げ。 */
    private int siblingsFrom;
    private int[] outerSiblingsFrom = new int[16];
    private int depth;
    /** 今いる {@code contain: style} の範囲の最初の実体の位置（これより外の実体は中から変えない）と、範囲ごとの {外側の値・入ったときの引用符の深さ・子の並びの深さ}。 */
    private int containedFrom;
    private final List<int[]> outerContained = new ArrayList<>();

    /** 引用符の入れ子の深さ（文書順に積み上がる。カウンタの範囲とは別で、子を抜けても戻さない）。 */
    private int quoteDepth;
    private boolean counting, following, asked, moved, hidden;
    /** 評価している生成内容 1 つの、前回に読んだ値と、今読んだ値（{@link #enter} から {@link #leave} まで）。 */
    private CounterReads before;
    private String content;
    private final List<CounterReads.Read> read = new ArrayList<>();
    private int depthIn, depthOut;

    /** 1 回の組み立てを始める。{@code counted} はカウンタを使う文書か、{@code whole} は全体を文書順に辿るか（辿るときだけ積み上げる）。 */
    void begin(boolean counted, boolean whole) {
        counting = counted && whole;
        following = counted && !whole;
        asked = moved = hidden = false;
        quoteDepth = 0;
        names.clear();
        values.clear();
        reversed.clear();
        siblingsFrom = 0;
        depth = 0;
        containedFrom = 0;
        outerContained.clear();
    }

    /**
     * 要素の子の並びに入る（戻り値を {@link #release} に渡す）。{@code contained} は要素が {@code contain: style} を持つか: 中の増減は外の
     * 実体を変えずに中で新しい実体を作り、引用符の深さは抜けるときに戻す（CSS Containment 3 §4.4。BX-345 ㉑。読むだけなら外の値も見える）。
     */
    int mark(boolean contained) {
        if (depth == outerSiblingsFrom.length) outerSiblingsFrom = Arrays.copyOf(outerSiblingsFrom, depth * 2);
        outerSiblingsFrom[depth++] = siblingsFrom;
        siblingsFrom = names.size();
        if (contained) {
            outerContained.add(new int[]{containedFrom, quoteDepth, depth});
            containedFrom = siblingsFrom;
        }
        return siblingsFrom;
    }

    /** 子の並びを抜ける: 子と子孫が作った実体を閉じる。 */
    void release(int mark) {
        while (names.size() > mark) {
            names.removeLast();
            values.removeLast();
            reversed.remove(names.size());
        }
        if (!outerContained.isEmpty() && outerContained.getLast()[2] == depth) {
            int[] outer = outerContained.removeLast();
            containedFrom = outer[0];
            quoteDepth = outer[1];
        }
        siblingsFrom = outerSiblingsFrom[--depth];
    }

    /** この組み立てで文書順に積み上げているか（いなければ値は使えない）。 */
    boolean counting() { return counting; }

    /** 前回に読んだ番号のまま組んでいるか（カウンタを使う文書の、変わった所だけの組み立て）。 */
    boolean following() { return following; }

    /** カウンタを使う文書か（番号は兄弟の並びでなく、文書順に数える）。 */
    boolean counted() { return counting || following; }

    /** 番号が動いたかもしれない（{@link #following} の間に、前回の値の無い番号を読んだ・後ろの番号に効く宣言が変わった）。 */
    boolean moved() { return moved; }

    void move() { moved = true; }

    /** 番号か引用符の深さを読んで、箱を作らなかった生成内容（中身の空のマーカー）があるか。箱の木の上では数え直せない。 */
    boolean hidden() { return hidden; }

    void hide() { hidden = true; }

    /** 生成内容が、番号か引用符の深さを読んだか（積み上げていなければ、読んだ値は正しくない）。 */
    boolean asked() { return asked; }

    /** 生成内容が、文書順に積み上がる値を読む（{@link #asked}）。 */
    Counters ask() {
        asked = true;
        return this;
    }

    int value(String name) {
        int i = names.lastIndexOf(name);
        return i < 0 ? 0 : values.get(i);
    }

    /** 項目の番号: 積み上げた値。積み上げていなければ前回のマーカー {@code prev} の番号（無ければ 1）で、後で数え直す。 */
    int item(BoxNode prev) {
        return counting ? value(LIST_ITEM) : prev != null && prev.ordinal() != MarkerBoxes.NO_ORDINAL ? prev.ordinal() : 1;
    }

    /** 生成内容 1 つ（値は {@code content}）の評価に入る。{@code prev} は同じ生成内容が前回に読んだ値（無ければ null）。 */
    void enter(String content, CounterReads prev) {
        this.content = content;
        before = prev;
        read.clear();
        depthIn = depthOut = CounterReads.NO_DEPTH;
    }

    /** 生成内容 1 つの評価を終える: 読んだ値（前回と同じなら前回の参照。何も読まない・カウンタを使わない文書なら null）。 */
    CounterReads leave() {
        if (!counted() || read.isEmpty() && depthIn == CounterReads.NO_DEPTH) return null;
        CounterReads now = new CounterReads(content, read.isEmpty() ? CounterReads.NONE : read.toArray(CounterReads.NONE), depthIn, depthOut);
        return CounterReads.same(before, now) ? before : now;
    }

    /** 生成内容が読むカウンタ {@code name} の値: 最も内側の 1 つ（無ければ 0）か、{@code all} なら外側からの全て（無ければ空）。 */
    int[] read(String name, boolean all) {
        asked = true;
        if (!counted()) return all ? new int[0] : new int[1];
        for (CounterReads.Read r : read) if (r.all() == all && r.name().equals(name)) return r.values();
        int[] now = counting ? current(name, all) : before != null ? before.values(name, all) : null;
        if (now == null) {
            moved = true;
            now = all ? new int[0] : new int[1];
        }
        read.add(new CounterReads.Read(name, all, now));
        return now;
    }

    private int[] current(String name, boolean all) {
        if (!all) return new int[]{value(name)};
        int n = 0;
        for (String s : names) if (s.equals(name)) n++;
        int[] out = new int[n];
        for (int i = 0, k = 0; k < n; i++) if (names.get(i).equals(name)) out[k++] = values.get(i);
        return out;
    }

    /** 生成内容が引用符の深さを読む（カウンタを使う文書だけ）。 */
    int enterQuotes() {
        if (following && (before == null || before.depth() == CounterReads.NO_DEPTH)) moved = true;
        depthIn = counting ? quoteDepth : moved ? 0 : before.depth();
        return depthIn;
    }

    /** 生成内容を出たときの引用符の深さ（文書順の次の生成内容が読む）。 */
    void leaveQuotes(int depth) {
        depthOut = depth;
        if (counting) quoteDepth = depth;
    }

    /** 生成内容が前回に読んだ値 {@code r} が今も同じなら、評価せずに通り過ぎる（引用符の深さだけを進める）。違えば false。 */
    boolean pass(CounterReads r) {
        if (r.depth() != CounterReads.NO_DEPTH && r.depth() != quoteDepth) return false;
        for (CounterReads.Read n : r.numbers()) {
            if (n.all() ? !Arrays.equals(n.values(), current(n.name(), true)) : n.values()[0] != value(n.name())) return false;
        }
        if (r.depth() != CounterReads.NO_DEPTH) quoteDepth = r.depthAfter();
        return true;
    }

    /** 属性 {@code name} が番号を決めるか（{@code li} の {@code value}・{@code ol} の {@code start} と {@code reversed}。{@link #apply} が読む）。 */
    static boolean numbering(String name) {
        return "value".equalsIgnoreCase(name) || "start".equalsIgnoreCase(name) || "reversed".equalsIgnoreCase(name);
    }

    /** 要素 {@code node}（疑似要素なら null。持ち主の属性は読まない）の宣言を当てる。{@code listItem} は {@code display: list-item} か。 */
    void apply(HtmlNode node, Style st, boolean listItem) {
        if (!counting || node != null && node.nodeType == NodeType.TEXT) return;
        String rs = st.rare.counterReset, inc = st.rare.counterIncrement, set = st.rare.counterSet;
        Integer value = listItem && node != null && node.hasAttribute("value") ? parseInt(node.getAttribute("value")) : null;
        if (none(rs) && none(inc) && none(set)) {
            if (!listItem) return;
            int i = innermost(LIST_ITEM);
            increment(LIST_ITEM, i >= 0 && reversed.contains(i) ? -1 : 1);
            if (value != null) set(LIST_ITEM, value);
            return;
        }
        Map<String, Integer> resets = parseList(rs, 0, false);
        boolean ol = node != null && node.is(io.github.bulixengine.core.l2_document.dom.element.ElementRole.ORDERED_LIST);
        if (resets.containsKey(LIST_ITEM) && ol && node.hasAttribute("start")) {
            Integer start = parseInt(node.getAttribute("start"));
            if (start != null) resets.put(LIST_ITEM, start - 1);
        }
        boolean rev = resets.containsKey(LIST_ITEM) && ol && node.hasAttribute("reversed");
        if (rev) {
            Integer start = node.hasAttribute("start") ? parseInt(node.getAttribute("start")) : null;
            resets.put(LIST_ITEM, clamp((start != null ? (long) start : listItemChildren(node)) + 1));
        }
        for (var r : resets.entrySet()) {
            int at = reset(r.getKey(), r.getValue());
            if (rev && r.getKey().equals(LIST_ITEM)) reversed.add(at);
        }
        Map<String, Integer> increments = parseList(inc, 1, true);
        if (listItem && !increments.containsKey(LIST_ITEM)) {
            int i = innermost(LIST_ITEM);
            increments.put(LIST_ITEM, i >= 0 && reversed.contains(i) ? -1 : 1);
        }
        increments.forEach(this::increment);
        Map<String, Integer> sets = parseList(set, 0, false);
        if (value != null && !sets.containsKey(LIST_ITEM)) sets.put(LIST_ITEM, value);
        sets.forEach(this::set);
    }

    /** 宣言 {@code list}（{@code counter-reset} ほか）が {@code list-item} に書いた値。書いていなければ null。 */
    static Integer listItem(String list, int dflt, boolean sum) {
        return LIST_ITEM.equals(list) ? Integer.valueOf(dflt) : none(list) ? null : parseList(list, dflt, sum).get(LIST_ITEM);
    }

    private static int listItemChildren(HtmlNode list) {
        int count = 0;
        for (HtmlNode c : list.children()) if (c.nodeType == NodeType.ELEMENT && "li".equalsIgnoreCase(c.tag)) count++;
        return count;
    }

    /** 実体を作る（自分か前の兄弟が作った同名の実体は置き換える）。実体の位置を返す。 */
    private int reset(String name, int value) {
        int i = innermost(name);
        if (i >= siblingsFrom) {
            values.set(i, value);
            reversed.remove(i);
            return i;
        }
        names.add(name);
        values.add(value);
        return names.size() - 1;
    }

    private void increment(String name, int by) {
        int i = innermost(name);
        if (i < 0) {
            reset(name, by);
            return;
        }
        long v = (long) values.get(i) + by;
        if (v == (int) v) values.set(i, (int) v); // 範囲を超える増減は当てない
    }

    private void set(String name, int value) {
        int i = innermost(name);
        if (i < 0) reset(name, value);
        else values.set(i, value);
    }

    /** 今の範囲から変えられる最も内側の実体の位置（無ければ -1）。 */
    private int innermost(String name) {
        int i = names.lastIndexOf(name);
        return i < containedFrom ? -1 : i;
    }

    private static boolean none(String v) {
        if (v == null) return true;
        String t = v.trim();
        return t.isEmpty() || t.equalsIgnoreCase("none");
    }

    /**
     * {@code "a 2 b"} → {@code {a=2, b=既定値}}。同じ名前が並べば {@code sum} なら足し（{@code counter-increment}）、そうでなければ
     * 最後の値にする（{@code counter-reset}・{@code counter-set}）。
     */
    private static Map<String, Integer> parseList(String value, int dflt, boolean sum) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (none(value)) return out;
        String pending = null;
        for (String token : tokens(value)) {
            Integer n = parseInt(token);
            if (n != null && pending != null) {
                put(out, pending, n, sum);
                pending = null;
            } else if (n == null) {
                if (pending != null) put(out, pending, dflt, sum);
                pending = token;
            }
        }
        if (pending != null) put(out, pending, dflt, sum);
        return out;
    }

    /** 空白で分けた字句。整数の数式（{@code calc(1 + 2)}）は解いた整数の字句にする（不具合 50。以前は式の中の空白で割り、名前と読んだ）。 */
    private static String[] tokens(String value) {
        if (value.indexOf('(') < 0) return value.trim().split("\\s+");
        return CssSyntax.splitOnWhitespace(CssSyntax.parseComponentValues(value.trim())).stream().map(part -> {
            Long n = part.size() == 1 ? NumericValues.integerMath(part.getFirst()) : null;
            return n != null ? Long.toString(n) : CssSyntax.serialize(part);
        }).toArray(String[]::new);
    }

    private static void put(Map<String, Integer> out, String name, int value, boolean sum) {
        Integer had = sum ? out.get(name) : null;
        out.put(name, had == null ? value : clamp((long) had + value));
    }

    /** 整数（範囲を超えれば int の端に収める）。整数でなければ null。 */
    private static Integer parseInt(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (!t.matches("[+-]?\\d+")) return null;
        String digits = t.charAt(0) == '+' || t.charAt(0) == '-' ? t.substring(1) : t;
        if (digits.replaceFirst("^0+", "").length() > 10) return t.charAt(0) == '-' ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        return clamp(Long.parseLong(t.charAt(0) == '+' ? t.substring(1) : t));
    }

    private static int clamp(long v) {
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, v));
    }
}
