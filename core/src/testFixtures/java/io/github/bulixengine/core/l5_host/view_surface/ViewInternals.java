package io.github.bulixengine.core.l5_host.view_surface;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.user_input.UiInput;
import io.github.bulixengine.host.View;

/**
 * 試験だけが使う、公開のビューの中の部品（論理の側から呼ぶ）。利用者の口には無い状態（開いている {@code <select>} の一覧・編集の状態・
 * 対話の状態）を試験が確かめるためのもの（BX-365C: MOD の試験は MOD のセッションの公開のビューを通して確かめる）。
 */
public final class ViewInternals {
    private ViewInternals() {}

    /** ビュー {@code view} の核。 */
    public static EngineView engine(View view) {
        return host(view).ui();
    }

    /** ビュー {@code view} の入力の部品（フォーカス・{@code <select>}・編集）。 */
    public static UiInput input(View view) {
        return host(view).input();
    }

    /** 取得を待たない画像を読み終え、届いた結果を送る（{@link StandaloneHost#settleImages}）。 */
    public static boolean settleImages(View view) {
        return host(view).settleImages();
    }

    /** 今までに引かれた、取得を待たない画像が済むまで待つ（結果は次のフレームが取り込む。どのスレッドからでも呼べる）。 */
    public static void awaitLocalImages(View view) {
        var web = ((EngineSurface) view).view().webImages();
        if (web != null) web.fetcher().awaitLocal();
    }

    private static StandaloneHost host(View view) {
        if (!(view instanceof EngineSurface s)) throw new IllegalArgumentException("エンジンが作ったビューでない");
        s.requireLogic("ViewInternals");
        return s.view();
    }
}
