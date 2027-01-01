package io.github.bulixengine.api.canvas;

import org.jetbrains.annotations.ApiStatus;

/** 文字の寸法（HTML §4.12.5.1.15 TextMetrics。{@link CanvasRenderingContext2D#measureText} の答え）。値は CSS px。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface TextMetrics {

    /** 送り幅（{@code width}）。 */
    double getWidth();

    /** 揃えの点から墨の左端までの距離（{@code actualBoundingBoxLeft}。右へ向かう値は負）。 */
    double getActualBoundingBoxLeft();

    /** 揃えの点から墨の右端までの距離（{@code actualBoundingBoxRight}）。 */
    double getActualBoundingBoxRight();

    /** {@code textBaseline} の線から書体の上端までの距離（{@code fontBoundingBoxAscent}）。 */
    double getFontBoundingBoxAscent();

    /** {@code textBaseline} の線から書体の下端までの距離（{@code fontBoundingBoxDescent}）。 */
    double getFontBoundingBoxDescent();

    /** {@code textBaseline} の線から墨の上端までの距離（{@code actualBoundingBoxAscent}）。 */
    double getActualBoundingBoxAscent();

    /** {@code textBaseline} の線から墨の下端までの距離（{@code actualBoundingBoxDescent}）。 */
    double getActualBoundingBoxDescent();
}
