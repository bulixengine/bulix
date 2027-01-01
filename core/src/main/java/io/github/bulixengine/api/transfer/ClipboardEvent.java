package io.github.bulixengine.api.transfer;

import io.github.bulixengine.api.event.Event;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * クリップボードの操作のイベント（{@code copy}・{@code cut}・{@code paste}。Clipboard API and events §7 Interface ClipboardEvent。BX-376）。
 *
 * <p>利用者のコピー・切り取り・貼り付けのキーで、選択の始まりを含む要素（文字の欄の中なら欄。選択が無ければフォーカスのある要素か {@code body}）へ届く。
 * {@code copy} と {@code cut} の受け手は、{@link #getClipboardData} に書いて {@link #preventDefault()} を呼ぶと、選んだ文字の代わりにそれをクリップボードへ置く（何も書かずに
 * 止めれば、クリップボードは変わらない）。{@code paste} の受け手は中身を読め、止めると何も入らない。中身を読み書きできるのは、受け手の中だけ。</p>
 *
 * <p>ホストのクリップボードが受けるのは文字だけなので、{@code text/plain} のほかの形式は、同じビューの中の貼り付けにだけ届く（間にほかの文字がコピーされたら消える）。
 * パスワードの欄では、{@code copy} も {@code cut} も起きない。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ClipboardEvent extends Event {

    /** 運ぶデータ（{@code clipboardData}）。{@link io.github.bulixengine.api.dom.Window#newClipboardEvent Window#newClipboardEvent} で渡さなければ null。 */
    @Nullable
    DataTransfer getClipboardData();
}
