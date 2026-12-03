package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1 つのビュー（セッション）の補間の状態（{@link CssAnimator.AnimState}）を、<b>節ごと</b>に持つ表（M3b-4b-2）。
 *
 * <p>CSS の遷移は要素ごとなので、状態は節の番号（{@link PaintKeys#nodeHandleOf} で項目の鍵から引く）ごとにまとめ、その中で部品
 * （項目の ID。背景・枠線・文字の断片など）ごとに持つ。部品の鍵（{@code 節 << 16 | 部品}）は項目ごとに一意でない（キャンバスの背景と
 * body の背景が同じ鍵、背景のタイルは 16 枚を超えると折り返す）ので、節の中では項目の ID で引く。節を持たない項目（文字列から作った鍵）は
 * 番号 0 の節にまとめる。</p>
 *
 * <p>後片付けは実時間でなく印で行う（{@link #retainNodes}）: シーンの構造が変わったとき、走査がたどった節に印を付け、印の無い節の状態を
 * まとめて捨てる。状態の寿命は「節が列にある間」で、節が残る限り、いったん消えた部品の状態も残る（同じ部品が戻ったときに遷移が続く）。</p>
 *
 * <p><b>動いている節</b>（M3b-4.26）: 補間が始まった（目標が変わった・キーフレームを持つ）節を印の表に入れ、{@link #liveNodes} が時刻で
 * 終わったものを外して答える。描くフレームのカリングと当たり判定は、宣言でなくこの節から根までを飛ばさない（{@code MovingLayers}）。
 * 費用は動いている節の数に比例する。</p>
 *
 * <p>表は 2 つある（M3d-5）: 項目（背景・枠線・文字の色）の表は描画の側の走査器が、節の錨（変形・不透明度）の表は論理の側の
 * {@link AnchorMotion} が書く。どちらも 1 つの側だけが書き、もう一方の側は表を読まずに不変の曲線（{@link com.nishiyu.enderframelib.core.paint.scene.MotionCurve}）
 * を読む。</p>
 */
public final class AnimationStates {
    /** 1 つの節の部品ごとの状態。部品は数個なので、線形に探す。 */
    private static final class NodeStates {
        String[] ids = new String[2];
        CssAnimator.AnimState[] states = new CssAnimator.AnimState[2];
        int size;
        int mark;
        /** 部品のどれかが補間を宣言した（目標が変わると補間が始まる。見えない間も、シーンに節がある限り残す。{@link #retainNodes}）。 */
        boolean declared;

        boolean activeAt(long now) {
            for (int i = 0; i < size; i++) if (states[i].isActiveAt(now)) return true;
            return false;
        }

        /** 部品 {@code el} の状態（ID を作らずに比べる）。 */
        CssAnimator.AnimState get(PaintItem el) {
            for (int i = 0; i < size; i++) if (el.idIs(ids[i]) || (ids[i].isEmpty() && el.id() == null)) return states[i];
            return null;
        }

        CssAnimator.AnimState get(String id) {
            for (int i = 0; i < size; i++) {
                String k = ids[i];
                if (k == id || k.equals(id)) return states[i];
            }
            return null;
        }

        void put(String id, CssAnimator.AnimState st) {
            if (size == ids.length) {
                ids = java.util.Arrays.copyOf(ids, size * 2);
                states = java.util.Arrays.copyOf(states, size * 2);
            }
            ids[size] = id;
            states[size] = st;
            size++;
        }
    }

    private static final int[] NO_INTS = new int[0];

    private final Int2ObjectOpenHashMap<NodeStates> byNode = new Int2ObjectOpenHashMap<>();
    /** 補間が始まった節（{@link #liveNodes} が終わったものを外す）。 */
    private final IntOpenHashSet live = new IntOpenHashSet();
    private int sweepMark;
    private int stateCount;
    /** 状態を作る・目標を替える・捨てるたびに進む（{@link AnchorMotion} が動いている値を作り直すかを決める）。 */
    private long version;

    /** 項目 {@code el} の持ち主の節の番号（文字列から作った鍵・鍵の無い項目は 0）。 */
    static int nodeOf(PaintItem el) {
        long key = el.key();
        return key == 0L || (key & PaintKeys.STRING_KEY_BIT) != 0 ? 0 : PaintKeys.nodeHandleOf(key);
    }

    private static String partOf(PaintItem el) {
        String id = el.id();
        return id != null ? id : "";
    }

    /** 状態が 1 つも無いか。 */
    public synchronized boolean isEmpty() {
        return stateCount == 0;
    }

    /** 状態の数（診断・テスト用）。 */
    public synchronized int size() {
        return stateCount;
    }

    /** 状態を持つ節の数（診断・テスト用。節を持たない項目の置き場も 1 つと数える）。 */
    public synchronized int nodeCount() {
        return byNode.size();
    }

    /** 項目 {@code el} の状態。無ければ null（作らない）。 */
    public synchronized CssAnimator.AnimState peek(PaintItem el) {
        NodeStates ns = byNode.get(nodeOf(el));
        return ns != null ? ns.get(el) : null;
    }

    /** 節 {@code nodeHandle} の部品 {@code id} の状態。無ければ null（作らない）。当たり判定が節の錨（部品の ID は節の鍵）を引く。 */
    public synchronized CssAnimator.AnimState peek(int nodeHandle, String id) {
        NodeStates ns = byNode.get(Math.max(0, nodeHandle));
        return ns != null && id != null ? ns.get(id) : null;
    }

    /** 項目 {@code el} の状態。無ければ時刻 {@code now} の目標で作る（目標の更新は {@link CssAnimator#stateFor}）。 */
    synchronized CssAnimator.AnimState getOrCreate(PaintItem el, long now) {
        int node = nodeOf(el);
        NodeStates ns = byNode.get(node);
        if (ns == null) {
            ns = new NodeStates();
            ns.mark = sweepMark;
            byNode.put(node, ns);
        }
        CssAnimator.AnimState st = ns.get(el);
        if (st == null) {
            if (declares(el)) ns.declared = true;
            st = new CssAnimator.AnimState(el, now);
            ns.put(partOf(el), st); // 部品の ID は状態を作るときだけ組む
            stateCount++;
            if (st.animated()) live.add(node);
            version++;
        }
        return st;
    }

    private static boolean declares(PaintItem el) {
        return el.transitionDuration() > 0 || (el.animDef() != null && !el.animDef().isEmpty());
    }

    /** 項目 {@code el} の目標が変わった（{@link CssAnimator#stateFor}）: 補間を宣言していれば印を付け、補間が始まれば動いている節に入れる。 */
    synchronized void targetChanged(PaintItem el, boolean started) {
        int node = nodeOf(el);
        if (declares(el)) {
            NodeStates ns = byNode.get(node);
            if (ns != null) ns.declared = true;
        }
        if (started) live.add(node);
        version++;
    }

    /**
     * 時刻 {@code now} に補間が動いている節の番号（M3b-4.26。終わった節は表から外す。節を持たない項目の置き場 0 は返さない）。
     * 動いている節が無ければ空の配列。
     */
    public synchronized int[] liveNodes(long now) {
        if (live.isEmpty()) return NO_INTS;
        int[] out = new int[live.size()];
        int n = 0;
        for (IntIterator it = live.iterator(); it.hasNext(); ) {
            int node = it.nextInt();
            NodeStates ns = byNode.get(node);
            if (ns == null || !ns.activeAt(now)) {
                it.remove();
                continue;
            }
            if (node > 0) out[n++] = node;
        }
        return n == out.length ? out : java.util.Arrays.copyOf(out, n);
    }

    /**
     * 節の番号 {@code nodes}（先頭の {@code n} 個。走査がたどった節）の状態だけを残し、他の節の状態を捨てる（シーンが別の実体になったフレームで
     * 走査器が呼ぶ。M3b-4.24b。実時間は見ない）。補間を宣言した節は、たどらなくても {@code present} が真なら残す（M3b-4.26。カリングで飛ばした
     * 見えない節が、後で目標の変化から補間を始められるように。null なら残さない）。問うのは印の無い宣言のある節だけで、番号ごとに問わず
     * まとめて 1 度問う（M3b-4.27b。シーンは節から層を引く索引を持たない）。
     */
    /** {@link #retainNodes} の作業用の列（1 回の呼び出しの間だけ意味を持つ）。 */
    private int[] askedScratch = NO_INTS;
    private boolean[] keptScratch = new boolean[0];

    public synchronized void retainNodes(int[] nodes, int n, Presence present) {
        if (byNode.isEmpty()) return;
        int mark = ++sweepMark;
        for (int i = 0; i < n; i++) {
            NodeStates ns = byNode.get(nodes[i]);
            if (ns != null) ns.mark = mark;
        }
        int[] asked = askedScratch; // 作業用の列は使い回す（シーンが変わるたびに作らない）
        boolean[] kept = null;
        int an = 0;
        if (present != null) {
            for (var it = Int2ObjectMaps.fastIterator(byNode); it.hasNext(); ) {
                var e = it.next();
                NodeStates ns = e.getValue();
                if (ns.mark == mark || !ns.declared || e.getIntKey() <= 0) continue;
                if (an == asked.length) asked = askedScratch = java.util.Arrays.copyOf(asked, Math.max(16, an * 2));
                asked[an++] = e.getIntKey();
            }
            if (an > 0) {
                java.util.Arrays.sort(asked, 0, an);
                if (keptScratch.length < an) keptScratch = new boolean[asked.length];
                kept = keptScratch;
                java.util.Arrays.fill(kept, 0, an, false);
                present.mark(asked, an, kept);
            }
        }
        for (var it = Int2ObjectMaps.fastIterator(byNode); it.hasNext(); ) {
            var e = it.next();
            NodeStates ns = e.getValue();
            if (ns.mark == mark) continue;
            if (kept != null && ns.declared) {
                int at = java.util.Arrays.binarySearch(asked, 0, an, e.getIntKey());
                if (at >= 0 && kept[at]) continue;
            }
            stateCount -= ns.size;
            live.remove(e.getIntKey());
            it.remove();
            version++;
        }
    }

    /**
     * 節がシーンにあるかを問う口（{@code DisplayScene#markPresent} の形。M3b-4.27b）: 昇順で重なりの無い番号 {@code ids}（先頭の {@code n} 個）の
     * うちシーンにあるものの {@code present}（同じ位置）を真にする。
     */
    @FunctionalInterface
    public interface Presence {
        void mark(int[] ids, int n, boolean[] present);
    }

    /** {@link #retainNodes(int[], int, Presence)} の、たどった節だけを残す版。 */
    public void retainNodes(int[] nodes, int n) {
        retainNodes(nodes, n, null);
    }

    /** 全部捨てる（セッションを閉じたとき）。 */
    public synchronized void clear() {
        byNode.clear();
        live.clear();
        stateCount = 0;
        version++;
    }

    /** 状態を作る・目標を替える・捨てるたびに進む数。 */
    synchronized long version() {
        return version;
    }

    /** 節 {@code node} の部品ごとの状態を {@code visit} へ渡す（無ければ何もしない）。 */
    synchronized void forEachState(int node, PartVisitor visit) {
        NodeStates ns = byNode.get(node);
        if (ns == null) return;
        for (int i = 0; i < ns.size; i++) visit.part(ns.ids[i], ns.states[i]);
    }

    /** 節の部品の状態の受け手（{@link #forEachState}）。 */
    @FunctionalInterface
    interface PartVisitor {
        void part(String id, CssAnimator.AnimState state);
    }

    /** 診断用: 節ごとの部品の ID（テストが状態の置き場所を確かめる）。 */
    synchronized Map<Integer, List<String>> partsByNode() {
        Map<Integer, List<String>> out = new HashMap<>();
        for (var e : byNode.int2ObjectEntrySet()) {
            NodeStates ns = e.getValue();
            out.put(e.getIntKey(), List.of(java.util.Arrays.copyOf(ns.ids, ns.size)));
        }
        return out;
    }
}
