/**
 * エンジンとビュー（{@code BulixEngine}・{@code View}）・入力・フレーム・出力・寿命・資源の予算
 * （PUBLIC_API_DESIGN の M6f-2・M6f-4）。
 *
 * <p><b>安定度</b>: 安定。{@code web}・{@code extension}・{@code platform} に依存する。</p>
 *
 * <p><b>実装する者</b>: エンジンだけが実装する口には {@code @ApiStatus.NonExtendable} を付ける（後の版で抽象メソッドを
 * 足すことがある。利用者は実装しない）。印の無い、実装できる口（拡張・呼び戻し・資源の提供・装置）は利用者や装置の実装者が
 * 実装してよく、小版（2.x）では既定の実装を持つメソッドだけを足す。</p>
 *
 * <p><b>答えの record</b>: エンジンが返す {@code EditState}・{@code FocusInfo}・{@code DragState}・{@code HitResult}・{@code ResourceUsage} などの
 * record は、小版で項目が増えることがある。名前の付いた読み口（{@code edit.selectionStart()}）で読み、コンストラクタで作ったり、
 * {@code instanceof EditState(var a, var b, …)} の形で全ての項目を並べて分解したりしない。</p>
 */
package io.github.bulixengine.host;
