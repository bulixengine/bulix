package io.github.bulixengine.host;
import io.github.bulixengine.platform.window.Clipboard;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;

import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * ビューの入力の口（PUBLIC_API_DESIGN の M6f-4。{@link View#input}）。全てどのスレッドからでもよい。
 *
 * <p><b>即時の判定と処理の結果を分ける</b>: ゲームへの振り分け（押下を UI とゲームのどちらへ渡すか）は、論理の側を待たずに描いたフレームの
 * {@code frames().drawn()} の {@link FrameSnapshot#hitTest} と {@link #pointerCapture} で決める。入力を文書がどう処理したか
 * （リスナーが取り消したか・既定動作が動いたか）は {@link #dispatch} の結果で受ける。描画の側で結果を待たない（ワーカー方式では
 * 論理の側が後で完了させる）。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ViewInput {

    /**
     * 入力を論理の側へ入れる（入れた順に動く）。結果は論理の側が処理し終えたときに完了する（呼び手方式で論理の側が空いていれば戻る前に、
     * ワーカー方式では後で。閉じたビュー・閉じる前に入れて閉じた後に動く入力は {@link InputResult#IGNORED}）。
     */
    CompletionStage<InputResult> dispatch(HostInput event);

    /**
     * 押下を握っている要素（ボタンを押した要素。押せる祖先があればその要素〈{@code button} の中の文字を押せば {@code button}〉。離すまで
     * 移動と解放はその要素の押下として扱う）。押していない・文書の外で押したなら空。
     * 論理の側が処理し終えた入力までの値（ゲームが押下を握っている間は、UI の上に来てもゲームへ渡し続けるのに使う）。
     */
    Optional<ElementHandle> pointerCapture();

    /**
     * ポインターを捕捉した要素（頁が {@code requestPointerLock()} を呼んだ。無ければ空。論理の側が処理し終えた入力までの値）。捕捉の間、ホストは
     * カーソルを隠して窓に閉じ込め、移動を {@link HostInput#pointerMove} で渡し続ける。読むのは前の位置との差だけなので、座標はビューの外へ
     * 続いてよく、捕捉の始まりと終わりの後の最初の移動は 0 と数える。ゲームが操作を引き取るときは {@code Escape} のキーを渡すか
     * {@code document.exitPointerLock()} を呼ぶ。
     */
    Optional<ElementHandle> pointerLock();

    /** フォーカスのある要素（論理の側が処理し終えた入力までの値。無ければ空）。 */
    Optional<FocusInfo> focus();

    /** 出ている {@code title} のツールチップ（ポインターが同じ要素の上に留まると出る。出ていなければ空。M6f-3D）。 */
    Optional<Tooltip> tooltip();

    /** フォーカスのあるテキスト欄の編集の状態（テキスト欄にフォーカスが無ければ空。キャレットは描いたフレームの座標）。 */
    Optional<EditState> edit();

    /** 進行中のドラッグ＆ドロップの状態（ドラッグしていなければ空。M6f-3F）。 */
    Optional<DragState> drag();

    /** テキスト欄の Ctrl+C / X / V が使うクリップボードを差し替える（{@code null} でビューごとのメモリ内へ戻す）。 */
    void setClipboard(@Nullable Clipboard clipboard);

    /**
     * ビューの中で始まったドラッグが外へ出たときに呼ぶ受け手を登録する（窓を持たないホスト向け。M6f-3G）。
     * 受け手が真を返したら外側のドラッグとして引き継いだものとみなし、完了時は {@link HostInput#dragComplete} を送る。
     */
    @ApiStatus.AvailableSince("2.0")
    void setExternalDragHandler(@Nullable Predicate<DragData> handler);

    /**
     * 直近の外部ドラッグ入力（{@code dragEnter}・{@code dragOver}・{@code dragDrop}）で決まったドロップ効果（M6f-3G）。
     * 窓を持たないホストが OS や上位層へ効果を返すときに読む。
     */
    @ApiStatus.AvailableSince("2.0")
    DropEffect dropOutcome();
}
