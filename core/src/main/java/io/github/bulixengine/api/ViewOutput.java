package io.github.bulixengine.api;

import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.api.frame.TextureHandle;
import java.util.Collection;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * ビューの確定したフレームを、ビューとは別の細かさ（{@code devicePixelRatio}）で描く追加の出力（{@link View#openOutput}。BX-365B）。
 * 同じ文書・同じレイアウトを、画面の GUI と世界の中の板のように違う解像度の面へ映すときに使う。大きさ（CSS px）はビューと同じで、
 * {@link View#resize} に従う（寸法そのものが違う面は別の {@link View} にする）。描画先の種類（CPU・GPU・ホストの装置）はビューと同じ。
 *
 * <p>描くのは描画の側（{@link View#render} と同じスレッド）。レイアウト・当たり判定・{@code frames().drawn()} はビューの描画器の分だけで、
 * 出力の描画は変えない。ビューを閉じると出力も閉じる。閉じた出力は描かず、画素を手放す（{@link #texture} は空、画素とその大きさは
 * {@link IllegalStateException}）。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ViewOutput extends AutoCloseable {

    /** この出力の細かさ（CSS px あたりの画素の数）。 */
    float devicePixelRatio();

    /**
     * 確定したフレームの写し {@code frame}（このビューのもの）を、時刻 {@code drawTimeMs} の補間の値で、要素 {@code hidden} の塗りを除いて
     * 描く（意味は {@link View#render(FrameSnapshot, double, Collection)} と同じで、描き直しの要否はこの出力が前に描いたものと比べる）。
     *
     * @return 描いたか（閉じていれば false）
     * @throws IllegalArgumentException 他のビューのフレームか、他のビューの要素のハンドル
     */
    boolean render(FrameSnapshot frame, double drawTimeMs, Collection<? extends ElementHandle> hidden);

    /** {@link #render(FrameSnapshot, double, Collection)} で何も除かない。 */
    default boolean render(FrameSnapshot frame, double drawTimeMs) {
        return render(frame, drawTimeMs, java.util.Set.of());
    }

    /** GPU の描画先なら、描いた色のテクスチャ（コピーなし。読んでよい期間は {@link View#texture()} と同じ）。CPU の描画先か、まだ描いていなければ空。 */
    Optional<TextureHandle> texture();

    /** 描いた画素（前乗算の ARGB。行は上から。{@link #pixelWidth()} × {@link #pixelHeight()}）。手元の画像を待つのは {@link View#pixels} と同じ。 */
    int[] pixels();

    int pixelWidth();

    int pixelHeight();

    /** 閉じたか（自分で閉じたか、ビューを閉じた）。 */
    boolean isClosed();

    /** 出力の資源を返す（何度呼んでもよい）。 */
    @Override
    void close();
}
