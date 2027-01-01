package io.github.bulixengine.demo;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.native_window.StandaloneViewer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * デモの {@code main} が共有する起動の口。どのデモも同じ引数の形 {@code [幅 高さ] [true|false] [--png 出力 --after ms ...]} を受け、
 * 省いた幅・高さはデモの既定、窓は既定で大きさを変えられる（{@code false} で固定）。残りは {@link StandaloneViewer} の引数のまま渡す。
 *
 * <p>{@code :core-desktop} は {@code core-demo/src/main/java} の {@code FooApp}（{@code main} を持ち、この口か {@link StandaloneViewer} で
 * 窓を開くクラス）ごとに実行タスク {@code runFoo} を作る。</p>
 */
public final class DemoLaunch {
    private DemoLaunch() {}

    /**
     * {@code page} を窓で開き、読み込んだ直後に {@code wire} を呼ぶ。
     *
     * @param flags 利用者の引数より前に置く既定のフラグ（例 {@code --frameless}）
     */
    public static void open(String page, int width, int height, String[] args, Consumer<StandaloneHost> wire, String... flags)
            throws Exception {
        StandaloneViewer.launch(viewerArgs(page, width, height, args, flags), wire);
    }

    /** {@link #open} が {@link StandaloneViewer#launch} へ渡す引数（頁・幅・高さ・可変・既定のフラグ・残り）。 */
    static String[] viewerArgs(String page, int width, int height, String[] args, String... flags) {
        int pos = 0;
        String w = String.valueOf(width), h = String.valueOf(height);
        if (args.length >= 2 && args[0].matches("[0-9]+") && args[1].matches("[0-9]+")) {
            w = args[0];
            h = args[1];
            pos = 2;
        }
        String resizable = "true";
        if (args.length > pos && (args[pos].equalsIgnoreCase("true") || args[pos].equalsIgnoreCase("false"))) {
            resizable = args[pos++].toLowerCase(java.util.Locale.ROOT);
        }
        List<String> a = new ArrayList<>(List.of(page, w, h, resizable));
        a.addAll(List.of(flags));
        for (int i = pos; i < args.length; i++) a.add(args[i]);
        return a.toArray(new String[0]);
    }
}
