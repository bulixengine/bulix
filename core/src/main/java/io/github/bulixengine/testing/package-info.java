/**
 * UI の試験の道具（入力の台本・差分・基準・再生）（PUBLIC_API_DESIGN の M6f-4B）。
 *
 * <p><b>安定度</b>: 試験中（全ての型に {@code @ApiStatus.Experimental}）。基準や報告の書式は小版でも変わることがある。</p>
 *
 * <p><b>実装する者</b>: エンジンだけが実装する口には {@code @ApiStatus.NonExtendable} を付ける（後の版で抽象メソッドを
 * 足すことがある。利用者は実装しない）。印の無い、実装できる口（拡張・呼び戻し・資源の提供・装置）は利用者や装置の実装者が
 * 実装してよく、小版（2.x）では既定の実装を持つメソッドだけを足す。</p>
 */
package io.github.bulixengine.testing;
