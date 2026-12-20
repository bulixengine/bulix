package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/**
 * 字形をホストが描く文字の片 1 つ（{@link HostFont#draw}）。値は全て論理の側が確定したもので、DOM・エンジンの内部の型は含まない。
 * 座標は片の矩形の左上を原点にした CSS px。
 *
 * @param text          描く文字（論理の順。{@code &nbsp;} は空白にしてある）
 * @param family        この書体を選んだ {@code font-family} の名前（小文字・引用符なし）
 * @param fontSize      {@code font-size}（CSS px）
 * @param baseline      ベースラインの位置（片の上からの CSS px）
 * @param color         文字の色（ARGB。アルファは不透明度を掛ける前の値）
 * @param bold          太字（{@code font-weight} が 600 以上）
 * @param italic        斜体
 * @param shadow        文字の影を描くか（{@code text-shadow} がある）
 * @param underline     下線
 * @param lineThrough   取り消し線
 * @param width         片の矩形の幅（CSS px）
 * @param height        片の矩形の高さ（CSS px）
 * @param pixelWidth    求める画素の幅（片の幅にデバイスの拡大を掛けたもの）
 * @param pixelHeight   求める画素の高さ
 */
@ApiStatus.AvailableSince("2.0")
public record HostTextRun(String text, String family, float fontSize, float baseline, int color, boolean bold, boolean italic,
                          boolean shadow, boolean underline, boolean lineThrough, float width, float height, int pixelWidth,
                          int pixelHeight) {
    public HostTextRun {
        java.util.Objects.requireNonNull(text, "text");
        java.util.Objects.requireNonNull(family, "family");
    }
}
