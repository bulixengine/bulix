package io.github.bulixengine.core.l2_document.dom.node_tree;

import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 残る子の順だけが替わるときの、生きた範囲の直し（{@link TreeOps#arrange}。BX-386）: 順の保たれる子をできるだけ多く「動かない子」に選び、ほかを動いた子と
 * して、境界を DOM 標準の move と同じに扱う（動いた子の中の境界は、親の並びへ出る）。
 *
 * <ul>
 *   <li>動かない子の中の境界は変えない。文書の選択の両端のある子は動かない側に選ぶ（両端が入れ替わるなら、動かす側の端の子）ので、並べ替えた行の
 *       中のキャレットは残る。</li>
 *   <li>親の並びへ出た始まりは次の動かない子のすぐ前、終わりは前の動かない子のすぐ後ろに置く。範囲が覆うのは、前から覆っていた子と、その間へ入った子だけに
 *       なる。</li>
 * </ul>
 *
 * <p>位置はどれも、残る子だけの並び（外れる子を除いた後・加わる子を入れる前）で数える。境界を持つ範囲が無ければ、何も数えない。</p>
 */
final class ChildMoves {
    private final HtmlNode parent;
    /** 順の替わり得る子の並びの、始まりと数（前後の子は動かない）。 */
    private final int from, count;
    /** 前の並びの {@code i} 番目の子の、新しい並びの位置（どちらも {@link #from} から数える）。 */
    private final int[] to;
    /** 子 {@code c} の前の位置は {@code place[c.siblingIndex - from]}（外れる子は負）。 */
    private final int[] place;
    private boolean[] still;

    private ChildMoves(HtmlNode parent, List<HtmlNode> now, int from, int end, List<HtmlNode> next, int nextEnd, Set<HtmlNode> stay) {
        this.parent = parent;
        this.from = from;
        this.count = stay.size();
        this.place = new int[end - from];
        this.to = new int[count];
        int n = 0;
        for (int i = from; i < end; i++) place[i - from] = stay.contains(now.get(i)) ? n++ : -1;
        n = 0;
        for (int i = from; i < nextEnd; i++) if (stay.contains(next.get(i))) to[place[next.get(i).siblingIndex - from]] = n++;
    }

    /**
     * 並べ替える前（子の {@code siblingIndex} が前の並びを指し、外れる子の分の境界は直してある）に、{@code parent} の中に境界を持つ範囲を直す。
     *
     * @param stay {@code now} の {@code [from, end)} と {@code next} の {@code [from, nextEnd)} の両方にある子
     */
    static void update(HtmlDocument doc, HtmlNode parent, List<HtmlNode> now, int from, int end, List<HtmlNode> next, int nextEnd, Set<HtmlNode> stay) {
        List<HtmlRange> inside = doc.live.within(parent);
        if (inside.isEmpty()) return;
        ChildMoves moves = new ChildMoves(parent, now, from, end, next, nextEnd, stay);
        moves.choose(doc.selectedRange(), doc.selectsBackward());
        for (HtmlRange r : inside) moves.move(r);
    }

    // ---- 動かない子を選ぶ

    private void choose(@Nullable HtmlRange selected, boolean backward) {
        int start = selected == null ? -1 : childAt(selected.startNode, selected.startOffset, false);
        int end = selected == null ? -1 : childAt(selected.endNode, selected.endOffset, true);
        if (start >= 0 && end >= 0 && start < end != to[start] < to[end] && start != end) { // 両端の順が入れ替わる
            if (backward) end = -1;
            else start = -1;
        }
        still = new boolean[count];
        // 新しい並びの順に見て、前の位置が増えていく最も長い列（last[k] は、長さ k + 1 の列の最後になり得る、最も小さい前の位置）
        int[] at = new int[count], last = new int[count], before = new int[count];
        for (int i = 0; i < count; i++) at[to[i]] = i;
        int length = 0;
        for (int i : at) {
            if (!agrees(i, start) || !agrees(i, end)) continue;
            int k = Arrays.binarySearch(last, 0, length, i);
            k = -k - 1;
            before[i] = k > 0 ? last[k - 1] : -1;
            last[k] = i;
            if (k == length) length++;
        }
        for (int i = length > 0 ? last[length - 1] : -1; i >= 0; i = before[i]) still[i] = true;
    }

    /** 子 {@code i} が、動かさない子 {@code pin}（無ければ負）と前後の順を保つか。 */
    private boolean agrees(int i, int pin) {
        return pin < 0 || i == pin || i < pin == to[i] < to[pin];
    }

    /** 境界のある子の前の位置（並びの間の境界なら、範囲の内側の隣の子）。順の替わり得る子でなければ負。 */
    private int childAt(HtmlNode node, int offset, boolean end) {
        if (node == parent) {
            int i = offset - from - (end ? 1 : 0);
            return i >= 0 && i < count ? i : -1;
        }
        HtmlNode c = childOver(node);
        int i = c == null ? -1 : c.siblingIndex - from;
        return i >= 0 && i < place.length ? place[i] : -1;
    }

    /** {@code node} を含む、{@code parent} の子（無ければ null）。 */
    @Nullable
    private HtmlNode childOver(HtmlNode node) {
        HtmlNode c = node;
        while (c != null && c.parent != parent) c = c.parent;
        return c;
    }

    // ---- 境界を直す

    private void move(HtmlRange r) {
        int start = gap(r.startNode, r.startOffset), end = gap(r.endNode, r.endOffset);
        if (start >= 0) {
            r.startNode = parent;
            r.startOffset = startAt(start);
        }
        if (end >= 0) {
            r.endNode = parent;
            r.endOffset = endAt(end);
            if (r.startNode == parent && r.startOffset > r.endOffset) r.startOffset = r.endOffset; // 覆っていた子がどれも動いた
        }
    }

    /** 境界を親の並びの位置で表したもの（親の外と、動かない子の中の境界は、変えないので負）。 */
    private int gap(HtmlNode node, int offset) {
        if (node == parent) return offset;
        int i = childAt(node, offset, false);
        return i < 0 || still[i] ? -1 : from + i;
    }

    private int startAt(int gap) {
        if (gap < from || gap >= from + count) return gap;
        for (int i = gap - from; i < count; i++) if (still[i]) return from + to[i];
        return from + count;
    }

    private int endAt(int gap) {
        if (gap <= from || gap > from + count) return gap;
        for (int i = gap - from - 1; i >= 0; i--) if (still[i]) return from + to[i] + 1;
        return from;
    }
}
