package io.github.bulixengine.core.l3_layout.inline_layout.inline_items;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.OofPath;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * 行の持ち主の中の流れの外の箱の静的位置（{@code InlineLineBuilder} の作業域。BX-344）。行の位置（float を避けた左端・揃え・下げた上端）は
 * 行を閉じるまで決まらないので、今の行の直接の流れの外の箱は行の中の位置のまま積み、{@link #place} で行の持ち主の内容ボックスの座標にする
 * （CSS 2.2 §10.3.7・§10.6.4 の仮の箱）。原子の中の箱（{@link InlineSpans#liftAtoms}）も同じ列へ文書の順に入る。
 */
public final class LineOof {
    /** 静的位置（文書の順。流れの外の箱の無い段落〔ほとんど〕は確保しない）。 */
    private List<PendingOof> list;
    /** 今の行の最初の直接の箱の添字。 */
    private int lineStart;
    /** 今の行の箱ごとの 2 つの印（{@code lineStart} からの番号の 2 倍: 元の display がブロック水準、その前に行の中身がある。ブロック水準の箱が来るまで null）。 */
    private BitSet marks;

    /** 全ての静的位置（文書の順。無ければ空の不変の列）。 */
    public List<PendingOof> list() {
        return list == null ? List.of() : list;
    }

    /** 積んだ静的位置の数（原子の中の箱を差し込む位置）。 */
    public int size() {
        return list == null ? 0 : list.size();
    }

    /** 原子の中の箱を差し込む先（書き換えられる列）。 */
    public List<PendingOof> mutable() {
        if (list == null) list = new ArrayList<>();
        return list;
    }

    /**
     * 今の行の位置 {@code x} に流れの外の箱 {@code n} を積む（道 {@code path}）。{@code (dx, dy)} は囲むインラインの箱の相対位置のずれ（箱の中身と
     * 一緒に静的位置もずれる。BX-345 ㉓）、{@code afterContent} はその前に行の中身があるか（元がブロック水準の箱は、中身の後ろなら次の行の頭）。
     */
    public void add(BoxNode n, float x, float dx, float dy, OofPath path, boolean afterContent) {
        boolean block = !InlineItems.originallyInline(n);
        if (block) {
            if (marks == null) marks = new BitSet();
            int k = 2 * (size() - lineStart);
            marks.set(k);
            if (afterContent) marks.set(k + 1);
        }
        mutable().add(new PendingOof(n, block ? dx : x + dx, dy, Float.NaN, Float.NaN, 0, 0, -1, path));
    }

    /**
     * 今の行の直接の箱を持ち主の座標にする: インライン水準の箱は行の中の位置に行の左端 {@code off}（float を避けた左端と揃えのずれ）を足し、
     * 上端は行の最終の上端 {@code top} に相対位置のずれを足す。右から左の行（{@code rtl}）では、行の中身の幅 {@code width} の右端から論理の位置を戻した点を箱の右の
     * 辺にする。ブロック水準の箱は内容ボックスの始めの辺（左、右から左なら {@code availW}。float を避けない）で、前に中身があれば行の下端
     * {@code bottom}（次の行の頭）。原子の中の箱を差し込む前に呼ぶ。
     */
    public void place(float off, float width, float top, float bottom, float availW, boolean rtl) {
        place(size(), off, width, top, bottom, availW, rtl);
        if (marks != null) marks.clear();
    }

    /**
     * 今の行が、中身を置く前に、その行にある float の下へ下がる: 行の頭に直に積んだ箱は、下がる前の中身の無い行（{@link #place} の値はその行のもの）の位置に
     * 残る。開いているインラインの中の箱と、前から続く float だけを避けて下がる行（{@code LineFloats#here}）の箱は、行と一緒に下がる（Chrome と同じ。BX-369）。
     */
    public void settle(float off, float width, float top, float availW, boolean rtl) {
        int end = lineStart;
        while (end < size() && list.get(end).via() == list.get(end).box()) end++;
        if (end == lineStart) return;
        place(end, off, width, top, top, availW, rtl);
        if (marks != null) marks = marks.get(2 * (end - lineStart), marks.size());
        lineStart = end;
    }

    private void place(int end, float off, float width, float top, float bottom, float availW, boolean rtl) {
        for (int i = lineStart; i < end; i++) {
            PendingOof p = list.get(i);
            int k = 2 * (i - lineStart);
            if (marks != null && marks.get(k)) list.set(i, p.at(rtl ? availW - p.x() : p.x(), p.y() + (marks.get(k + 1) ? bottom : top), rtl));
            else list.set(i, p.at(rtl ? off + width - p.x() : off + p.x(), p.y() + top, rtl));
        }
    }

    /** 行を閉じた（原子の中の箱も差し込み終えた）: 次の箱は次の行。 */
    public void lineClosed() {
        lineStart = size();
    }
}
