package io.github.bulixengine.extension.scene3d;

import io.github.bulixengine.web.Element;
import org.jetbrains.annotations.ApiStatus;

/**
 * 場面の中に置く HTML の板（{@link Scene#createPanel}）。中身は {@link #getElement} の子として、ふつうの HTML と CSS で書く。板の大きさは中身を組んだ
 * 大きさ（要素の {@code width}・{@code height} でも決められる）を {@link #getPixelsPerUnit} で割った長さで、中心がこの物の位置、表が
 * {@code +Z} を向く。クリック・ホバー・スクロール・文字の入力は、画面に写った位置でそのまま働く（手前の物に隠れた所は働かない）。
 *
 * <p>1 枚の板をどの窓から触っても同じ要素に届く。何枚かの窓が映していれば、中の要素の位置（{@code getBoundingClientRect} ほか）と文字の入力の
 * 候補の位置は、イベントの間はそのポインタのある窓、ほかでは最後に押した窓で答える。板の中に置いた {@code <viewport-3d>} は板を映さない。</p>
 *
 * <p>マウスのイベントは中の要素に届き、板の要素から文書の根へ泡立つ（窓の要素は通らない）。{@code pointer-events: none} の所は奥の物に当たり、板そのものは
 * 物のイベントと {@link Viewport3D#pick} の的にならない（{@link Raycaster} には当たる）。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Panel3D extends Object3D {

    /** 中身を入れる要素。 */
    Element getElement();

    /** 長さ 1 に入る CSS px（既定は 100）。 */
    double getPixelsPerUnit();

    /** @throws IllegalArgumentException 正の有限の数でない */
    void setPixelsPerUnit(double pixels);
}
