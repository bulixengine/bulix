package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.scene.DisplayScene;
import com.nishiyu.enderframelib.core.paint.scene.DrawOps;
import com.nishiyu.enderframelib.core.paint.scene.MotionCurve;
import com.nishiyu.enderframelib.core.paint.scene.MotionFrame;
import com.nishiyu.enderframelib.core.paint.scene.OpItem;
import com.nishiyu.enderframelib.core.paint.scene.SceneChunk;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;

import java.util.Arrays;

/**
 * 節の錨（変形・不透明度を子孫へ渡す箱・スクロールの中身・つまみ）の補間を進める<b>論理の側</b>の口（M3d-5。計画書 §3.5a）: シーンが別の実体に
 * なったフレームで、前のシーンと違う実体の層のうち、補間を宣言した部分木と曲線を持つ節を含む部分木だけをたどり、層に記録した命令の錨
 * （{@link DrawOps} の錨の記録）から目標を補間の状態に渡す。結果は property tree の動いている値（{@link MotionFrame}。錨ごとの不変の曲線）として
 * 渡し、走査器（描画の側）・当たり判定・CSSOM はそれを自分の時刻で引く。
 *
 * <p>目標（変形・不透明度・色・補間の指定・部品の ID）は錨の記録と層の節だけで決まり、置く位置・クリップ・親の錨は要らないので、走査器
 * （{@link SceneTraversal}。箱を置き項目を組む）を通さない。前と同じ実体の層とチャンクの下は目標が変わらないので下りない（費用はシーンの変化に
 * 比例する）。以前は走査器が描くときに錨の目標の変化を見つけて補間を始め、当たり判定と CSSOM はその表（描画の側が書く可変の状態）を読んでいた。
 * いまは錨の表を書くのはここだけで、描画の側は錨の表を読まない（項目〈背景・枠線・文字〉の色の補間は描画の側の表に残る）。</p>
 *
 * <p>同じシーンのフレームは、動いている値（表の版）か止まる時刻が変わったときだけ作り直し、それ以外は前の値をそのまま返す。1 つのビューに 1 つ。
 * スレッドセーフではない（論理の側の 1 本のスレッドから呼ぶ）。</p>
 */
public final class AnchorMotion {
    private static final int[] NO_NODES = new int[0];

    private final AnimationStates states = new AnimationStates();
    /** 終わった後も目標と違う値に止まる錨を持つ節（{@link MotionCurve#holdsAfterEnd}。動いている節の表からは外れる）。 */
    private final IntOpenHashSet held = new IntOpenHashSet();
    private final DrawOps.Cursor cursor = new DrawOps.Cursor();
    /** 錨の記録を読む作業用の項目（目標を渡した後は持たない）。 */
    private final OpItem anchor = new OpItem();
    /** 目標を渡し終えたシーンの根。 */
    private SceneLayer drivenRoot;
    private MotionFrame frame = MotionFrame.NONE;
    private long frameVersion = -1L;
    /** 今の値の錨のうち、いちばん早く止まる時刻（過ぎたら作り直す）。 */
    private long nextEnd = Long.MAX_VALUE;

    /** 1 回のたどりの作業用: 時刻・たどった錨の節・曲線を持つ節（昇順）。 */
    private long driveNow;
    private int[] touched = new int[64];
    private int touchedN;
    private int[] curved = NO_NODES;

    /**
     * シーン {@code sc} の時刻 {@code now} の動いている値。シーンが前と別の実体なら、前と違う実体の層の錨の目標を先に渡す（目標が変わった錨は
     * 時刻 {@code now} に補間を始める）。
     */
    public MotionFrame advance(DisplayScene sc, long now) {
        if (sc == null) return frame;
        if (sc.root != drivenRoot) driveChanged(sc, now);
        if (states.version() != frameVersion || now >= nextEnd) rebuild(now);
        return frame;
    }

    /** 直近の動いている値。 */
    public MotionFrame frame() {
        return frame;
    }

    /** 時刻 {@code now} に動いている錨があるか（ホストが次のフレームを描くかを決める）。 */
    public boolean activeAt(long now) {
        return states.liveNodes(now).length > 0;
    }

    /** 錨の状態の数（診断・テスト用）。 */
    public int size() {
        return states.size();
    }

    /** 全部捨てる（文書を捨てたとき）。次の {@link #advance} はシーンを初めて見たものとして目標を渡す。 */
    public void clear() {
        states.clear();
        held.clear();
        drivenRoot = null;
        frame = MotionFrame.NONE;
        frameVersion = -1L;
        nextEnd = Long.MAX_VALUE;
    }

    private void driveChanged(DisplayScene sc, long now) {
        driveNow = now;
        touchedN = 0;
        curved = frame.nodes(); // 曲線を持つ錨の節は、宣言が消えても目標を渡し直す
        try {
            drive(sc.root, drivenRoot);
            states.retainNodes(touched, touchedN, sc::markPresent); // たどった節と、宣言がありシーンに残る節だけを残す
        } finally {
            if (touched.length > 1024) touched = new int[64];
            curved = NO_NODES;
        }
        drivenRoot = sc.root;
    }

