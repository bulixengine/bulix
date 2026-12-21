/**
 * エンジンとビュー（{@code BulixEngine}・{@code View}）・入力・フレーム・出力・寿命・資源の予算
 * （PUBLIC_API_DESIGN の M6f-2・M6f-4）。
 *
 * <p><b>安定度</b>: 安定。{@code web}・{@code extension}・{@code platform} に依存する。</p>
 *
 * <p><b>実装する者</b>: エンジンだけが実装する口には {@code @ApiStatus.NonExtendable} を付ける（後の版で抽象メソッドを
 * 足すことがある。利用者は実装しない）。印の無い、実装できる口（拡張・呼び戻し・資源の提供・装置）は利用者や装置の実装者が
 * 実装してよく、小版（2.x）では既定の実装を持つメソッドだけを足す。</p>
 */
package io.github.bulixengine.host;
