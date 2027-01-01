package io.github.bulixengine.api;

import io.github.bulixengine.api.event.Subscription;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;

/**
 * 面のリアクティブな状態。文書の {@code {{key}}} / {@code data-if} / {@code data-for} / {@code data-bind} などが読む値で、
 * 変えると次の {@link View#frame} までに DOM へ反映される。値は文字列として保持する。文書を替えても残り、ビューを閉じた後は最後の値を読めるだけに
 * なる（書いても何も起きず、購読と供給元は外れる）。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ViewState {

    /** 値を設定する（変わったときだけ反映・通知される）。{@code null} は空文字。 */
    ViewState set(String key, Object value);

    /** 値。未設定なら空文字。 */
    String get(String key);

    /** リスト（{@code data-for} / {@code data-list} の行）。 */
    ViewState setList(String key, List<Map<String, String>> rows);

    /** 値の変化を購読する（新しい値が渡る）。戻り値を閉じると外れる。 */
    Subscription watch(String key, Consumer<String> listener);

    /**
     * 値を供給元から引く（フレームのたびに論理の側で読み直し、変わればそのフレームに出る。変化だけではフレームは要求されないので、静止している
     * ビューには {@link View#requestFrame} で知らせる）。同じ鍵の前の供給元と入れ替わる。戻り値を閉じると引くのをやめ、値は最後のものが残る
     * （もう別の供給元と入れ替わっていれば何もしない）。
     */
    Subscription bind(String key, Supplier<?> supplier);

    /** 値が変わっていなくても、全体を当て直させる。 */
    void forceSync();
}
