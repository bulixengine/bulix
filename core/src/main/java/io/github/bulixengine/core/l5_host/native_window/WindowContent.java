package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.core.l1_base.text.font.FontSources;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * 窓に出す中身（BX-407B。窓より後に出来ることがある）。
 *
 * @param view  出すビュー
 * @param fonts {@code @font-face} の書体の出所（取れた書体を見て測り直す。無ければ null）
 * @param owned 窓が持ち主になるか（真なら、ビュー・画像の読み方・書体の出所を窓と一緒に閉じる）
 * @param scope 描く仕事を動かす場所（公開の {@code View} は自分の文脈の中。単体のビューアはそのまま）
 * @param shown 窓の大きさと倍率を写した後、最初に描く前に呼ぶ
 */
record WindowContent(StandaloneHost view, @Nullable FontSources fonts, boolean owned, Consumer<Runnable> scope, Runnable shown) {
    /** 窓が持ち主になる中身（プロセスの文脈で描く）。 */
    static WindowContent owned(StandaloneHost view, @Nullable FontSources fonts, Runnable shown) {
        return new WindowContent(view, fonts, true, Runnable::run, shown);
    }
}
