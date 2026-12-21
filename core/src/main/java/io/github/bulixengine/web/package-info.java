/**
 * Web の型（DOM・HTML の要素・CSSOM・Window・観測者・メディアの操作）。名前は Web IDL にそろえる
 * （PUBLIC_API_DESIGN の M6f-1・M6f-3）。
 *
 * <p><b>安定度</b>: 安定。他の公開の面に依存しない。</p>
 *
 * <p><b>実装する者</b>: エンジンだけが実装する口には {@code @ApiStatus.NonExtendable} を付ける（後の版で抽象メソッドを
 * 足すことがある。利用者は実装しない）。印の無い、実装できる口（拡張・呼び戻し・資源の提供・装置）は利用者や装置の実装者が
 * 実装してよく、小版（2.x）では既定の実装を持つメソッドだけを足す。</p>
 */
package io.github.bulixengine.web;
