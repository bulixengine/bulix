/**
 * 窓の系。OS の窓を開き、出来事を渡す。
 *
 * <p><b>主な型</b>: {@link WindowSystem}・{@link PlatformWindow}・{@link WindowEvents}。</p>
 *
 * <p>{@code WindowSystem} は {@code ServiceLoader} で見つけ、{@code priority()} の大きい方を先に使う。</p>
 *
 * <p>CPU で開いた窓を後から GPU に替えられる系は、{@code gpuUpgrade()} で {@link GpuUpgrade} を渡す（窓が早く出る）。</p>
 */
package io.github.bulixengine.spi.window;
