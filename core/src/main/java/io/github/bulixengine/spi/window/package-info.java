/**
 * 窓の系。OS の窓を開き、出来事を渡す。
 *
 * <p><b>主な型</b>: {@link WindowSystem}・{@link PlatformWindow}・{@link WindowEvents}。</p>
 *
 * <p>{@code WindowSystem} は {@code ServiceLoader} で見つけ、{@code priority()} の大きい方を先に使う。</p>
 */
package io.github.bulixengine.spi.window;
