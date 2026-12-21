package io.github.bulixengine.common;

import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.host.View;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * MOD の画面のセッションを公開の {@link View} にした後に残る、エンジンの内部への橋（PUBLIC_API_DESIGN の M6f-7C。<b>7G で消す</b>）。
 *
 * <p>MOD のセッションは {@code BulixEngine#createView()} で作る公開のビューで、寸法・描画先・入力・当たり・重ね描き（7C）、文書の束縛と
 * 操作（7D）、文書とサーバーの木（7E）、書体と Minecraft が描く中身（7F）、画像（7G-1）・キャンバス（7G-2）・動画と音（7G-3。
 * {@code View.Builder#videos}・{@code #audio}）は公開の口だけを使う。残りの文書の接続と終了の知らせ（7G-4）をここの {@link Hooks} に集める。フックは公開の拡張の口で 1 つのビューにだけ渡し
 * （{@link #extension}。{@code services().provide}）、プロセスに 1 つの状態を持たない。{@link EngineView} は MOD に見せない。</p>
 */
@ApiStatus.Internal
public final class HostedViews {

    private HostedViews() {}

    /**
     * MOD のビューのフック（7G の範囲）。既定は全て何もしない。
     */
    public interface Hooks {
        /** 文書を結んだ（論理の側。最初のスクリプトの前）。 */
        default void documentAttached(io.github.bulixengine.web.Document document) {}

        /** 文書の状態を全て捨てた（論理の側）。 */
        default void closed() {}
    }

    /** フック {@code hooks} を 1 つのビューへ渡す拡張（{@code View.Builder#extension} に入れる）。 */
    public static Extension extension(Hooks hooks) {
        java.util.Objects.requireNonNull(hooks, "hooks");
        return ctx -> ctx.services().provide(Hooks.class, hooks);
    }

    /** 拡張 {@code installed} が渡したフック（無ければ null）。 */
    static @Nullable Hooks of(ExtensionInstaller.Installed installed) {
        return installed.find(Hooks.class).orElse(null);
    }

}
