package io.github.bulixengine.core.box;

import io.github.bulixengine.core.css.CssSyntax;
import io.github.bulixengine.core.css.NumericValues;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CSS のカウンタの実体の積み上げ（Engine v3 M2b-1。旧 {@code BoxTreeBuilder.Counters} のアルゴリズムの移植）。
 * {@link BoxTreeCompiler} が文書順に辿りながら、要素ごとに {@code counter-reset} → {@code counter-increment} → {@code counter-set}
 * を当てる（CSS Lists 3 の順）。同名の実体は後から作られたもの（内側）が見え、{@code counters()} は外側から全部を読む。
 * {@code counter-reset} の有効範囲は要素自身・子孫・後続の兄弟とその子孫なので、親の子を数え終えたら {@link #release} で閉じる。
 *
 * <p>実体を作るとき（{@code counter-reset}・範囲に無い名前の増減と設定）、いちばん内側の同名の実体を作ったのが自分か前の兄弟
 * （{@link #mark} から後に積んだ実体。親の {@code ::before} を含む）なら、入れ子にせずその実体を置き換える（CSS Lists 3 §4.4.1 の
 * instantiate a counter）。同じ宣言に同じ名前が並ぶと、{@code counter-increment} は全部を足し、{@code counter-reset}・
 * {@code counter-set} は最後の 1 つだけを当てる（§4.1〜§4.3）。値は int の範囲に収め、増やすと範囲を超える増減は当てない（Blink と同じ）。
 * {@code display: contents} の要素は呼び手が当てず、範囲も閉じない（子は親の子の並びの兄弟として数える）。M8-16 ⑧。</p>
 *
 * <p>1 回のコンパイルの間だけ使う作業域（コンパイラの実例に閉じる）。カウンタを使う文書は全体を作り直すので、
 * 途中の部分木を飛ばして値が狂うことは無い。カウンタを使わない文書では積み上げず（{@link #counting}）、生成内容が番号か引用符の深さを読んだことだけを
 * 覚える（{@link #asked}）。読まれたら、コンパイラが数えて組み直す（不具合 49。以前は 0 を番号の代わりにした）。</p>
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
    int quoteDepth;
    private boolean counting, asked;

    /** 1 回の組み立てを始める。{@code counting} は文書順に積み上げるか（全体を組むときだけ）。 */
    void begin(boolean counting) {
        this.counting = counting;
        asked = false;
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
     * 実体を変えずに中で新しい実体を作り、引用符の深さは抜けるときに戻す（CSS Containment 3 §4.4。M8-16 ㉑。読むだけなら外の値も見える）。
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

    List<Integer> values(String name) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) if (names.get(i).equals(name)) out.add(values.get(i));
        return out;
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
        boolean ol = node != null && node.is(io.github.bulixengine.core.dom.element.ElementRole.ORDERED_LIST);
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
