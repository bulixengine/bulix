/**
 * 拡張（要素・振る舞い・描く中身・資源の提供）（PUBLIC_API_DESIGN の M6f-5）。
 *
 * <p><b>安定度</b>: 安定。{@code web} と自分の値の型だけに依存する。描き手へ渡す値（{@code HostDrawSlot}・
 * {@code HostTextRun}）は後の版で項目が増えるので record にせず、組み立て（{@code builder}）と読み取りだけを公開する。</p>
 *
 * <p><b>実装する者</b>: エンジンだけが実装する口には {@code @ApiStatus.NonExtendable} を付ける（後の版で抽象メソッドを
 * 足すことがある。利用者は実装しない）。印の無い、実装できる口（拡張・呼び戻し・資源の提供・装置）は利用者や装置の実装者が
 * 実装してよく、小版（2.x）では既定の実装を持つメソッドだけを足す。</p>
 */
package io.github.bulixengine.extension;
