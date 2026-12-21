/**
 * 装置の契約（GPU・窓・転送・動画の復号・音の出口・OS の呼び出し）と低水準の値の型
 * （PUBLIC_API_DESIGN の M6f-1・M6f-7A）。
 *
 * <p><b>安定度と版</b>: 装置の実装者向けの契約。版の番号は {@code bulix-core} と同じで、公式の装置のモジュール
 * （{@code bulix-gl}・{@code bulix-lwjgl}・{@code bulix-vulkan}・{@code bulix-desktop}）は同じ版の {@code bulix-core} とだけ
 * 組み合わせる（候補は 5 成果物を同じ版で検証する。M6f-7H-6）。第三者の実装者への互換は、小版では既定の実装を持つメソッドの
 * 追加までに留め、抽象メソッドの追加と署名の変更は主版で行う。{@code GpuBackendProvider}・{@code WindowSystem} の
 * {@code priority()} はどちらも大きいほど先。</p>
 *
 * <p><b>実装する者</b>: エンジンだけが実装する口には {@code @ApiStatus.NonExtendable} を付ける（後の版で抽象メソッドを
 * 足すことがある。利用者は実装しない）。印の無い、実装できる口（拡張・呼び戻し・資源の提供・装置）は利用者や装置の実装者が
 * 実装してよく、小版（2.x）では既定の実装を持つメソッドだけを足す。</p>
 */
package io.github.bulixengine.platform;
