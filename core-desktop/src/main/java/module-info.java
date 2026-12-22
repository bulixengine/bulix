/**
 * デスクトップのホスト（{@code bulix-desktop}。Java 25 の FFM で OS を呼ぶ）。Win32・Wayland の窓の系と OS のデコーダの動画の口をサービスで
 * 出すだけで、パッケージは export しない（計画書 PUBLIC_API_DESIGN の M6f-7H-4）。モジュールパスでは
 * {@code --enable-native-access=io.github.bulixengine.desktop} が要る。
 */
module io.github.bulixengine.desktop {
    requires io.github.bulixengine.core;
    requires io.github.bulixengine.gl;
    requires io.github.bulixengine.vulkan;
    requires org.slf4j;

    provides io.github.bulixengine.platform.media.VideoDecoder with io.github.bulixengine.desktop.SystemVideoDecoder;
    provides io.github.bulixengine.platform.window.WindowSystem
            with io.github.bulixengine.desktop.win32.Win32WindowSystem, io.github.bulixengine.desktop.wayland.WaylandWindowSystem;
}
