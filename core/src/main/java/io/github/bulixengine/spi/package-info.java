/**
 * 作った物をまとめて、ビューへ登録する入口。
 *
 * <p><b>主な型</b>: {@link Extension}・{@link ExtensionContext}。</p>
 *
 * <p>{@code spi} は<b>機能や装置を作って差し込む側</b>の面で、作る物ごとの棚に分けてある。使うだけなら要らない。呼ぶ側の面は {@code api}。 実装してよい型は {@code @ApiStatus.NonExtendable} の印が無いもので、小版（2.x）では既定の実装を持つメソッドだけを足す。</p>
 */
package io.github.bulixengine.spi;
