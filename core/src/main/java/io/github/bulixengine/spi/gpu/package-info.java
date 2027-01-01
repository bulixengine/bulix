/**
 * GPU の装置（OpenGL・Vulkan・ホスト自身の描画エンジン）。
 *
 * <p><b>主な型</b>: {@link GpuBackendProvider}・{@link GpuDevice}・{@link GpuSurface}・{@link HostGpu}。</p>
 *
 * <p>{@code GpuBackendProvider} は {@code ServiceLoader} で見つけ、{@code priority()} の大きい方を先に使う。</p>
 */
package io.github.bulixengine.spi.gpu;
