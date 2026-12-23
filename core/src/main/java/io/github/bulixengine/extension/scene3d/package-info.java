/**
 * 公式の 3D 拡張の Java API（3D の世界を Java で組み立てて動かし、HTML の {@code <viewport-3d>} に映して操作を受ける。名前と形は Three.js にそろえる）。
 *
 * <p><b>安定度</b>: 安定。入口は {@link io.github.bulixengine.extension.scene3d.Scene3D}。物はどれも場面
 * （{@link io.github.bulixengine.extension.scene3d.Scene}）が作り、エンジンの中の 1 つの場面を指す取っ手なので、glTF の物も同じ型で見える。
 * {@code Vector3}・{@code Quaternion}・{@code Matrix4}・{@code Color}・{@code BufferAttribute} は利用者が作る値。</p>
 */
package io.github.bulixengine.extension.scene3d;
