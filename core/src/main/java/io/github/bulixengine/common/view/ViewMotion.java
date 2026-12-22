package io.github.bulixengine.common.view;

import io.github.bulixengine.core.box.StackingMotion;
import io.github.bulixengine.core.css.MotionCurve;
import io.github.bulixengine.core.css.MotionTable;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.MotionFrame;

/**
 * 補間の表（{@link MotionTable}。書き手 {@code StyleAnimator} の 1 つが公開する。M9-4 ⑦）から、時刻ごとの property tree の動いている値
 * （{@link MotionFrame}）と走っている補間の重ねの文脈（{@link StackingMotion}）を作る、ビューの論理の側の読み口。補間の状態は持たない。
 *
 * <p>作った値は、公開した表（下書きでない）が同じ実体で、答えの変わりうる時刻の前なら使い回す（鍵は表の {@code ==}・シーンの根の
 * {@code ==}・時刻の窓。1 層のメモ）。
 * 作り直しても同じ曲線の組なら前の実体を返す（描く側・当たり判定の変形の木を作り直させない）。論理のスレッドから呼ぶ（表の節の番号を読む）。
 * 1 回だけのフレームは記憶を持たない {@link #frameAt}・{@link #stackingAt} を使う。</p>
 */
final class ViewMotion {
    private MotionTable frameTable;
    private Object frameRoot;
    private double frameFrom = Double.POSITIVE_INFINITY, frameUntil = Double.NEGATIVE_INFINITY;
    private MotionFrame frame = MotionFrame.NONE;

    private MotionTable stackingTable;
    private double stackingFrom = Double.POSITIVE_INFINITY, stackingUntil = Double.NEGATIVE_INFINITY;
    private StackingMotion stacking = StackingMotion.NONE;

    private int[] keys = new int[8];
    private MotionCurve[] curves = new MotionCurve[8];
    private HtmlNode[] nodes = new HtmlNode[8];

    /**
     * 表 {@code table} の時刻 {@code now} の動いている値（{@code sceneRoot} は今のシーンの根。シーンが別の実体になったら、文書から外れた節を
     * 落とすために作り直す）。
     */
    MotionFrame frame(MotionTable table, Object sceneRoot, double now) {
        if (!table.draft() && table == frameTable && sceneRoot == frameRoot && now >= frameFrom && now < frameUntil) return frame;
        grow(table.channelCount());
        int n = table.channelsAt(now, keys, curves);
        boolean same = n == frame.size();
        for (int i = 0; i < n && same; i++) same = frame.keyAt(i) == keys[i] && frame.curveAt(i) == curves[i];
        if (!same) frame = MotionFrame.of(keys, curves, n);
        java.util.Arrays.fill(curves, 0, n, null);
        frameTable = table;
        frameRoot = sceneRoot;
        frameFrom = now;
        frameUntil = table.channelsChangeAfter(now);
        return frame;
    }

    /** 表 {@code table} の時刻 {@code now} の走っている補間の重ねの文脈（M3g-7）。同じ集合なら前の実体。 */
    StackingMotion stacking(MotionTable table, double now) {
        if (!table.draft() && table == stackingTable && now >= stackingFrom && now < stackingUntil) return stacking;
        grow(table.channelCount());
        int n = table.stackingAt(now, keys, nodes);
        stacking = StackingMotion.of(keys, nodes, n, stacking);
        java.util.Arrays.fill(nodes, 0, n, null);
        stackingTable = table;
        stackingFrom = now;
        stackingUntil = table.stackingChangeAfter(now);
        return stacking;
    }

    /** 全部忘れる（文書を捨てたとき）。 */
    void clear() {
        frameTable = stackingTable = null;
        frameRoot = null;
        frame = MotionFrame.NONE;
        stacking = StackingMotion.NONE;
        frameFrom = stackingFrom = Double.POSITIVE_INFINITY;
        frameUntil = stackingUntil = Double.NEGATIVE_INFINITY;
    }

    private void grow(int n) {
        if (keys.length >= n) return;
        int cap = Math.max(n, keys.length * 2);
        keys = new int[cap];
        curves = new MotionCurve[cap];
        nodes = new HtmlNode[cap];
    }

    /** 表 {@code table} の時刻 {@code now} の動いている値（記憶を持たない。1 回だけのフレーム）。 */
    static MotionFrame frameAt(MotionTable table, double now) {
        int n = table.channelCount();
        if (n == 0) return MotionFrame.NONE;
        int[] k = new int[n];
        MotionCurve[] c = new MotionCurve[n];
        return MotionFrame.of(k, c, table.channelsAt(now, k, c));
    }

    /** 表 {@code table} の時刻 {@code now} の走っている補間の重ねの文脈（記憶を持たない。1 回だけのフレーム）。 */
    static StackingMotion stackingAt(MotionTable table, double now) {
        int n = table.channelCount();
        if (n == 0) return StackingMotion.NONE;
        int[] k = new int[n];
        HtmlNode[] ns = new HtmlNode[n];
        return StackingMotion.of(k, ns, table.stackingAt(now, k, ns), null);
    }
}
