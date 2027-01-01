/**
 * エンジンとビュー。始めるときはここだけでよい。
 *
 * <p><b>主な型</b>: {@link BulixEngine}・{@link View}・{@link ViewLifecycleListener}。</p>
 *
 * <p>{@code api} は<b>呼ぶ側</b>の面で、機能ごとの棚に平らに分けてある。読む順は無く、使う棚だけを import すればよい。作って差し込む側の面は {@code spi}。 エンジンだけが実装する型には {@code @ApiStatus.NonExtendable} の印がある。エンジンが返す record は小版で項目が増えることがあるので、名前の付いた読み口で読む。</p>
 */
package io.github.bulixengine.api;
