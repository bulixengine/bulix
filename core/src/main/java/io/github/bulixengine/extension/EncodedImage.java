package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/**
 * エンジンが復号する画像のファイルの中身（M6f-7G）。ホストが取り寄せた本文（HTTP・ゲームの資源・データベース）をそのまま渡すと、エンジンが
 * 自分の画像と同じ規則で読む: ラスタの画像（PNG・JPEG・GIF〈最初のフレーム〉ほかエンジンの復号器が読む形式）は画素と EXIF の向き、
 * SVG は描く大きさごとにラスタライズするベクターの画像（固有の大きさは文書の {@code width}・{@code height}・{@code viewBox}）。
 *
 * <p>SVG として読むのは、参照先の URL が SVG の名前（パスが {@code .svg} で終わる）のときだけ（エンジンが {@code <img>} と CSS の画像を
 * SVG と判定する規則と同じ）。それ以外の URL の答えはラスタの画像として復号する。復号できない（壊れた・対応しない形式・寸法が上限を超える）
 * なら画像が無いのと同じに扱う。</p>
 *
 * <p>復号は最初に引かれたスレッド（論理の側の採寸か描画の側）で 1 回だけ行い、結果を配列ごとに覚える（{@link ImageSource} の約束どおり、
 * 同じ中身は同じ配列で返すこと。違う配列を返せば中身が変わったものとして読み直す）。大きなラスタの画像を描画の途中で復号させたくなければ、
 * ホストが自分のスレッドで復号して {@link SurfaceImage} で渡す。</p>
 *
 * <p><b>配列と比べ方</b>: 配列を写さずに持ち、{@link #equals} は配列の中身でなく参照の同一性で比べる（エンジンはこの性質で「同じ配列は
 * 1 度だけ復号する」）。渡した後に配列を書き換えない。</p>
 *
 * @param data 画像のファイルの中身（空でない。エンジンは書き換えず、配列を写さずに持つ）
 */
@ApiStatus.AvailableSince("2.0")
public record EncodedImage(byte[] data) implements HostImage {

    /** エンジンが読む中身の上限（20 MiB。超える答えは画像が無い扱い）。 */
    public static final int MAX_BYTES = 20 * 1024 * 1024;

    public EncodedImage {
        if (data == null || data.length == 0) throw new IllegalArgumentException("data must not be empty");
    }
}
