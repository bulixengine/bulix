/**
 * Windows の窓。窓の手続きを受け、入力・IME・クリップボード・ドラッグ＆ドロップと、描いた絵の表示を受け持つ。
 *
 * <p>描画先は CPU（{@code Win32Pixels}）・GL（{@code Win32GlTarget}）・Vulkan（{@code Win32VkTarget}）。CPU で開いた窓は {@link Win32GlUpgrade} が GL に替える。</p>
 *
 * <p><b>入口</b>: {@link Win32WindowSystem}・{@link Win32Window}・{@link Win32Handles}。<b>次に読む</b>: {@code desktop.gl}・{@code vulkan}。</p>
 */
package io.github.bulixengine.desktop.win32;
