package io.github.bulixengine.spi.gpu;

import io.github.bulixengine.spi.gpu.description.LoadOp;
import org.jetbrains.annotations.ApiStatus;

import java.nio.ByteBuffer;

/**
 * 1 フレームの命令の入れ物。領域 {@code region} は {@code {x, y, 幅, 高さ}}（左上原点・画素）。
 * 内容を読み書きする命令（{@link #upload}・{@link #copy}・{@link #readback}）は RGBA8 と R8 のテクスチャが対象。
 */
@ApiStatus.AvailableSince("2.0")
public interface GpuFrame {
    /**
     * 鋏の矩形の数の上限（{@link #beginPass} の {@code scissor}）。装置はパスの描く命令を矩形ごとに繰り返すので、1 回の描く命令の費用を抑える
     * （BX-276。描き直す範囲を動く部品ごとの塊に分けるとき、塊をこの数までにまとめる）。値はスパイクで決めた（MOD の面の大きさで 4・8・16・32 を
     * 比べ、動く部品の散るページは 16 から伸びが鈍り、層の多いページは 32 で繰り返しの費用が面積の減りを上回った。計画書 §3.5b の BX-276）。
     */
    int MAX_SCISSOR_RECTS = 16;

    /**
     * {@code scissor} は {@code {x, y, 幅, 高さ}} を 1 つ以上並べた鋏（無ければ null = 全面）。複数の矩形は互いに重ならない（BX-276）: 消すパスは
     * 矩形ごとに消し、描く命令は矩形ごとに繰り返す（重なると同じ画素へ 2 度重ねてしまう）。{@code clearArgb} は事前乗算の ARGB。
     */
    GpuPass beginPass(GpuTexture target, LoadOp load, int clearArgb, int[] scissor);

    /** 深度ターゲット付きのパス。{@code depthTarget} が null なら色のみ。 */
    default GpuPass beginPass(GpuTexture colorTarget, GpuTexture depthTarget, LoadOp load,
                              int clearArgb, float clearDepth, int[] scissor) {
        return beginPass(colorTarget, load, clearArgb, scissor);
    }

    /** {@code pixels} は先頭の行（上）から詰めて並べる（行間の余白なし）。位置は {@code buffer.position()} から。 */
    default void upload(GpuTexture dst, int x, int y, int w, int h, ByteBuffer pixels) {
        upload(dst, 0, x, y, w, h, pixels);
    }

    /** 同上。{@code dst} の段 {@code level}（{@link io.github.bulixengine.spi.gpu.description.TextureDesc#mipLevels TextureDesc#mipLevels}。0 が元の大きさ）へ書く。領域はその段の画素。 */
    void upload(GpuTexture dst, int level, int x, int y, int w, int h, ByteBuffer pixels);

    /** 同じ位置・同じ大きさの領域を {@code src} から {@code dst} へ写す。 */
    void copy(GpuTexture src, GpuTexture dst, int[] region);

    /** 領域を {@code dst} へ読み出す（先頭の行から詰める）。GPU の完了を待つので、フレーム中は多用しない。 */
    void readback(GpuTexture src, int[] region, ByteBuffer dst);

    /**
     * 提出する。フェンスを置いて次の面へ進む。フレームは必ず終わる: 閉じていないパスがあれば閉じてから、提出に失敗しても、装置は次の
     * {@link GpuDevice#beginFrame} を受け取れる状態に戻る（命令を積む途中で失敗した持ち主は、これを 1 度呼べば続けられる）。
     *
     * @throws IllegalStateException パスを閉じずに終えた（フレームは終わっている）・もう終えたフレーム
     */
    void end();

    /**
     * 鋏 {@code scissor}（null でない）を描画先の大きさ {@code w}×{@code h} で確かめ、矩形の数を返す（装置の実装が {@link #beginPass} で使う）:
     * 長さが 4 の倍数で 1〜{@link #MAX_SCISSOR_RECTS} 個、どれも描画先の中、互いに重ならない（大きさ 0 の矩形は何とも重ならない）。
     */
    static int scissorRects(int[] scissor, int w, int h) {
        int n = scissor.length / 4;
        if (scissor.length % 4 != 0 || n == 0 || n > MAX_SCISSOR_RECTS) {
            throw new IllegalArgumentException("鋏は {x, y, 幅, 高さ} を 1〜" + MAX_SCISSOR_RECTS + " 個: 長さ " + scissor.length);
        }
        for (int i = 0; i < n; i++) {
            int x = scissor[4 * i], y = scissor[4 * i + 1], rw = scissor[4 * i + 2], rh = scissor[4 * i + 3];
            if (x < 0 || y < 0 || rw < 0 || rh < 0 || rw > w - x || rh > h - y) {
                throw new IllegalArgumentException("領域がテクスチャの外: " + x + "," + y + " " + rw + "x" + rh + " in " + w + "x" + h);
            }
            for (int j = 0; j < i; j++) {
                int jx = scissor[4 * j], jy = scissor[4 * j + 1];
                if (x < jx + scissor[4 * j + 2] && jx < x + rw && y < jy + scissor[4 * j + 3] && jy < y + rh) {
                    throw new IllegalArgumentException("鋏の矩形 " + j + " と " + i + " が重なる");
                }
            }
        }
        return n;
    }
}
