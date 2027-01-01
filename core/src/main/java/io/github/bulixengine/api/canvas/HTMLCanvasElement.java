package io.github.bulixengine.api.canvas;

import io.github.bulixengine.api.html.HTMLElement;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 描く面の要素（HTML §4.12.5 HTMLCanvasElement）。画素の大きさは {@code width}・{@code height} 属性（既定 300 × 150。1 辺 8,192 まで）で、
 * 要素の内容の箱へは {@code object-fit} で収める。描いた中身はフレームを確定するときに写して描画へ渡す（描いている途中の画素は見えない）。
 *
 * <p>論理の側のスレッド（DOM を触る仕事）だけで使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLCanvasElement extends HTMLElement {

    /** 画素の幅（{@code width}。属性が無い・読めなければ 300）。 */
    int getWidth();

    /** 画素の幅を決める（{@code width} 属性を書く）。中身と描く状態は初めに戻る。負の値は 0。 */
    void setWidth(int width);

    /** 画素の高さ（{@code height}。属性が無い・読めなければ 150）。 */
    int getHeight();

    /** 画素の高さを決める（{@code height} 属性を書く）。中身と描く状態は初めに戻る。負の値は 0。 */
    void setHeight(int height);

    /**
     * 描く文脈（{@code getContext}）。{@code "2d"} は要素ごとに 1 つの {@link CanvasRenderingContext2D} を返す（何度呼んでも同じもの）。
     * ほかの種類（{@code webgl} など）は持たないので null。
     */
    @Nullable
    CanvasRenderingContext2D getContext(String contextId);
}
