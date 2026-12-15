package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

/**
 * スタイルの解決の段が見つけた「補間が始まりうるスタイルの変化」の記録（M3d-6。計画書 §3.5a）: そのフレームに解き直した節のうち、描画の側で補間する
 * プロパティ（不透明度・変形・文字色・背景色）の群が前回と別の実体になり、遷移かアニメーションを宣言しているもの。
 *
 * <p>箱の木のコンパイラが節を解き直した所で新旧の {@link Style} の群を {@code ==} で比べて足し（費用は解き直した節の数に比例する）、論理の側の
 * {@code StyleMotion} がフレームのあとで引き取って曲線を作る。1 つのビューに 1 つ（{@code InteractionState} が持つ）。スレッドセーフではない
 * （論理の側の 1 本のスレッドが書いて読む）。</p>
 */
public final class StyleMotionLog {
    /** 疑似要素の種類（{@link #pseudoAt}）: 要素そのもの・{@code ::before}・{@code ::after}。 */
    public static final int ELEMENT = 0, BEFORE = 1, AFTER = 2;

    private HtmlNode[] nodes = new HtmlNode[8];
    private Style[] before = new Style[8];
    private Style[] after = new Style[8];
    private byte[] pseudo = new byte[8];
    /** 記録したときの節の番号（{@code HtmlNode#paintHandle}。補間の鍵。M9-3D: 描画の側の表は節を読まずにこれを読む）。 */
    private int[] handles = new int[8];
    private int n;

    /** 補間（遷移・キーフレーム）を宣言しているか。 */
    public static boolean declares(Style s) {
        if (s == null) return false;
        VisualStyle v = s.visual;
        return v.transition != null || v.transitionDuration != null || v.animation != null || v.animationName != null;
    }

    /**
     * 節 {@code node}（{@code pseudo} は疑似要素の種類）のスタイルが {@code before}（初めて・表示されていなかったなら null）から
     * {@code after}（箱を作らなくなったなら null）に変わった。補間する群が同じ実体か、どちらも補間を宣言していなければ足さない。
     */
    public void record(HtmlNode node, int pseudo, Style before, Style after) {
        if (before == after || node == null) return;
        if (before != null && after != null && before.visual == after.visual && before.inheritedPaint == after.inheritedPaint) return;
        if (!declares(before) && !declares(after)) return;
        add(node, node.paintHandle(), pseudo, before, after);
    }

    private void add(HtmlNode node, int handle, int pseudo, Style before, Style after) {
        if (n == nodes.length) {
            int cap = n * 2;
            nodes = java.util.Arrays.copyOf(nodes, cap);
            this.before = java.util.Arrays.copyOf(this.before, cap);
            this.after = java.util.Arrays.copyOf(this.after, cap);
            this.pseudo = java.util.Arrays.copyOf(this.pseudo, cap);
            handles = java.util.Arrays.copyOf(handles, cap);
        }
        nodes[n] = node;
        handles[n] = handle;
        this.before[n] = before;
        this.after[n] = after;
        this.pseudo[n] = (byte) pseudo;
        n++;
    }

    public int size() { return n; }
    public HtmlNode nodeAt(int i) { return nodes[i]; }
    public int pseudoAt(int i) { return pseudo[i]; }
    /** 記録したときの節の番号（文書に繋がっていなければ 0）。 */
    public int handleAt(int i) { return handles[i]; }
    public Style beforeAt(int i) { return before[i]; }
    public Style afterAt(int i) { return after[i]; }

    /**
     * 位置 {@code from} から後ろの記録を切り取って別の記録にして返す（この記録からは消す）。1 回だけのフレームが、借りた対話の状態の記録に
     * 自分の分を残さないために使う。
     */
    public StyleMotionLog cutFrom(int from) {
        StyleMotionLog out = new StyleMotionLog();
        for (int i = from; i < n; i++) out.add(nodes[i], handles[i], pseudo[i], before[i], after[i]);
        java.util.Arrays.fill(nodes, from, n, null);
        java.util.Arrays.fill(before, from, n, null);
        java.util.Arrays.fill(after, from, n, null);
        n = Math.min(n, from);
        return out;
    }

    /** 引き取った後に空にする（節とスタイルを持ち続けない）。 */
    public void clear() {
        java.util.Arrays.fill(nodes, 0, n, null);
        java.util.Arrays.fill(before, 0, n, null);
        java.util.Arrays.fill(after, 0, n, null);
        n = 0;
        if (nodes.length > 1024) {
            nodes = new HtmlNode[8];
            before = new Style[8];
            after = new Style[8];
            pseudo = new byte[8];
            handles = new int[8];
        }
    }
}
