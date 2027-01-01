/**
 * Linux の Wayland の窓。コンポジタの物を受け取り、窓・席の入力・クリップボードと、描いた絵の表示を受け持つ。
 *
 * <p>描画先は CPU（{@code WaylandShmTarget}）と GPU（{@code WaylandGpuTarget}。EGL か Vulkan）。CPU で開いた窓は {@link WaylandGlUpgrade} が EGL に替える。</p>
 *
 * <p><b>入口</b>: {@link WaylandWindowSystem}・{@link WaylandWindow}・{@link WaylandSeat}。<b>次に読む</b>: {@code desktop.wayland.wire_protocol}・{@code desktop.wayland.drawn_frame}・{@code desktop.wayland.keyboard}。</p>
 */
package io.github.bulixengine.desktop.wayland;
