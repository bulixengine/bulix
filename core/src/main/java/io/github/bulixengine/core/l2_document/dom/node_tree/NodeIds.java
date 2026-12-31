package io.github.bulixengine.core.l2_document.dom.node_tree;

import java.util.Arrays;

/**
 * 木 1 つ分の節の番号の空間。節は {@code int} の番号を持ち、ネットワークの鍵（{@code ~番号}）・描画の整数鍵・公開のハンドルに使う。
 *
 * <p><b>番号だけを持つ</b>（BX-198）。木の形の正本は子の並び（{@link ChildList}）、セレクタの足切りは {@link SelectorIndex}、節ごとの状態は節
 * （{@link NodeSlot}）が持つ。</p>
 *
 * <p>領域は 2 つ。{@link #sealStatic()} までに確保した番号は<b>静的領域</b>で、解放してもほかの節へ渡さない（パース順で決まる安定した鍵になる）。
 * その後に確保する番号は<b>動的領域</b>で、解放すると空きリストに戻り再利用される。再利用に回す番号は世代（{@link #generation}）が進む。</p>
 *
 * <p><b>フレームに載った番号はすぐには空かない</b>（BX-386）: 箱の木が番号を読むたびに {@link #reading} で読んだ回が進む。解放した番号を一度でも
 * 読んだ組み立てがあれば、その番号は、載せないフレームが確定する（{@link #committed}）まで待つ。待つ間は、最後の持ち主だった節だけが
 * 取り戻せる（{@link #resume}。世代が同じことで見分ける）。1 つのフレームの中で 1 つの番号は 1 つの節だけを指し、同じフレームで外して戻した節は
 * 同じ番号のままになる。待つ列は番号と回だけを持ち、外した節を生かし続けない。</p>
 *
 * <p>スレッド安全ではない（論理のスレッドが持ち主）。</p>
 */
public final class NodeIds {
    public static final int NONE = -1;
    /** 静的領域の欠番（ほかの節へ渡さない。世代を進めないので、最後の持ち主はいつ戻っても同じ番号になる）。 */
    private static final int STATIC_HOLE = -2;
    /** これ以下は待つ列の中の位置（{@code FIRST_WAITING - 位置}）。 */
    private static final int FIRST_WAITING = -3;

    private int highWater; // 次に新規確保する番号
    private int staticCount; // sealStatic 時点の highWater
    private int live;
    private int freeHead = NONE;
    /** 文書（{@code HtmlDocument}）の木の番号の空間か（{@link NodeRare#ensureRootIds} が文書の根に作るときに立てる。BX-323D）。 */
    boolean document;

    private Object[] owners;
    /** 世代（再利用に回すたびに +1）。 */
    private int[] generation;
    /** 使用中は確保したときの回（{@link #readings}）、空きは空きリストの次、欠番は {@link #STATIC_HOLE}、待つ番号は列の中の位置。 */
    private int[] link;

    /** 番号を読み始めた組み立ての回数と、確定したフレームを組んだ回（差で比べる）。 */
    private int readings, committed;
    /** 待つ番号の列（番号・確保したときの回・解放したときの回）。 */
    private int[] waitingId = NO_INTS, waitingBorn = NO_INTS, waitingLeft = NO_INTS;
    private int waiting;
    private static final int[] NO_INTS = {};

    public NodeIds() {
        this(64);
    }

    public NodeIds(int initialCapacity) {
        int cap = Math.max(16, initialCapacity);
        owners = new Object[cap];
        generation = new int[cap];
        link = new int[cap];
    }

    private void grow() {
        int cap = owners.length * 2;
        owners = Arrays.copyOf(owners, cap);
        generation = Arrays.copyOf(generation, cap);
        link = Arrays.copyOf(link, cap);
    }

    // ------------------------------------------------------------------
    // 確保・解放
    // ------------------------------------------------------------------

    /** 番号を 1 つ確保する。空きリストを優先する。 */
    public int allocate(Object owner) {
        int id;
        if (freeHead != NONE) {
            id = freeHead;
            freeHead = link[id];
        } else {
            if (highWater == owners.length) grow();
            id = highWater++;
        }
        own(id, owner, readings);
        return id;
    }

    private void own(int id, Object owner, int born) {
        owners[id] = owner;
        link[id] = born;
        live++;
    }

    /**
     * 番号を解放する。静的領域の番号は予約したまま空にする。動的領域の番号は、確保してから番号を読んだ組み立てが無ければすぐ再利用に回し、
     * あれば載せないフレームの確定を待つ。
     */
    public void free(int id) {
        if (!isLive(id)) return;
        int born = link[id];
        owners[id] = null;
        live--;
        if (id < staticCount) link[id] = STATIC_HOLE;
        else if (born == readings) recycle(id);
        else await(id, born);
    }

    private void recycle(int id) {
        generation[id]++;
        link[id] = freeHead;
        freeHead = id;
    }

