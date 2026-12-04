package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.Arrays;

/**
 * property tree の動いている値（M3d-5・M3d-6。計画書 §3.5a）: 節ごとの、論理の側（{@code StyleMotion}）がスタイルの変化から作った不変の曲線
 * （{@link MotionCurve}）。動いている（遅延の間を含む）か、終わった後も目標と違う値に止まる（キーフレームの
 * {@code animation-fill-mode: forwards}）節だけを持ち、ほかの節は層の静的な値のまま。
 *
 * <p>1 つの節の曲線は 1 本で、節の錨（変形・不透明度）と部品（背景色・文字色）が同じ曲線を引く（CSS の遷移は要素ごと）。transform の木
 * （{@link TransformTree}）と effect（不透明度）の値もこの 1 つ。読み手（走査器・当たり判定・CSSOM）は自分の時刻で曲線を引く。作った後は変えない
 * （スレッドをまたいで読んでよい）。</p>
 *
 * <p><b>鍵</b>（{@link #keyOf}）: 要素は節の番号、疑似要素は持ち主の番号に印（{@link #BEFORE}・{@link #AFTER}）を足した数。</p>
 */
public final class MotionFrame {
    /** 疑似要素の鍵の印（持ち主の節の番号に足す）。 */
    public static final int BEFORE = 1 << 30, AFTER = 1 << 29;
    private static final int HANDLE_MASK = AFTER - 1;
    private static final int[] NO_INTS = new int[0];

    /** 動いている節の無い値。 */
    public static final MotionFrame NONE = new MotionFrame(NO_INTS, new MotionCurve[0]);

    private final int[] keys;
    private final MotionCurve[] curves;

    private MotionFrame(int[] keys, MotionCurve[] curves) {
        this.keys = keys;
        this.curves = curves;
    }

    /** 鍵の昇順で重なりの無い列（先頭の {@code n} 個）から作る（配列は写す）。 */
    public static MotionFrame of(int[] keys, MotionCurve[] curves, int n) {
        return n == 0 ? NONE : new MotionFrame(Arrays.copyOf(keys, n), Arrays.copyOf(curves, n));
    }

    /** 要素 {@code handle}（節の番号）の疑似要素の鍵（{@code pseudo} は {@code StyleMotionLog} の種類: 0 要素・1 before・2 after）。 */
    public static int keyOf(int handle, int pseudo) {
        if (handle <= 0 || handle > HANDLE_MASK) return 0;
        return pseudo == 1 ? handle | BEFORE : pseudo == 2 ? handle | AFTER : handle;
    }

    /**
     * シーンの層の節 {@code node} の鍵（無ければ 0）。疑似要素の層の節は持ち主の下の仮想の節で、ID の終わり（{@code _before}・{@code _after}）で
     * 種類が分かる（{@code SceneNodes#nodeOf}）。
     */
    public static int keyOf(HtmlNode node) {
        if (node == null) return 0;
        if (!node.isPseudoNode()) return keyOf(node.paintHandle(), 0);
        HtmlNode owner = node.parent();
        String id = node.key();
        if (owner == null || id == null) return 0;
        return id.endsWith("_before") ? keyOf(owner.paintHandle(), 1) : id.endsWith("_after") ? keyOf(owner.paintHandle(), 2) : 0;
    }

    /** 鍵 {@code key} の（疑似要素なら持ち主の）節の番号。 */
    public static int handleOf(int key) {
        return key & HANDLE_MASK;
    }

    /** 曲線が 1 つも無いか。 */
    public boolean isEmpty() {
        return keys.length == 0;
    }

    /** 曲線の数。 */
    public int size() {
        return keys.length;
    }

    /** 鍵 {@code key} の曲線（無ければ null）。 */
    public MotionCurve curve(int key) {
        if (key == 0 || keys.length == 0) return null;
        int i = Arrays.binarySearch(keys, key);
        return i >= 0 ? curves[i] : null;
    }

    /** 時刻 {@code now} に動いている曲線があるか。 */
    public boolean activeAt(long now) {
        for (MotionCurve c : curves) if (c.activeAt(now)) return true;
        return false;
    }

    /**
     * 時刻 {@code now} に動いている節の番号（昇順・重なり無し。疑似要素は持ち主）。カリングで飛ばさない節（{@link MovingLayers}）に使う。
     * 無ければ空の配列。
     */
    public int[] movingNodes(long now) {
        return handles(now, true);
    }

    /** 曲線を持つ節の番号（昇順・重なり無し。疑似要素は持ち主）。 */
    public int[] nodes() {
        return handles(0L, false);
    }

    private int[] handles(long now, boolean activeOnly) {
        if (keys.length == 0) return NO_INTS;
        int[] out = new int[keys.length];
        int k = 0;
        for (int i = 0; i < keys.length; i++) {
            if (activeOnly && !curves[i].activeAt(now)) continue;
            out[k++] = handleOf(keys[i]);
        }
        if (k == 0) return NO_INTS;
        Arrays.sort(out, 0, k);
        int u = 1;
        for (int i = 1; i < k; i++) if (out[i] != out[u - 1]) out[u++] = out[i];
        return u == out.length ? out : Arrays.copyOf(out, u);
    }

}
