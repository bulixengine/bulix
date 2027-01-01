package io.github.bulixengine.api.frame;

import org.jetbrains.annotations.ApiStatus;

/** {@link TextureHandle} のネイティブハンドルの意味。 */
@ApiStatus.AvailableSince("2.0")
public enum TextureKind {
    /** OpenGL のテクスチャ名（{@code GLuint}）。描いたコンテキストと共有されたコンテキストで使える。 */
    OPENGL_TEXTURE,
    /** Vulkan の {@code VkImage}。 */
    VULKAN_IMAGE,
    /** ホストが渡した装置（{@code HostGpu#device}）が、そのテクスチャに付けた番号（{@code GpuDevice#nativeHandle}）。 */
    HOST_TEXTURE
}
