package io.github.bulixengine.api.frame;

import org.jetbrains.annotations.ApiStatus;

/**
 * ビューの文書の要素を指す不透明な値（計画書 §2.5 の BX-362）。論理の側の {@link io.github.bulixengine.api.ViewElements#handle ViewElements#handle} で作るか、描いた・確定したフレーム
 * の照会（{@link FrameSnapshot#hitTest} ほか）が返す。ビュー・文書の世代（{@link #documentGeneration}）・節を持ち、作者の {@code id} は鍵に
 * しない（同じ {@code id} の要素を読み込み直しても、前のハンドルとは等しくない）。
 *
 * <p>同じビュー・同じ文書の世代・同じ要素なら {@code equals} で等しい。どのスレッドで比べ、フレームの照会に渡してもよい。要素へ戻すのは論理の
 * 側の {@link io.github.bulixengine.api.ViewElements#resolve ViewElements#resolve} だけで、他のビュー・前の文書・文書から外した要素のハンドルは何も返さない。要素は弱く指すので、
 * ハンドルを持っていても外した要素は捨てられる。利用者は実装しない。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ElementHandle {

    /** ハンドルを作った文書の世代（{@link FrameSnapshot#documentGeneration} と同じ数え方。ビューが文書を入れるたびに 1 つ進む）。 */
    long documentGeneration();
}
