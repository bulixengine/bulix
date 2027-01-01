package io.github.bulixengine.spi.element;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 要素 1 つの振る舞い（{@link ElementSpec#behavior}・{@link AttributeBehaviors#register}）。要素の可変の状態はここに置く。
 *
 * <p><b>時点</b>: 知らせは論理の側で、DOM を変えた操作の後のマイクロタスクの checkpoint に、起きた順に届く（同じ操作の中で外して付け直せば
 * {@link #disconnected} と {@link #connected} が続けて届く）。振る舞いは要素ごとに最初の接続で 1 つ作り、同じ文書に付け直しても同じものを使う。
 * 別の文書・別のビューへ移した要素では、元の振る舞いを切り離して捨て、移した先の拡張が新しく作る（ワーカー方式のビューの間で移すなら、先に
 * 元のビューの {@code post} の中で外し、その完了を待ってから入れる）。
 * 文書を替える・ビューを閉じるときは、つながっている要素の {@link #disconnected} を呼んでから参照を手放す。購読は {@link #disconnected}
 * で外す。知らせの例外は文書のエラーとして報告し、ほかの知らせは続ける。</p>
 */
@ApiStatus.AvailableSince("2.0")
public interface ElementBehavior {

    /** 要素が文書につながった（最初の接続と、外した後の付け直し）。 */
    default void connected() {}

    /** 見張る属性が変わった（つながっている間だけ。{@code oldValue}・{@code newValue} の null は属性が無いこと）。 */
    default void attributeChanged(String name, @Nullable String oldValue, @Nullable String newValue) {}

    /** 要素が文書から外れた（文書の終わりを含む）。 */
    default void disconnected() {}
}
