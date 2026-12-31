package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.TextWords;
import io.github.bulixengine.core.l3_layout.constraint_space.Columns;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 単一の 1 層メモ化（Engine v3 BX-170。計画書 §2.1-4・§3.3 A-4）。1 ビュー（{@link LayoutSession}）に閉じる。
 *
 * <ul>
 *   <li><b>レイアウト</b>: {@code (BoxNode ==, ConstraintSpace 値等価) → LayoutFragment}。スロットは<b>前回の断片の木そのもの</b>:
 *       親の前回の断片が子の断片（とブロックの流れでは {@link FlowChunk} ごと）を持つので、親が子を測るときはそこから候補を
 *       引いて照合する。節 → 結果の別の表を持たないので、木から外れた箱の結果は木と一緒に GC に回収され、掃除の仕組みが要らない
 *       （断片は自分の箱を参照するので、箱を鍵にした弱参照表では値が鍵を生かして回収されない。それを避けるための形）。</li>
 *   <li><b>2 パス測定の固定少数スロット</b>: flex は 1 つの項目を仮測定と確定測定の異なる制約で測る。その 1 回の整形の間に
 *       使った断片を {@link Slots}（最大 {@link #SLOTS} 個・LRU）に集め、結果の {@link FlowChunk#slots} に残す。次のフレームは
 *       そこから引くので、pass 1 と pass 2 が互いを追い出さない（旧 {@code TentativeSlots} の可変欄の退避・復元は無い）。</li>
 *   <li><b>内在サイズ</b>: {@code (BoxNode ==, MinMaxContext 値等価) → MinMaxSizes}。値が鍵を参照しないので、箱を弱参照の鍵にした表で持つ
 *       （{@link BoxNode} は {@code equals} を定義しないので同一性で引ける）。文脈は箱に効く欄だけに粗くしてから引き（{@link MinMaxContext#forBox}）、
 *       1 つの箱に {@link #MIN_MAX_CONTEXTS} 個まで（直交フローの根を含む箱が文脈なしと文脈ありで測られても互いを追い出さない。BX-320）。</li>
 *   <li><b>語の測定</b>: {@code (文字の BoxNode ==) → TextWords}。内在サイズと同じ弱参照の表で、行の幅が変わって組み直す節だけが持つ（BX-355）。</li>
 * </ul>
 */
public final class LayoutCache {
    /** 1 つの子に覚える断片の最大数（flex の 2 パス × 親の 2 パス）。 */
    public static final int SLOTS = 4;
    /** 1 つの箱に覚える内在サイズの文脈の最大数（BX-320）。 */
    static final int MIN_MAX_CONTEXTS = 2;

    /** 1 つの箱の内在サイズ（文脈ごと。新しいものが先頭の短い連結）。 */
    private record MinMaxEntry(MinMaxContext ctx, MinMaxSizes value, MinMaxEntry next) {
        MinMaxSizes find(MinMaxContext c) {
            for (MinMaxEntry e = this; e != null; e = e.next) if (e.ctx.equals(c)) return e.value;
            return null;
        }

        /** 先頭に {@code (c, v)} を足し、{@link #MIN_MAX_CONTEXTS}（2）個を超えた古いものを捨てた連結（今の先頭だけを残す）。 */
        MinMaxEntry push(MinMaxContext c, MinMaxSizes v) {
            return new MinMaxEntry(c, v, new MinMaxEntry(ctx, value, null));
        }
    }

    private final Map<BoxNode, MinMaxEntry> minMax = new WeakHashMap<>();
    private final Map<BoxNode, TextWords> words = new WeakHashMap<>();
    private final Stats stats = new Stats();
    private Map<BoxNode, int[]> perBox;

    /** 1 フレームの観測値（テスト・計測用）。 */
    public static final class Stats {
        int layoutHits, layoutComputes, chunkHits, chunkComputes, minMaxHits, minMaxComputes, slotEvictions, priorVisits;

        public int layoutHits() { return layoutHits; }
        public int layoutComputes() { return layoutComputes; }
        public int chunkHits() { return chunkHits; }
        public int chunkComputes() { return chunkComputes; }
        public int minMaxHits() { return minMaxHits; }
        public int minMaxComputes() { return minMaxComputes; }
        /** 1 回の整形の間に使ったスロットを追い出した回数（pass 1 と pass 2 の相互駆逐）。 */
        public int slotEvictions() { return slotEvictions; }
        /** 前回の子の断片を探して比べた回数（{@link PriorChildren}。子の数に比例する。BX-335）。 */
        public int priorVisits() { return priorVisits; }

        void reset() {
            layoutHits = layoutComputes = chunkHits = chunkComputes = minMaxHits = minMaxComputes = slotEvictions = priorVisits = 0;
        }

        @Override
        public String toString() {
            return "layout " + layoutHits + "/" + layoutComputes + " chunk " + chunkHits + "/" + chunkComputes
                    + " minmax " + minMaxHits + "/" + minMaxComputes + " evict " + slotEvictions + " prior " + priorVisits;
        }
    }

    public Stats stats() { return stats; }

    /** 箱ごとの {整形の回数, 内在サイズの計算の回数} を数える（テスト用。null で数えない）。 */
    public void trackPerBox(boolean on) {
        perBox = on ? new IdentityHashMap<>() : null;
    }

    /** 直前のフレームでの、この箱の {整形の回数, 内在サイズの計算の回数}。 */
    public int[] perBox(BoxNode box) {
        int[] c = perBox != null ? perBox.get(box) : null;
        return c != null ? c : new int[2];
    }

    public void beginFrame() {
        stats.reset();
        if (perBox != null) perBox.clear();
    }

    /** 候補 1 つ（ブロックの流れの子）で引く。外れたら整形して返す。 */
    public LayoutFragment layout(BoxNode box, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        if (prior != null && prior.reusableFor(box, space)) {
            stats.layoutHits++;
            return prior;
        }
        return compute(box, space, PriorChildren.same(prior, box) ? prior : null, s);
    }

    /** 候補の集まり（flex の項目）で引く。使った・作った断片は {@code slots} に入る。 */
    public LayoutFragment layout(BoxNode box, ConstraintSpace space, Slots slots, LayoutSession s) {
        LayoutFragment hit = slots.find(box, space);
        if (hit != null) {
            stats.layoutHits++;
            return hit;
        }
        LayoutFragment f = compute(box, space, slots.prior(box), s);
        if (slots.add(f)) stats.slotEvictions++;
        return f;
    }

    private LayoutFragment compute(BoxNode box, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        stats.layoutComputes++;
        if (perBox != null) perBox.computeIfAbsent(box, k -> new int[2])[0]++;
        LayoutFragment f = s.engine(FormattingKind.of(box, space.writingMode)).layout(box, space, prior, s);
        // 段組の中のスパナーは余白を流れへ出さない（列の中身とも祖先とも相殺せず、段組の容器が列の並びの外で足す。BX-309 ④）
        return space.inColumns() && Columns.spanner(box) ? f.withoutBlockMargins() : f;
    }

    /** 内在サイズ（1 層メモ）。{@code ctx} は箱に効く欄だけに粗くして鍵にする（{@link MinMaxContext#forBox}）。 */
    public MinMaxSizes minMax(BoxNode box, MinMaxContext ctx, LayoutSession s) {
        MinMaxContext key = ctx.forBox(box, s.writingMode());
        MinMaxEntry e = minMax.get(box);
        MinMaxSizes m = e != null ? e.find(key) : null;
        if (m != null) {
            stats.minMaxHits++;
            return m;
        }
        stats.minMaxComputes++;
        if (perBox != null) perBox.computeIfAbsent(box, k -> new int[2])[1]++;
        m = s.engine(FormattingKind.of(box, s.writingMode())).computeMinMaxSizes(box, key, s);
        minMax.put(box, e == null ? new MinMaxEntry(key, m, null) : e.push(key, m));
        return m;
    }

    /** 文字の箱 {@code box} の語の測定（無ければ null）。 */
    public TextWords words(BoxNode box) { return words.isEmpty() ? null : words.get(box); }

    /** 語の測定を覚えて返す。 */
    public TextWords keepWords(BoxNode box, TextWords w) {
        words.put(box, w);
        return w;
    }

    /** 語の測定を持つ節の数（テスト用）。 */
    int keptWords() { return words.size(); }

    public void chunkHit() { stats.chunkHits++; }

    public void chunkComputed() { stats.chunkComputes++; }

    /**
     * 1 つの子の候補の集まり（最大 {@link #SLOTS} 個。後ろほど最近使った）。前のフレームの候補で始め、この整形で使った・作った
     * 断片だけを {@link #used()} で残す。
     */
    public static final class Slots {
        private final LayoutFragment[] items = new LayoutFragment[SLOTS];
        private final boolean[] used = new boolean[SLOTS];
        private int n;

        /** 前回の最終の断片と、その他のスロット（どちらも null 可）で始める。 */
        public Slots(LayoutFragment last, LayoutFragment[] others) {
            if (others != null) {
                for (LayoutFragment f : others) if (f != null && f != last && n < SLOTS - 1) items[n++] = f;
            }
            if (last != null) items[n++] = last;
        }

        LayoutFragment find(BoxNode box, ConstraintSpace space) {
            for (int i = n - 1; i >= 0; i--) {
                if (items[i].reusableFor(box, space)) {
                    touch(i);
                    return items[n - 1];
                }
            }
            return null;
        }

        /** 子の候補を引くための前回の断片（同じ節で一番最近のもの）。 */
        LayoutFragment prior(BoxNode box) {
            for (int i = n - 1; i >= 0; i--) {
                if (PriorChildren.same(items[i], box)) return items[i];
            }
            return null;
        }

        /** 前回のフレームの断片 {@code f} を、この整形でも使ったものとして残す（要約から戻した flex の pass 1 の断片。BX-354）。 */
        public void keep(LayoutFragment f) {
            for (int i = 0; i < n; i++) {
                if (items[i] == f) {
                    used[i] = true;
                    return;
                }
            }
            add(f);
        }

        /** 足す。満杯なら一番古いものを捨てる（捨てたら true）。 */
        boolean add(LayoutFragment f) {
            boolean evicted = false;
            if (n == SLOTS) {
                evicted = used[0];
                System.arraycopy(items, 1, items, 0, SLOTS - 1);
                System.arraycopy(used, 1, used, 0, SLOTS - 1);
                n--;
            }
            items[n] = f;
            used[n++] = true;
            return evicted;
        }

        private void touch(int i) {
            LayoutFragment f = items[i];
            System.arraycopy(items, i + 1, items, i, n - 1 - i);
            System.arraycopy(used, i + 1, used, i, n - 1 - i);
            items[n - 1] = f;
            used[n - 1] = true;
        }

        /** この整形で使った・作った断片（最後に使ったものを除く。1 個だけなら null）。 */
        public LayoutFragment[] used(LayoutFragment last) {
            int k = 0;
            for (int i = 0; i < n; i++) if (used[i] && items[i] != last) k++;
            if (k == 0) return null;
            LayoutFragment[] out = new LayoutFragment[k];
            k = 0;
            for (int i = 0; i < n; i++) if (used[i] && items[i] != last) out[k++] = items[i];
            return out;
        }
    }
}
