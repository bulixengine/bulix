package io.github.bulixengine.core.l3_layout.flex_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;

import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.ChunkInput;
import java.util.Arrays;

/**
 * 箱の塊ごとの要約の並びに触れる塊の鍵（flex の区画 {@link FlexSegment.Input}・grid の帯 {@code GridBand.Input}）の、並びの分（BX-399D。以前は 2 つの鍵が
 * 別々に持って比べた）: 触れた要約と、最初の要約の {@code from} 番目の項目から最後の要約の {@code to} 番目の前まで。要約は {@code ==} で比べる。
 *
 * <p>容器の要約の並びは持たない（使い回す塊が古い並びと古い箱を残さない）。要約が 1 つの鍵（ほとんど）は配列を作らない。</p>
 */
public abstract class RunInput<R extends RunInput.Run> implements ChunkInput {
    /** 箱の塊 1 つの要約（{@link FlexRun}・{@code GridCols}）。 */
    public interface Run {
        /** 要約の元の箱の塊（{@code order} で並べ替えた要約は null）。 */
        BoxChunk source();
    }

    private final R first;
    /** 2 つ目からの要約（無ければ null）。 */
    private final R[] rest;
    final int from, to;

    /** {@code all[run]} の {@code from} から {@code all[end]} の {@code to} の前まで（要約の無い容器は {@code all} が空）。 */
    public RunInput(R[] all, int run, int end, int from, int to) {
        int n = count(all, run, end);
        this.first = n > 0 ? all[run] : null;
        this.rest = n > 1 ? Arrays.copyOfRange(all, run + 1, run + n) : null;
        this.from = from;
        this.to = to;
    }

    private static int count(Object[] all, int run, int end) {
        return Math.max(0, Math.min(end, all.length - 1) - run + 1);
    }

    @Override
    public final int runCount() {
        return first == null ? 0 : rest == null ? 1 : 1 + rest.length;
    }

    @Override
    public final BoxChunk source(int i) {
        return run(i).source();
    }

    /** 触れた {@code i} 番目の要約。 */
    public final R run(int i) {
        return i == 0 ? first : rest[i - 1];
    }

    /** 触れた要約と範囲が、コンストラクタと同じ形の今の値と同じか。 */
    public final boolean sameRuns(R[] all, int run, int end, int from, int to) {
        int n = runCount();
        if (this.from != from || this.to != to || n != count(all, run, end)) return false;
        for (int i = 0; i < n; i++) if (run(i) != all[run + i]) return false;
        return true;
    }
}
