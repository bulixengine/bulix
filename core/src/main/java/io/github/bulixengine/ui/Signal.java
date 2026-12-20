package io.github.bulixengine.ui;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 読める値（計画書 PUBLIC_API_DESIGN の M6f-6A）。{@link Signals#signal} の書ける値と、{@link Signals#computed} の導いた値の 2 種類だけ。
 *
 * <p>値の比較は {@link java.util.Objects#equals}。同じ値を書いても知らせない。中身を書き換えた同じリストは「同じ値」なので、変えるときは
 * 新しい値を作る。導いた値は誰かが購読している間だけ元を購読し、購読の無い間は読むときに元の版を見て計算し直す（返す値は購読の有無で
 * 変わらない）。値と依存の表は 1 本のスレッド（ビューの論理の側）で使う。プロセスに 1 つの状態（{@code static} の可変・{@code ThreadLocal}）は
 * 持たないので、文書・ビューが無くてもモデルだけで評価できる。</p>
 *
 * @param <T> 値の型
 */
@ApiStatus.AvailableSince("2.0")
public sealed interface Signal<T> permits WritableSignal, Computed {

    /** 今の値（導いた値は元が変わっていれば計算し直してから返す）。 */
    @Nullable
    T get();
}
