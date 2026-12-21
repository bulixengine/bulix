/**
 * Vulkan 1.1 の描画器（{@code bulix-vulkan}。Java 25 の FFM で呼ぶ）。GPU をサービスで出し、描画器のパッケージは窓の面に Vulkan で
 * 描くデスクトップのモジュールにだけ出す（計画書 PUBLIC_API_DESIGN の M6f-7H-4）。モジュールパスでは
 * {@code --enable-native-access=io.github.bulixengine.vulkan} が要る。
 */
module io.github.bulixengine.vulkan {
    requires io.github.bulixengine.core;

    exports io.github.bulixengine.vulkan to io.github.bulixengine.desktop;

    provides io.github.bulixengine.platform.gpu.GpuBackendProvider with io.github.bulixengine.vulkan.VkBackendProvider;
}
