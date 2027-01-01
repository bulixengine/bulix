package io.github.bulixengine.spi.image;

import org.jetbrains.annotations.ApiStatus;

/**
 * ホストの画像の出所（{@link ImageSource}）の答え: 復号済みの画素（{@link SurfaceImage}）か、エンジンが復号する画像のファイルの中身
 * （{@link EncodedImage}。PNG・JPEG・GIF・SVG ほか）。BX-366 で足した。
 */
@ApiStatus.AvailableSince("2.0")
public sealed interface HostImage permits SurfaceImage, EncodedImage {
}
