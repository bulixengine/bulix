package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.List;

/**
 * シーンの無い項目の列（列だけのフレーム・シーンの外の重ね描き）を、走査の受け手（{@link SceneTraversal.Visitor}）へ描く順に渡す（M3b-4.24b。
 * 以前の列の階層 {@code FrameStructure#fromKeys} を置き換えた）。列だけのフレームはテストと 1 回だけの描画の道具で、{@code DisplayItem} とともに
 * M3b-4.30 で消す。
 */
final class ListFrames {
    private ListFrames() { }

    /**
     * {@code items} を描く順に {@code v} へ渡す。{@code link} なら項目の親を親の鍵（無ければ親の ID の鍵）の項目にし（親が後ろにあってもよい）、
     * 偽なら親を持たない（シーンの後ろの重ね描き）。節の種類の項目と親になる項目は錨にする。
     */
    static void walk(List<DisplayItem> items, boolean link, SceneTraversal.Visitor v) {
        int n = items.size();
        if (n == 0) return;
        if (!link) {
            for (int i = 0; i < n; i++) {
                DisplayItem it = items.get(i);
                if (it.type() == ElementType.NODE) v.anchor(new WalkAnchor(it, null));
                else v.item(it, null, false);
            }
            return;
        }
        int[] parent = parents(items);
        WalkAnchor[] anchors = new WalkAnchor[n];
        for (int i = 0; i < n; i++) {
            DisplayItem it = items.get(i);
            int p = parent[i];
            WalkAnchor pa = p >= 0 ? anchorAt(items, parent, anchors, p, 0) : null;
            if (it.type() == ElementType.NODE) v.anchor(anchorAt(items, parent, anchors, i, 0));
            else v.item(it, pa, false);
        }
    }

    private static WalkAnchor anchorAt(List<DisplayItem> items, int[] parent, WalkAnchor[] anchors, int i, int depth) {
        WalkAnchor a = anchors[i];
        if (a != null) return a;
        int p = parent[i];
        WalkAnchor pa = p >= 0 && p != i && depth < 256 ? anchorAt(items, parent, anchors, p, depth + 1) : null;
        a = anchors[i];
        if (a == null) a = anchors[i] = new WalkAnchor(items.get(i), pa);
        return a;
    }

    /** 項目ごとの親の位置（無ければ -1）: 項目の親の鍵の項目、無ければ親の ID の文字列の鍵の項目。 */
    private static int[] parents(List<DisplayItem> items) {
        int n = items.size();
        Long2IntOpenHashMap at = new Long2IntOpenHashMap(n);
        at.defaultReturnValue(-1);
        for (int i = 0; i < n; i++) {
            DisplayItem it = items.get(i);
            at.put(it.key(), i);
            if (it.id() != null && !it.id().isEmpty()) {
                long strKey = DisplayItem.keyOf(it.id());
                if (strKey != it.key()) at.putIfAbsent(strKey, i);
            }
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            DisplayItem it = items.get(i);
            long pKey = it.hints().parentKey();
            int p = pKey != 0L ? at.get(pKey) : -1;
            if (p < 0) {
                String pid = it.hints().parentId();
                if (pid != null) p = at.get(DisplayItem.keyOf(pid));
            }
            parent[i] = p == i ? -1 : p;
        }
        return parent;
    }
}
