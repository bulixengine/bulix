package com.nishiyu.enderframelib.desktop.win32;

import com.nishiyu.enderframelib.api.WindowHost;
import com.nishiyu.enderframelib.common.ViewerPage;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;

/** Win32 の窓（FFM）へ表示する {@link WindowHost}（{@code META-INF/services} に登録。64 ビットの Windows だけで使える）。 */
public final class Win32WindowHost implements WindowHost {
    @Override
    public boolean available() {
        return Win32Window.available();
    }

    @Override
    public void show(String html, int width, int height) {
        Win32Viewer.show(html, width, height, false, ViewerPage.installFonts(""), ImageProvider.web(), v -> {});
    }
}
