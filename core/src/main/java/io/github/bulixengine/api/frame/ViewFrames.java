package io.github.bulixengine.api.frame;

import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * ビューのフレームの写しの読み口（計画書 §2.5 の BX-362。{@link io.github.bulixengine.api.View#frames View#frames}）。どのスレッドから読んでもよく、論理の側を待たない。
 *
 * <table>
 *   <caption>どの問いにどの入口を使うか</caption>
 *   <tr><th>利用者の問い</th><th>入口</th><th>保証する状態</th></tr>
 *   <tr><td>今変えた DOM の位置</td><td>{@code element.getBoundingClientRect()}（論理の側）</td><td>まだフレームにしていない変更も解いた今の値</td></tr>
 *   <tr><td>最後に確定した配置</td><td>{@link #committed}</td><td>確定した時の写し。まだ確定していなければ空</td></tr>
 *   <tr><td>実際に描いた位置・当たり</td><td>{@link #drawn}</td><td>描き終えた時に公開した写し。最初に描く前は空。描かなかった・描くのに失敗したフレームでは進まない</td></tr>
 * </table>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ViewFrames {

    /** 論理の側が最後に確定したフレーム（まだ無ければ空）。 */
    Optional<FrameSnapshot> committed();

    /** 描画の側が最後に描いたフレーム（{@link io.github.bulixengine.api.View#frame View#frame}・{@link io.github.bulixengine.api.View#render View#render} が描き終えたもの。最初に描く前は空）。 */
    Optional<FrameSnapshot> drawn();
}
