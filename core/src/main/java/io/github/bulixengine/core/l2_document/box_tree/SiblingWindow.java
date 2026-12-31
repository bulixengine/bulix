package io.github.bulixengine.core.l2_document.box_tree;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.css.stylesheet.InvalidationSets;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.List;
import java.util.Set;

/**
 * 子の並びの変わった親で、兄弟の位置を読む規則の一致が変わり得る子の範囲（BX-267。§1.4 の 16）。以前は位置を読む規則がある文書では、
 * 1 個の挿入・削除で親の子を全て解き直していた（1 万行で約 22 ms）。
 *
 * <p>変わった所は、前回の子の並び（前回の箱の並びの節）と今の DOM の子の並びの、先頭と末尾から同じ節が続く所を除いた窓 1 つ（記憶を
 * 足さない。2 か所が変わったフレームは間を含めた 1 つの窓になり、広く取るだけで正しい）。窓の前の要素は前の兄弟も前から数えた位置も
 * 変わらず、窓の後ろの要素は後ろの兄弟も後ろから数えた位置も変わらない。そこで、規則の種類ごとの届く範囲
 * （{@link InvalidationSets#followReach} ほか）から、窓の前の末尾の何個と窓の後ろの先頭の何個が変わり得るかを求める。範囲は窓を挟んで
 * 続くので、DOM の位置の 1 つの区間になる。数えるのは数える要素（{@link HtmlNode#countsAsSiblingElement}）だけで、文字の節は区間に
 * 挟まれても解き直す費用は小さい。</p>
 */
final class SiblingWindow {
    private SiblingWindow() {}

    /**
     * 解き直す子の DOM の位置の区間 {@code [lo, hi)}（{@code lo << 32 | hi}）。{@code prev} は前回の子の箱の並び（前回の DOM の子と 1 対 1）、
     * {@code dom} は今の子の並び、{@code returned} は外れて戻った節（同じ所にあっても、外れている間に変わり得た。窓に入れる）。
     */
    static long of(List<HtmlNode> dom, BoxChildren prev, InvalidationSets sets, Set<HtmlNode> returned) {
        int n = dom.size(), m = prev.size();
        // 先頭から同じ節が続く数 p と、その後ろで末尾から同じ節が続く数 s
        int p = 0;
        for (int c = 0, cc = prev.chunkCount(); c < cc && p < n; c++) {
            BoxChunk ch = prev.chunk(c);
            int i = 0;
            for (int cs = ch.size(); i < cs && p < n && dom.get(p) == ch.get(i).node && !returned.contains(dom.get(p)); i++) p++;
            if (i < ch.size()) break;
        }
        int s = 0;
        for (int c = prev.chunkCount() - 1; c >= 0; c--) {
            BoxChunk ch = prev.chunk(c);
            int i = ch.size() - 1;
            for (; i >= 0 && s < n - p && s < m - p && dom.get(n - 1 - s) == ch.get(i).node && !returned.contains(ch.get(i).node); i--) s++;
            if (i >= 0) break;
        }
        int pe = elements(dom, 0, p), se = elements(dom, n - s, n);
        int windowNew = elements(dom, p, n - s), windowOld = 0;
        for (int c = 0, cc = prev.chunkCount(), at = 0; c < cc && at < m - s; c++) { // 前回の窓の要素
            BoxChunk ch = prev.chunk(c);
            if (at + ch.size() <= p) { at += ch.size(); continue; }
            for (int i = 0, cs = ch.size(); i < cs; i++, at++) {
                if (at >= p && at < m - s && ch.get(i).node.countsAsSiblingElement()) windowOld++;
            }
        }
        int newCount = pe + windowNew + se, oldCount = pe + windowOld + se;
        boolean resized = newCount != oldCount;
        // 窓の前の末尾の何個: 後ろから数えた位置が（前後のどちらかで）endBound 未満の要素
        int before = sets.wholePrefix() ? pe
                : resized ? clamp(pe - Math.max(0, Math.min(newCount, oldCount) - sets.endBound()), pe) : 0;
        // 窓の後ろの先頭の何個: + の連なり・~ の届く数と、前から数えた位置が startBound 未満の要素
        int after = Math.min(se, sets.followReach());
        if (resized) after = Math.max(after, clamp(sets.startBound() - pe - Math.min(windowNew, windowOld), se));
        int lo = p, hi = n - s;
        for (int k = before; k > 0; lo--) if (dom.get(lo - 1).countsAsSiblingElement()) k--;
        for (int k = after; k > 0; hi++) if (dom.get(hi).countsAsSiblingElement()) k--;
        return (long) lo << 32 | hi;
    }

    private static int elements(List<HtmlNode> dom, int from, int to) {
        int count = 0;
        for (int i = from; i < to; i++) if (dom.get(i).countsAsSiblingElement()) count++;
        return count;
    }

    private static int clamp(int v, int max) {
        return Math.max(0, Math.min(v, max));
    }
}
