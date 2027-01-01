package io.github.bulixengine.api.accessibility;

import io.github.bulixengine.api.event.Subscription;
import io.github.bulixengine.api.frame.ElementHandle;
import java.util.function.Consumer;
import org.jetbrains.annotations.ApiStatus;

/**
 * 読み上げの口（{@link io.github.bulixengine.api.View#accessibility View#accessibility}。計画書 BX-222A）: 頁の役割・名前・状態の木を取り、変わったことを受け取り、利用者の代わりに操作する。
 * OS の窓を持たないホスト（ゲームなど）が、自分の読み上げの仕組みへ頁を渡すのに使う。
 *
 * <pre>{@code
 * view.accessibility().onUpdate(update -> {
 *     update.tree().focused().ifPresent(node -> speak(node.name(), node.role()));
 *     for (var said : update.announcements()) speak(said.text());
 * });
 * }</pre>
 *
 * <p>木は、取ったときか、{@link #onUpdate} の受け手がある間だけ作る。どちらも使わないビューは何も払わない。</p>
 *
 * <p>{@link #tree} と操作は論理の側だけ（{@link io.github.bulixengine.api.View#window View#window} と同じ条件。違反は {@link IllegalStateException}）。操作は、要素が今の文書に無い・使えない・
 * 役割に合わないときは何もせずに偽を返し、ほかのビューのハンドルは {@link IllegalArgumentException} で断る。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ViewAccessibility {

    /** 今の頁の木（まだ反映していない変更があれば、反映してから作る。呼ぶたびに頁の全体を読むので、毎フレーム呼ばずに {@link #onUpdate} を使う）。 */
    AccessibilityTree tree();

    /**
     * 木が変わるたびに {@code listener} を呼ぶ。登録した後の最初のフレームで、今の木を 1 度渡す。その後は、フレームを組んだ後に木が前と違っていたとき
     * だけ、論理の側で呼ぶ。続けて変わる間は、約 0.1 秒（大きい頁ではもっと長く）ごとにまとめ、フォーカスの移りはすぐに知らせる。見えないビュー
     * （{@link io.github.bulixengine.api.View#setVisible View#setVisible}）では、見えるまで待つ。{@link io.github.bulixengine.api.View#load View#load} で文書を替えても続く。どのスレッドから登録してもよい。
     */
    Subscription onUpdate(Consumer<? super AccessibilityUpdate> listener);

    /** フォーカスを移す。移ったか（もうあれば真）。 */
    boolean focus(ElementHandle element);

    /** 押す（{@code click} のイベントと、要素の既定の動作。Enter や Space を押したのと同じ）。使えない要素なら偽。 */
    boolean press(ElementHandle element);

    /**
     * 値を入れる: 文字の欄・つまみ・{@code <select>}（項目の値か、見せる文字）。利用者が入れたのと同じく {@code input} と {@code change} が届く。読むだけの欄・
     * 使えない欄・値を持たない要素・選択肢に無い値なら偽。
     */
    boolean setValue(ElementHandle element, String value);

    /** 要素が見える所まで、囲むスクロールの箱を動かす（もう見えていれば動かさない）。 */
    boolean scrollIntoView(ElementHandle element);
}
