/**
 * 診断の読み取り（スタイル・断片・シーン・計測）（PUBLIC_API_DESIGN の M6f-4C）。
 *
 * <p><b>安定度</b>: 試験中（全ての型に {@code @ApiStatus.Experimental}）。報告の record は小版でも項目が増える・変わる
 * ことがある。試験の範囲は {@code Inspector.of(view)} の読み取りと、無効のときに走査や起床を増やさないことまで。</p>
 *
 * <p><b>実装する者</b>: エンジンだけが実装する口には {@code @ApiStatus.NonExtendable} を付ける（後の版で抽象メソッドを
 * 足すことがある。利用者は実装しない）。印の無い、実装できる口（拡張・呼び戻し・資源の提供・装置）は利用者や装置の実装者が
 * 実装してよく、小版（2.x）では既定の実装を持つメソッドだけを足す。</p>
 */
package io.github.bulixengine.inspect;
