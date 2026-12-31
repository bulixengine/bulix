package io.github.bulixengine.core.l2_document.css.computed_style;

import java.util.Arrays;

/**
 * 作業表（{@link StyleTable}）の論理プロパティの宣言と、論理・物理の宣言を書いた順の疎な記録（BX-344）。1 つの要素の論理の宣言は数個
 * （UA の {@code margin-block} で 2 つ）なので、論理の全プロパティ・論理から写りうる全ての物理のプロパティの密な配列（要素ごとに約 640 B。
 * UA が余白を論理プロパティで書くと、p・h1・ul ごとに確保した）を持たず、鍵・書いた順・値の小さな列に積む。
 *
 * <p>鍵は論理のプロパティの位置 {@code k}（{@code LOGICAL_FIRST} から。0 以上）か、物理の写し先の欄 {@code slot}
 * （{@link LogicalProperties#targetSlot}。{@code -slot - 1}）。物理の欄は書いた順だけを持つ（値は {@link StyleTable#values}）。</p>
 */
public final class LogicalDecls {
    private int[] keys = new int[4];
    private int[] seqs = new int[4];
    private SpecifiedValue[] vals = new SpecifiedValue[4];
    private int n;

    private int find(int key) {
        for (int i = 0; i < n; i++) if (keys[i] == key) return i;
        return -1;
    }

    private int slot(int key) {
        int i = find(key);
        if (i >= 0) return i;
        if (n == keys.length) {
            keys = Arrays.copyOf(keys, n * 2);
            seqs = Arrays.copyOf(seqs, n * 2);
            vals = Arrays.copyOf(vals, n * 2);
        }
        keys[n] = key;
        seqs[n] = 0;
        vals[n] = null;
        return n++;
    }

    /** 論理のプロパティ {@code k} の宣言（無ければ null）。 */
    SpecifiedValue get(int k) {
        int i = find(k);
        return i < 0 ? null : vals[i];
    }

    /** 論理のプロパティ {@code k} の宣言を書き（null は削除）、前の宣言を返す。 */
    SpecifiedValue set(int k, SpecifiedValue v) {
        int i = v == null ? find(k) : slot(k);
        if (i < 0) return null;
        SpecifiedValue prev = vals[i];
        vals[i] = v;
        return prev;
    }

    /** 論理のプロパティ {@code k} を書いた順（無ければ 0）。 */
    int seq(int k) {
        int i = find(k);
        return i < 0 ? 0 : seqs[i];
    }

    void seq(int k, int s) {
        int i = slot(k); // 先に伸ばしてから書く（seqs[slot(k)] は伸ばす前の列へ書く）
        seqs[i] = s;
    }

    /** 物理の写し先の欄 {@code slot} を書いた順（論理の宣言より前に書いた・書いていないなら 0）。 */
    int physicalSeq(int slot) {
        int i = find(-slot - 1);
        return i < 0 ? 0 : seqs[i];
    }

    void physicalSeq(int slot, int s) {
        int i = slot(-slot - 1);
        seqs[i] = s;
    }

    /** 積んだ項目の数（{@link #key}・{@link #value} の添字の範囲。論理と物理の欄が混ざる）。 */
    public int count() {
        return n;
    }

    /** 項目 {@code i} の鍵（0 以上なら論理のプロパティの位置）。 */
    public int key(int i) {
        return keys[i];
    }

    /** 項目 {@code i} の論理の宣言（物理の欄・消した宣言は null）。 */
    public SpecifiedValue value(int i) {
        return vals[i];
    }

    int seqAt(int i) {
        return seqs[i];
    }

    LogicalDecls copy() {
        LogicalDecls c = new LogicalDecls();
        c.keys = keys.clone();
        c.seqs = seqs.clone();
        c.vals = vals.clone();
        c.n = n;
        return c;
    }
}