    /**
     * 層 {@code l}（前のシーンで対にした層 {@code prev}。無ければ null）の錨の目標を渡し、その下の、前と違う実体のチャンクのうち補間を宣言したか
     * 曲線を持つ節を含むものへ下りる。対にする規則は走査器と同じ（{@link WalkMotion#pair}）。前と同じ実体の層は下を含めて目標が変わらない。
     */
    private void drive(SceneLayer l, SceneLayer prev) {
        if (l == prev) return;
        DrawOps ops = l.ops();
        if (!ops.isEmpty()) driveAnchors(ops, l.node != null ? l.node.key() : null);
        SceneChunk[] cs = l.children.chunks;
        SceneChunk[] pcs = prev != null ? prev.children.chunks : null;
        for (int k = 0; k < cs.length; k++) {
            SceneChunk c = cs[k];
            SceneChunk pc = pcs != null && k < pcs.length ? pcs[k] : null;
            if (c == pc || (!c.declaresMotion && !holdsCurve(c.nodeLo, c.nodeHi))) continue;
            SceneLayer[] ls = c.layers; // 窓の外の組んでいないチャンクは層が無い（組むのは描く範囲にかかったとき。M3d-1）
            for (int i = 0; i < ls.length; i++) drive(ls[i], WalkMotion.ALL_DECLARED.pair(pc, c, i, ls[i]));
        }
    }

    /** 命令の列の錨の記録を読み、補間を宣言した錨と、前に状態を作った錨（宣言が消えたら目標へ止める）の目標を渡す。 */
    private void driveAnchors(DrawOps ops, String owner) {
        DrawOps.Cursor c = cursor.reset(ops);
        while (c.nextEntry()) {
            if (!c.isAnchor()) continue;
            c.load(anchor);
            // 部品の ID は層の節と記録の鍵から組む（走査器が錨を組むときと同じ。位置は目標に関わらない）
            anchor.place(0, 0, Math.round(c.w()), Math.round(c.h()), null, null, 0f, 0f, 0, 0, null, owner);
            int node = AnimationStates.nodeOf(anchor);
            if (touchedN == touched.length) touched = Arrays.copyOf(touched, touchedN * 2);
            touched[touchedN++] = node;
            if (declares(anchor) || states.peek(anchor) != null) CssAnimator.stateFor(states, anchor, driveNow);
        }
    }

    /** 節の番号の範囲 {@code [lo, hi]} に、曲線を持つ錨の節があるか。 */
    private boolean holdsCurve(int lo, int hi) {
        if (lo > hi || curved.length == 0) return false;
        int i = Arrays.binarySearch(curved, lo);
        if (i < 0) i = -i - 1;
        return i < curved.length && curved[i] <= hi;
    }

    /** 動いている錨と止まった値を持つ錨から、今の値を作り直す（動いている値が変わったときだけ。作業用の列は使い回す）。 */
    private void rebuild(long now) {
        int[] live = states.liveNodes(now); // 止まった節は表から外れる
        int[] prev = frame.nodes();
        int n = 0, need = live.length + prev.length + held.size();
        if (candidates.length < need) candidates = new int[Math.max(need, candidates.length * 2)];
        for (int node : live) candidates[n++] = node;
        for (int node : prev) candidates[n++] = node;
        for (var it = held.iterator(); it.hasNext(); ) candidates[n++] = it.nextInt();
        Arrays.sort(candidates, 0, n);
        MotionFrame.Builder b = new MotionFrame.Builder();
        collect.begin(b, now);
        for (int i = 0; i < n; i++) {
            int node = candidates[i];
            if (i > 0 && candidates[i - 1] == node) continue;
            collect.node = node;
            collect.holds = false;
            states.forEachState(node, collect);
            if (collect.holds) held.add(node);
            else held.remove(node);
        }
        collect.end();
        frame = b.build();
        frameVersion = states.version();
        nextEnd = frame.nextEndAfter(now);
    }

    /** 作り直す節の候補の作業用の列。 */
    private int[] candidates = NO_NODES;
    private final Collect collect = new Collect();

    /** 節の部品の曲線のうち、動いているものと止まった値を持つものを動いている値に足す受け手（使い回す）。 */
    private static final class Collect implements AnimationStates.PartVisitor {
        private MotionFrame.Builder out;
        private long now;
        int node;
        boolean holds;

        void begin(MotionFrame.Builder out, long now) {
            this.out = out;
            this.now = now;
        }

        void end() {
            out = null;
        }

        @Override
        public void part(String id, CssAnimator.AnimState st) {
            MotionCurve c = st.curve();
            if (c == null) return;
            boolean active = c.activeAt(now);
            if (!active && !c.holdsAfterEnd()) return;
            out.add(node, id, c);
            if (!active) holds = true;
        }
    }

    private static boolean declares(PaintItem el) {
        return el.transitionDuration() > 0 || (el.animDef() != null && !el.animDef().isEmpty());
    }
}
