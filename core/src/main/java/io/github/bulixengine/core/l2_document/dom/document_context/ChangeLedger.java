package io.github.bulixengine.core.l2_document.dom.document_context;

import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import java.util.Arrays;

/**
 * 変更台帳（BX-157A。設計書 {@code core/DESIGN_INCREMENTAL_KERNEL.md} §3.6）。DOM・対話状態の変更を<b>追記するだけ</b>の列で、
 * 箱にも節にも欄を足さない。フレームの始めに {@link #freeze} で凍結し（世代が進む）、各段はその世代の変更を読む:
 * 変更の節は {@link #frozenNode}、種別は {@link #frozenIs}。持ち越すフラグ〔{@code DIRTY_BELOW} のような祖先への伝播〕は持たない。
 *
 * <p>要素は（節, 種別, 詳細）。{@code detail} は {@link ChangeKind#ATTR} の属性名。節が null の要素〔{@link ChangeKind#SCROLL}・
 * 絞れない {@link ChangeKind#STYLE}〕は全体に効く。追記は同期した O(1)。個々を持ちきれない〔{@link #capacity}〕ときは
 * 個々を捨てて「あふれ」にする〔読み手は個々の変更に頼らず、全体を作り直す側へ退く〕。</p>
 *
 * <p>あふれの境目は文書の大きさとの比（BX-289）: 全体を作り直す費用は文書の節の数に比例するので、件数の定数で切ると、大きな文書ほど境目を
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
    private boolean fOverflow;
    /** 映るものが変わった 3D の窓（{@code <viewport-3d>} の節の番号）。文書の変更の列には混ぜない（{@link #appendViewport}）。 */
    private long[] viewports = new long[4], fViewports = new long[4];
    private int viewportCount, fViewportCount;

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
     * {@code <viewport-3d>}（節の番号 {@code nodeId}）に映るもの（3D の世界・カメラ・仕上げ）が変わった。DOM もスタイルも変わっていないので、文書の変更の列
     * （{@link #frozenNode}・{@link #frozenSize}）には入れず、描き直しの理由としてだけ次のフレームへ渡す
     * （{@link #frozenViewport}）。世界と窓は写しの後の最初の変更だけを知らせるので、同じ窓はふつう 1 フレームに 1 度しか来ない。
     */
    public synchronized void appendViewport(long nodeId) {
        for (int i = 0; i < viewportCount; i++) if (viewports[i] == nodeId) return;
        if (viewportCount == viewports.length) viewports = Arrays.copyOf(viewports, viewportCount * 2);
        viewports[viewportCount++] = nodeId;
    }

    /** 凍結した世代で映るものが変わった 3D の窓の数。 */
    public synchronized int frozenViewportCount() { return fViewportCount; }

    /** 凍結した世代で映るものが変わった {@code i} 番目の窓の節の番号。 */
    public synchronized long frozenViewport(int i) { return fViewports[i]; }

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
        long[] w = fViewports;
        fViewports = viewports;
        fViewportCount = viewportCount;
        viewports = w;
        viewportCount = 0;
        if (count == 0 && !overflow && fCount == 0 && !fOverflow) return epoch;
        Arrays.fill(fNodes, 0, fCount, null); // 前の世代の参照を手放す
        Arrays.fill(fDetails, 0, fCount, null);
        HtmlNode[] n = fNodes; byte[] k = fKinds; String[] d = fDetails;
        fNodes = nodes; fKinds = kinds; fDetails = details;
        nodes = n; kinds = k; details = d;
        fCount = count;
        fOverflow = overflow;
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

    /** 凍結した世代の {@code i} 番目の詳細（{@link ChangeKind#ATTR} の属性名。無ければ null）。 */
    public synchronized String frozenDetail(int i) { return fDetails[i]; }

    /**
     * 凍結の前の追記があるか（次のフレームに仕事があるか。あふれも含む）。ホストが描き直すかを決める唯一の DOM の問い（BX-284。
     * 以前は節の汚れの印を数えていた）。
     */
    public synchronized boolean hasPending() { return overflow || count > 0 || viewportCount > 0; }

    /** 凍結前の追記の数（あふれたときは {@code Integer#MAX_VALUE}）。状態の値を写す側が、足した節をここから探す（{@code ReactiveDomBinder#fill}）。 */
    public synchronized int pendingCount() { return overflow ? Integer.MAX_VALUE : count; }

    /** 凍結前の {@code i} 番目の節（節を絞れない変更は null）。 */
    public synchronized HtmlNode pendingNode(int i) { return nodes[i]; }

    /** 凍結前の {@code i} 番目が、この種別か。 */
    public synchronized boolean pendingIs(int i, ChangeKind kind) { return kinds[i] == kind.ordinal(); }

    /** 凍結前の追記に、この節のこの種別があるか（観測・テスト用。あふれたときは常に true）。 */
    public synchronized boolean pendingHas(HtmlNode node, ChangeKind kind) {
        if (overflow) return true;
        for (int i = 0; i < count; i++) if (nodes[i] == node && kinds[i] == kind.ordinal()) return true;
        return false;
    }

    /**
     * 凍結の前の追記に、種別 {@code kind} 以外の変更があるか（あふれも含む）。CSSOM の問いが、スクロール量だけの変化なら組まずに答える
     * （BX-352）。
     */
    public synchronized boolean pendingOtherThan(ChangeKind kind) {
        if (overflow) return true;
        for (int i = 0; i < count; i++) if (kinds[i] != kind.ordinal()) return true;
        return false;
    }

    /** {@link #pendingAround} が 1 つずつ確かめる追記の数の上限（これより多ければ、当たる変更があるとみなす）。 */
    private static final int AROUND_LIMIT = 64;

    /**
     * 凍結の前の追記に、節 {@code scope} の部分木か祖先の（か、節を絞れない）、種別 {@code except} 以外の変更があるか（あふれも含む）。文書のほかの所の
     * 変更では、{@code scope} の中身の問いのためにフレームを組まない（BX-381）。
     */
    public synchronized boolean pendingAround(HtmlNode scope, ChangeKind except) {
        if (overflow || count > AROUND_LIMIT) return pendingOtherThan(except);
        for (int i = 0; i < count; i++) {
            if (kinds[i] == except.ordinal()) continue;
            HtmlNode n = nodes[i];
            if (n == null || scope.contains(n) || n.contains(scope)) return true;
        }
        return false;
    }

    /** 凍結前の追記の種別の並び（観測・テスト用）。 */
    public synchronized ChangeKind[] pendingKinds() {
        ChangeKind[] all = ChangeKind.values(), out = new ChangeKind[count];
        for (int i = 0; i < count; i++) out[i] = all[kinds[i]];
        return out;
    }
}
