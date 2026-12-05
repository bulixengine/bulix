package com.nishiyu.enderframelib.desktop.win32;

import com.nishiyu.enderframelib.common.LogicLoop;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.common.ViewerPage;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.text.font.FontFaceRules;
import com.nishiyu.enderframelib.core.text.font.FontSources;
import com.nishiyu.enderframelib.core.text.font.SystemFonts;

import java.util.function.Consumer;

/**
 * LWJGL を使わない単体ビューア（Windows。計画書 §3.8 M6c ②・M6i）: HTML を Win32 の窓（FFM）に CPU で描き、{@code <video>} を Java の
 * 分離器と OS のデコーダ（FFM）で、音を JDK の {@code javax.sound.sampled} で再生する。
 *
 * <pre>
 * java --enable-native-access=ALL-UNNAMED -cp ... com.nishiyu.enderframelib.desktop.win32.Win32Viewer page.html [幅 高さ [resizable]]
 * </pre>
 *
 * 論理の側（DOM・入力・レイアウト・シーン）はワーカーで動かし、窓のスレッドは確定したフレームを描いて出すだけ。変化が無い間は描かない。
 */
public final class Win32Viewer {
    private Win32Viewer() {}

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: Win32Viewer <file|url> [width height [resizable]]");
            System.exit(2);
        }
        int w = 1024, h = 768;
        boolean resizable = true;
        if (args.length >= 3 && args[1].matches("[0-9]+") && args[2].matches("[0-9]+")) {
            w = Integer.parseInt(args[1]);
            h = Integer.parseInt(args[2]);
            if (args.length >= 4) resizable = Boolean.parseBoolean(args[3]);
        }
        String source = args[0];
        show(ViewerPage.load(source), w, h, resizable, ViewerPage.installFonts(source), ViewerPage.imagesFor(source), v -> {});
    }

    /** HTML 文字列を窓に表示する（閉じるまで戻らない）。{@code setup} は文書を読み込んだ直後に論理のスレッドで 1 度呼ばれる。 */
    public static void show(String html, int w, int h, boolean resizable, FontSources fonts, ImageProvider.Web images,
                            Consumer<StandaloneHost> setup) {
        if (!Win32Window.available()) throw new UnsupportedOperationException("Win32 の窓は 64 ビットの Windows だけ");
        try (StandaloneHost view = new StandaloneHost(html, w, h, SystemFonts.system(), LogicLoop.worker("enderframe-logic")).images(images);
             Win32Host host = new Win32Host(view, images, "EnderFrameLib", resizable, true, System::currentTimeMillis)) {
            ViewerPage.playVideos(images, view);
            view.post(() -> setup.accept(view));
            Win32Window window = host.window();
            int seenImages = -1;
            boolean first = true;
            while (!window.shouldClose()) {
                window.pollEvents();
                int done = images.fetcher().completedCount();
                if (done != seenImages || images.hasAnimation()) {
                    seenImages = done;
                    view.invalidate();
                }
                if (fonts.consumeLoaded()) {
                    view.post(FontFaceRules::reloadOutlineFonts); // 書体の登録はレイアウトが読むので論理のスレッドで替える
                    view.fontsChanged();
                }
                if (host.frame(System.currentTimeMillis(), first)) {
                    first = false;
                } else {
                    window.waitEvents(8); // 描くものが無ければ、入力が来るか次のフレームの頃まで眠る
                }
            }
        } finally {
            images.close();
            fonts.close();
        }
    }
}
