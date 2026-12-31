package io.github.bulixengine.core.l2_document.dom;

import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * 状態の値の束縛（{@link ReactiveDomBinder}）がホストから受け取る差し込み（翻訳）の窓口。L2（DOM）が定義する SPI で、
 * 実装は上位層の {@code core.l2_document.DocumentServices}（この層の入口の値）が担い、文脈の型（L5）が供給元を結ぶ。
 *
 * <p>{@link #current()} は上位層が {@link #install} した供給元を引く。未設置（エンジン文脈を一度も触っていない）なら {@link #NONE}。</p>
 */
public interface BindingHooks {
    /** {@code {{i18n:key}}} などの翻訳（無ければ null。訳さずに、書かれたまま残す）。 */
    @Nullable
    Function<String, String> i18nResolver();

    /** 引数つきの翻訳（{@code {{i18n:key, arg…}}}。無ければ null）。 */
    @Nullable
    BiFunction<String, Object[], String> i18nFormatter();

    /** 何も差し込まれていない。 */
    BindingHooks NONE = new BindingHooks() {
        @Override public Function<String, String> i18nResolver() { return null; }
        @Override public BiFunction<String, Object[], String> i18nFormatter() { return null; }
    };

    /** このスレッドで有効な差し込み。 */
    static BindingHooks current() {
        return Holder.source.get();
    }

    /** 供給元を設置する（上位層が 1 回だけ呼ぶ）。null で既定へ戻す。 */
    static void install(Supplier<? extends BindingHooks> source) {
        if (source == null) Holder.source = () -> NONE;
        else Holder.source = source;
    }

    /** 設置済みの供給元を持つだけの入れ物（インターフェースの定数は final のため）。 */
    final class Holder {
        static volatile Supplier<? extends BindingHooks> source = () -> NONE;

        private Holder() {}
    }
}
