package io.github.bulixengine.spi.element;

import java.util.Map;
import org.jetbrains.annotations.ApiStatus;

/**
 * 独自の置換要素の固有の大きさを属性から決める（{@link ElementSpec#intrinsicSize}）。エンジンは要素の箱を作るときに論理の側で 1 度だけ呼び、
 * 属性が変わったとき（またはホストが {@code view.invalidate().layout(handle)} で知らせたとき）に呼び直す。配置の途中では呼ばない
 * （使える幅に依って大きさを変える要素は {@link IntrinsicSize#fillingWidth}）。DOM を書き換えない。
 */
@ApiStatus.AvailableSince("2.0")
@FunctionalInterface
public interface IntrinsicSizer {

    /**
     * @param attributes 要素の属性（名前は小文字。読み取りだけ）
     * @return 固有の大きさ（null は {@code <canvas>} と同じ既定の 300 x 150）
     */
    IntrinsicSize measure(Map<String, String> attributes);
}
