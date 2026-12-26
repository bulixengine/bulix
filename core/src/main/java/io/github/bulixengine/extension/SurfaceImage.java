package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/**
 * ホストが差し込む画像。画素は事前乗算でない（ストレートな）ARGB、左上原点。
 *
 * <p><b>配列と比べ方</b>: 配列を写さずに持ち、{@link #equals} は配列の中身でなく参照の同一性で比べる（エンジンは同じ配列を、背景の
 * スレッドで 1 度だけ描ける形に写し、使う全てのビューで分け合う。中身を変えたら新しい配列で渡す。写し終えるまでは前の画素を描く）。渡した後に
 * 配列を書き換えない。画素の数（{@code width × height}）は {@code long} で照合し、
 * 配列の長さと一致しなければ投げる。</p>
 *
 * @param cssWidth  固有の幅（CSS px。{@code <img>} の既定の大きさになる）
 * @param cssHeight 固有の高さ（CSS px）
 */
@ApiStatus.AvailableSince("2.0")
public record SurfaceImage(int width, int height, int[] argb, float cssWidth, float cssHeight) implements HostImage {

    public SurfaceImage {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("size must be positive");
        // int の積は 65536 × 65537 などで小さな数に戻る（M6f-7H-3）。long で照合する
        if (argb == null || argb.length != (long) width * height) {
            throw new IllegalArgumentException("argb must hold width*height pixels: " + width + "x" + height + " needs " + (long) width * height
                    + ", got " + (argb == null ? "null" : argb.length));
        }
        if (!(cssWidth > 0f) || !(cssHeight > 0f)) throw new IllegalArgumentException("css size must be positive");
    }

    /** 画素の大きさをそのまま CSS px の固有サイズにする。 */
    public static SurfaceImage of(int width, int height, int[] argb) {
        return new SurfaceImage(width, height, argb, width, height);
    }
}
