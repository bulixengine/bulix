package io.github.bulixengine.core.l2_document.box_tree.box_types;

import java.util.Arrays;
import java.util.Objects;

/**
 * 生成内容 1 つ（疑似要素か、{@code content} のあるマーカーの箱）が読んだ番号と引用符の深さ（BX-412）。どちらも文書の前の方で決まる非局所の値なので、
 * マーカーの番号（{@code BoxExtras#ordinal}）と同じく箱の入力として持つ: 番号に関わらない変化で持ち主を解き直すときは前回の値のまま組み
 * （{@code Counters#following}）、番号が動いたときは、今の値と違う生成内容だけを作り直す（{@code CounterPass}）。不変。
 *
 * @param content    評価した {@code content} の値（マーカーの箱のスタイルは持たない）
 * @param numbers    {@code counter()}・{@code counters()} が読んだ値（読んだ順。同じものは 1 度）
 * @param depth      中身に入ったときの引用符の深さ（読まなければ {@link #NO_DEPTH}）
 * @param depthAfter 中身を出たときの引用符の深さ（読まなければ {@link #NO_DEPTH}）
 */
public record CounterReads(String content, Read[] numbers, int depth, int depthAfter) {
    public static final int NO_DEPTH = -1;
    public static final Read[] NONE = {};

    /** カウンタ {@code name} の読み 1 つ: {@code all} なら外側からの全ての実体（{@code counters()}）、そうでなければ最も内側の 1 つ。 */
    public record Read(String name, boolean all, int[] values) {
        boolean same(Read o) {
            return all == o.all && name.equals(o.name) && Arrays.equals(values, o.values);
        }
    }

    /** カウンタ {@code name} の前回の値（読んでいなければ null）。 */
    public int[] values(String name, boolean all) {
        for (Read r : numbers) if (r.all == all && r.name.equals(name)) return r.values;
        return null;
    }

    public static boolean same(CounterReads a, CounterReads b) {
        if (a == b) return true;
        if (a == null || b == null || !sameDepth(a, b) || !Objects.equals(a.content, b.content) || a.numbers.length != b.numbers.length) return false;
        for (int i = 0; i < a.numbers.length; i++) if (!a.numbers[i].same(b.numbers[i])) return false;
        return true;
    }

    /** 後ろの生成内容へ渡す引用符の深さが同じか（入ったときの深さが同じとき）。 */
    public static boolean sameDepth(CounterReads a, CounterReads b) {
        return (a == null ? NO_DEPTH : a.depth) == (b == null ? NO_DEPTH : b.depth)
                && (a == null ? NO_DEPTH : a.depthAfter) == (b == null ? NO_DEPTH : b.depthAfter);
    }
}
