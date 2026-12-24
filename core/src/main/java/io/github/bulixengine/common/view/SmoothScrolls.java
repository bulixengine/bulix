package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.node.HtmlNode;
import java.util.ArrayList;
import java.util.Iterator;
import org.jetbrains.annotations.Nullable;

/**
 * 減速して近づけるスクロール（ホイール・アンカーへの移動・{@code scroll-behavior: smooth} の箱へのプログラムからのスクロール）。
 * 文書ごとに 1 つ（{@link EngineView#smoothScrolls}）で、ビューの時刻で毎フレーム進める（{@link EngineView#flushInvalidation} が
 * {@link #advanceTo} を呼ぶので、どのホストでも同じに動く）。目標は整数の px に揃え、途中の値も整数の px にする。
 */
public final class SmoothScrolls {

    private final ScrollState scroll;
    private final Runnable onMoved;
    /** 動かしている最中の箱と、その目標 {x, y}。 */
    private record Moving(HtmlNode node, float[] target) { }

    /** 動かしている最中の箱（1 度に数個。着いたか、文書から外れたら抜く）。 */
    private final ArrayList<Moving> moving = new ArrayList<>(2);
    /** 直前に進めた時刻（まだ進めていなければ {@link Double#NEGATIVE_INFINITY}。時刻 0 も正しい時刻なので 0 を「まだ」の印にしない）。 */
    private double lastMs = Double.NEGATIVE_INFINITY;

    /** @param onMoved スクロール量を動かしたときに呼ぶ（位置の決め直しと描き直しを求める） */
    SmoothScrolls(ScrollState scroll, Runnable onMoved) {
        this.scroll = scroll;
        this.onMoved = onMoved;
    }

    /** 動かしている最中の箱が無いか。 */
    public boolean isEmpty() {
        return moving.isEmpty();
    }

    /** その箱の目標（動かしていなければ null）。続けて回したホイールは、今の位置ではなくこの目標から積む。 */
    @Nullable
    public float[] target(HtmlNode node) {
        for (int i = 0, n = moving.size(); i < n; i++) if (moving.get(i).node == node) return moving.get(i).target;
        return null;
    }

    /** 目標を置く（整数の px に揃えて {@code 0..max} に収める）。 */
    public void scrollTo(HtmlNode node, float x, float y, float maxX, float maxY) {
        float[] t = target(node);
        if (t == null) moving.add(new Moving(node, t = new float[2]));
        t[0] = snap(clamp(x, maxX), maxX);
        t[1] = snap(clamp(y, maxY), maxY);
    }

    /** その箱の目標を捨てる（即時のスクロールが上書きした）。 */
    public void cancel(HtmlNode node) {
        moving.removeIf(m -> m.node == node);
    }

    /** 部分木 {@code subtree} が文書から外れた: 中の箱はもう動かさない。 */
    void removed(HtmlNode subtree) {
        if (!moving.isEmpty()) moving.removeIf(m -> subtree.contains(m.node));
    }

    /**
     * 時刻 {@code nowMs} まで進める（指数的に減速。60 Hz なら 1 フレームで残りの 3 割ずつ、近ければ吸着）。最初の呼び出しは 16 ms 進めたことにする。
     * 時刻が進んでいなければ減速も進めない。
     */
    public void advanceTo(double nowMs) {
        double dt = lastMs == Double.NEGATIVE_INFINITY ? 16 : nowMs - lastMs;
        lastMs = nowMs;
        if (moving.isEmpty() || dt <= 0) return;
        // 1 フレームで残りの 3 割（60Hz のとき）を、経過時間に直して掛ける: フレームの時間が揺れても速さが揺れない
        float keep = (float) Math.pow(0.7, Math.min(100, dt) / 16.667);
        boolean moved = false;
        for (Iterator<Moving> it = moving.iterator(); it.hasNext(); ) {
            Moving m = it.next();
            HtmlNode node = m.node;
            float[] t = m.target;
            float cx = scroll.getScrollX(node), cy = scroll.getScrollY(node);
            float nx = easeOnPixelGrid(cx, t[0], keep), ny = easeOnPixelGrid(cy, t[1], keep);
            if (nx != cx || ny != cy) {
                scroll.setScroll(node, nx, ny);
                moved = true;
            }
            if (nx == t[0] && ny == t[1]) it.remove();
        }
        if (moved) onMoved.run();
    }

    public static float clamp(float v, float max) {
        return Math.max(0, Math.min(max, v));
    }

    /**
     * 次のフレームのスクロール量: 残りを {@code keep} の割合だけ残して近づけ、整数の px に丸める。
     * 以前は途中の値が小数（12.4px など）のままで、既定（中身の節を小数だけ平行移動して描く＝縁が 1 画素ぼける）と、
     * 作り直す経路（箱の座標へ焼き込んで項目の整数の座標へ丸める）で縁の画素が違った。表示項目の座標は整数の px なので、
     * スクロール量も整数なら、どちらも同じ位置に描く。1 フレームで 1px も進まないときは 1px だけ進め、行き過ぎるなら止める。
     */
    private static float easeOnPixelGrid(float cur, float target, float keep) {
        if (Math.abs(target - cur) < 0.5f) return target;
        float next = Math.round(cur + (target - cur) * (1 - keep));
        if (next == cur) next = cur + Math.signum(target - cur);
        return (target - cur) * (target - next) <= 0 ? target : next;
    }

    /** スクロール先を整数の px に揃える（範囲の端を越えない側へ）。途中の値と終わりの値がどちらも整数になる。 */
    public static float snap(float v, float max) {
        float s = Math.round(v);
        return s > max ? (float) Math.floor(max) : Math.max(0, s);
    }
}