    private void await(int id, int born) {
        if (waiting == waitingId.length) {
            int cap = Math.max(16, waiting * 2);
            waitingId = Arrays.copyOf(waitingId, cap);
            waitingBorn = Arrays.copyOf(waitingBorn, cap);
            waitingLeft = Arrays.copyOf(waitingLeft, cap);
        }
        waitingBorn[waiting] = born;
        waitingLeft[waiting] = readings;
        place(id, waiting++);
    }

    private void place(int id, int at) {
        waitingId[at] = id;
        link[id] = FIRST_WAITING - at;
    }

    /** 待つ列の {@code at} 番目を抜き、末尾の項で埋める（順は意味を持たない）。 */
    private void leaveQueue(int at) {
        int last = --waiting;
        if (at == last) return;
        waitingBorn[at] = waitingBorn[last];
        waitingLeft[at] = waitingLeft[last];
        place(waitingId[last], at);
    }

    /**
     * 解放した番号 {@code id} を、最後の持ち主だった {@code owner} が取り戻す。{@code generation} は確保したときの世代（{@link #generation}）で、
     * 番号がもう再利用に回っていれば取り戻せない。取り戻したか。
     */
    boolean resume(int id, int generation, Object owner) {
        if (!reserved(id, generation)) return false;
        int at = FIRST_WAITING - link[id];
        int born = readings; // 静的領域の番号は待たないので、回は使わない
        if (at >= 0) {
            born = waitingBorn[at];
            leaveQueue(at);
        }
        own(id, owner, born);
        return true;
    }

    /** 番号 {@code id} が、世代 {@code generation} の最後の持ち主のために空けてあるか。 */
    boolean reserved(int id, int generation) {
        return id >= 0 && id < highWater && owners[id] == null && link[id] <= STATIC_HOLE && this.generation[id] == generation;
    }

    // ------------------------------------------------------------------
    // 番号を読む組み立てと、フレームの確定
    // ------------------------------------------------------------------

    /** 箱の木が、この空間の番号を読み始める。 */
    public void reading() {
        readings++;
        release();
    }

    /** 番号を読んだ組み立ての回（{@link #committed} へ渡す）。 */
    public int readings() { return readings; }

    /** {@code reading} 回目の組み立てが読んだ番号のフレームが確定した（前に確定したフレームと入れ替わった）。 */
    public void committed(int reading) {
        committed = reading;
        release();
    }

    /**
     * 待つ番号のうち、確定したフレームに載っていないものを再利用に回す: 解放した後に組んだフレームが確定したか、確定したフレームを組んだ後に確保して
     * いて（どの確定したフレームにも載っていない）解放した後にもう組み直した。
     */
    private void release() {
        for (int i = waiting - 1; i >= 0; i--) {
            int left = waitingLeft[i];
            if (committed - left <= 0 && (committed - waitingBorn[i] > 0 || readings - left <= 0)) continue;
            int id = waitingId[i];
            leaveQueue(i);
            recycle(id);
        }
    }

    /** 確定を待っている番号の数。 */
    public int waitingCount() { return waiting; }

    // ------------------------------------------------------------------
    // 番号の振り直し
    // ------------------------------------------------------------------

    /**
     * 外から受け取った番号（ネットワーク越しの文書など）をそのまま確保する。{@link #reset} の直後から、
     * {@link #finishRestore} までの間だけ使う。途中の飛び番号は欠番になる。
     */
    public void restore(int id, Object owner) {
        if (id < 0 || owner == null) throw new IllegalArgumentException("id=" + id);
        while (id >= owners.length) grow();
        if (id < highWater && owners[id] != null) throw new IllegalStateException("番号が重複: " + id);
        for (int i = highWater; i < id; i++) link[i] = STATIC_HOLE;
        if (id >= highWater) highWater = id + 1;
        own(id, owner, readings);
    }

    /** {@link #restore} を終える。{@code staticCount} 未満の欠番は予約のまま、それ以上の欠番は空きリストへ。 */
    public void finishRestore(int staticCountValue) {
        staticCount = Math.min(staticCountValue, highWater);
        freeHead = NONE;
        for (int i = highWater - 1; i >= staticCount; i--) {
            if (owners[i] == null) {
                link[i] = freeHead;
                freeHead = i;
            }
        }
    }

    /** ここまでに確保した番号を静的領域として閉じる。 */
    public void sealStatic() {
        staticCount = highWater;
    }

    /** 全ての番号を捨てて初期状態へ戻す（世代が全体で進むので、前の番号は誰も取り戻せない）。 */
    public void reset() {
        for (int i = 0; i < highWater; i++) {
            owners[i] = null;
            generation[i]++;
        }
        highWater = 0;
        staticCount = 0;
        live = 0;
        waiting = 0;
        freeHead = NONE;
    }

    public boolean isLive(int id) {
        return id >= 0 && id < highWater && owners[id] != null;
    }

    public Object owner(int id) {
        return id >= 0 && id < highWater ? owners[id] : null;
    }

    public int capacity() { return owners.length; }
    public int highWater() { return highWater; }
    public int staticCount() { return staticCount; }
    public int liveCount() { return live; }
    public int generation(int id) { return generation[id]; }
}
