package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/**
 * ホストの画像の出所（{@link ImageSource}）の答え: 復号済みの画素（{@link SurfaceImage}）か、エンジンが復号する画像のファイルの中身
 * （{@link EncodedImage}。PNG・JPEG・GIF・SVG ほか）。M6f-7G で足した。
 */
@ApiStatus.AvailableSince("2.0")
public sealed interface HostImage permits SurfaceImage, EncodedImage {
}
