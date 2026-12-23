package io.github.bulixengine.core.dom.node;

import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * 変更台帳（K5b。設計書 {@code core/DESIGN_INCREMENTAL_KERNEL.md} §3.6）。DOM・対話状態の変更を<b>追記するだけ</b>の列で、
 * 箱にも節にも欄を足さない。フレームの始めに {@link #freeze} で凍結し（世代が進む）、各段はその世代の変更を読む:
 * 種別ごとの変更の節は {@link #frozenAt}、「この節の部分木の下に変更があるか」は {@link #touches}〔凍結した台帳の節から祖先を
 * 辿った集合を、世代ごとに 1 回だけ作る〕。持ち越すフラグ〔{@code DIRTY_BELOW} のような祖先への伝播〕は持たない。
 *
 * <p>要素は（節, 種別, 詳細）。{@code detail} は {@link ChangeKind#ATTR} の属性名。節が null の要素〔{@link ChangeKind#SCROLL}・
 * 絞れない {@link ChangeKind#STYLE}〕は全体に効く。追記は同期した O(1)。個々を持ちきれない〔{@link #capacity}〕ときは
 * 個々を捨てて「あふれ」にする〔読み手は個々の変更に頼らず、全体を作り直す側へ退く〕。</p>
 *
 * <p>あふれの境目は文書の大きさとの比（M3f-4）: 全体を作り直す費用は文書の節の数に比例するので、件数の定数で切ると、大きな文書ほど境目を
 * 越えた 1 件で 1 フレームが跳ねる（3.2 万行の一覧で 2,000 行の class の書き換えが 15.2 ms、2,100 行で 37.1 ms）。箱の木が全体を組むたびに
 * 節の数を {@link #fitDocument} で渡し、境目を節の数の {@link #ENTRIES_PER_NODE} 倍（下限 {@link #MIN_CAPACITY}）にする。</p>
 */
public final class ChangeLedger {
    /** あふれの境目の下限（小さな文書でも、これを超えるまでは個々の記録を持つ）。 */
    public static final int MIN_CAPACITY = 4096;
    /** 節 1 つあたりの記録の数の見込み（属性の書き換えは {@link ChangeKind#ATTR} と {@link ChangeKind#STYLE} の 2 件）。 */
    public static final int ENTRIES_PER_NODE = 2;

    /** これを超えたら個々の記録をやめて「あふれ」にする（{@link #fitDocument}）。 */
    private int capacity = MIN_CAPACITY;

    private HtmlNode[] nodes = new HtmlNode[16];
    private byte[] kinds = new byte[16];
    private String[] details = new String[16];
    private int count;
    private boolean overflow;
    private long epoch;
    private HtmlNode[] fNodes = new HtmlNode[16];
    private byte[] fKinds = new byte[16];
    private String[] fDetails = new String[16];
    private int fCount;
    private boolean fOverflow, fNodeless;
    private Set<HtmlNode> touched;
    /** 中身が変わった 3D の世界（{@code <scene-3d>} の節の番号）。文書の変更の列には混ぜない（{@link #appendWorld}）。 */
    private long[] worlds = new long[4], fWorlds = new long[4];
    private int worldCount, fWorldCount;

    /** 追記する。{@code node} が null の変更は全体に効く。{@code detail} は属性名など〔無ければ null〕。 */
    public void append(HtmlNode node, ChangeKind kind) { append(node, kind, null); }

    public synchronized void append(HtmlNode node, ChangeKind kind, String detail) {
        if (overflow) return;
        if (count > 0 && nodes[count - 1] == node && kinds[count - 1] == kind.ordinal() && java.util.Objects.equals(details[count - 1], detail)) return;
        if (count >= capacity) { overflow = true; Arrays.fill(nodes, 0, count, null); Arrays.fill(details, 0, count, null); count = 0; return; }
        if (count == nodes.length) {
            nodes = Arrays.copyOf(nodes, count * 2);
            kinds = Arrays.copyOf(kinds, count * 2);
            details = Arrays.copyOf(details, count * 2);
        }
        nodes[count] = node;
        kinds[count] = (byte) kind.ordinal();
        details[count++] = detail;
    }

    /**
     * {@code <scene-3d>}（節の番号 {@code nodeId}）の 3D の世界の中身が変わった。DOM もスタイルも変わっていないので、文書の変更の列
     * （{@link #frozenNode}・{@link #touches}・{@link #frozenSize}）には入れず、描き直しの理由としてだけ次のフレームへ渡す
     * （{@link #frozenWorld}）。世界は写しの後の最初の変更だけを知らせるので、同じ世界はふつう 1 フレームに 1 度しか来ない。
     */
    public synchronized void appendWorld(long nodeId) {
        for (int i = 0; i < worldCount; i++) if (worlds[i] == nodeId) return;
        if (worldCount == worlds.length) worlds = Arrays.copyOf(worlds, worldCount * 2);
        worlds[worldCount++] = nodeId;
    }

    /** 凍結した世代で中身が変わった 3D の世界の数。 */
    public synchronized int frozenWorldCount() { return fWorldCount; }

    /** 凍結した世代で中身が変わった {@code i} 番目の世界の節の番号。 */
    public synchronized long frozenWorld(int i) { return fWorlds[i]; }

    /**
     * 文書の節の数 {@code nodes} に合わせてあふれの境目を置く（箱の木が全体を組んだとき。境目は文書の大きさとの比で、全体を作り直す方が
     * 安くなる件数の見込み）。
     */
    public synchronized void fitDocument(int nodes) { capacity = Math.max(MIN_CAPACITY, (int) Math.min(Integer.MAX_VALUE, (long) nodes * ENTRIES_PER_NODE)); }

    /** あふれの境目（{@link #fitDocument}）。 */
    public synchronized int capacity() { return capacity; }

    /** 節を絞れない変更〔全ての節の再スタイルなど〕。 */
    public void appendWhole() { append(null, ChangeKind.STYLE, null); }

    /** 凍結して世代を進める。何も無い静止フレームは O(1) で何もしない。配列は入れ替えるだけで確保しない。 */
    public synchronized long freeze() {
        long[] w = fWorlds;
        fWorlds = worlds;
        fWorldCount = worldCount;
        worlds = w;
        worldCount = 0;
        if (count == 0 && !overflow && fCount == 0 && !fOverflow) return epoch;
        Arrays.fill(fNodes, 0, fCount, null); // 前の世代の参照を手放す
        Arrays.fill(fDetails, 0, fCount, null);
        HtmlNode[] n = fNodes; byte[] k = fKinds; String[] d = fDetails;
        fNodes = nodes; fKinds = kinds; fDetails = details;
        nodes = n; kinds = k; details = d;
        fCount = count;
        fOverflow = overflow;
        fNodeless = false;
        for (int i = 0; i < fCount && !fNodeless; i++) fNodeless = fNodes[i] == null;
        touched = null;
        count = 0;
        overflow = false;
        return ++epoch;
    }

    /** 今の世代（変更のあったフレームの数）。 */
    public synchronized long epoch() { return epoch; }

    /** 凍結した世代が、個々を持ちきれず「あふれ」たか。読み手は個々の変更に頼らず、全体を作り直す側へ退く。 */
    public synchronized boolean frozenOverflow() { return fOverflow; }

    /** 凍結した世代の要素の数（あふれたときは 0）。 */
    public synchronized int frozenSize() { return fCount; }

    /** 凍結した世代の {@code i} 番目の節（節を絞れない要素は null）。 */
    public synchronized HtmlNode frozenNode(int i) { return fNodes[i]; }

    /** 凍結した世代の {@code i} 番目が、この種別か。 */
    public synchronized boolean frozenIs(int i, ChangeKind kind) { return fKinds[i] == kind.ordinal(); }

    /**
     * 凍結した世代で、この節自身か子孫に変更があるか。あふれた世代・節を絞れない変更がある世代は常に true。
     * 集合は世代ごとに最初の問い合わせで 1 回だけ作る〔変更数 × 深さ〕。
     */
    public synchronized boolean touches(HtmlNode node) {
        if (fOverflow || fNodeless) return true;
        if (fCount == 0) return false;
        Set<HtmlNode> set = touched;
        if (set == null) {
            set = Collections.newSetFromMap(new IdentityHashMap<>(fCount * 4));
            for (int i = 0; i < fCount; i++) {
                for (HtmlNode cur = fNodes[i]; cur != null && set.add(cur); cur = cur.parent) { /* 祖先は既出なら以降も既出 */ }
            }
            touched = set;
        }
        return set.contains(node);
    }

    /**
     * 凍結の前の追記があるか（次のフレームに仕事があるか。あふれも含む）。ホストが描き直すかを決める唯一の DOM の問い（M3f-1。
     * 以前は節の汚れの印を数えていた）。
     */
    public synchronized boolean hasPending() { return overflow || count > 0 || worldCount > 0; }

    /** 凍結前の追記の数（観測・テスト用。あふれたときは {@link Integer#MAX_VALUE}）。 */
    public synchronized int pendingCount() { return overflow ? Integer.MAX_VALUE : count; }

    /** 凍結前の追記に、この節のこの種別があるか（観測・テスト用。あふれたときは常に true）。 */
    public synchronized boolean pendingHas(HtmlNode node, ChangeKind kind) {
        if (overflow) return true;
        for (int i = 0; i < count; i++) if (nodes[i] == node && kinds[i] == kind.ordinal()) return true;
        return false;
    }

    /**
     * 凍結の前の追記に、種別 {@code kind} 以外の変更があるか（あふれも含む）。CSSOM の問いが、スクロール量だけの変化なら組まずに答える
     * （M8-21）。
     */
    public synchronized boolean pendingOtherThan(ChangeKind kind) {
        if (overflow) return true;
        for (int i = 0; i < count; i++) if (kinds[i] != kind.ordinal()) return true;
        return false;
    }

    /** 凍結前の追記の種別の並び（観測・テスト用）。 */
    public synchronized ChangeKind[] pendingKinds() {
        ChangeKind[] all = ChangeKind.values(), out = new ChangeKind[count];
        for (int i = 0; i < count; i++) out[i] = all[kinds[i]];
        return out;
    }
}
