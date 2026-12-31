/**
 * 層 4: 描画。断片の木を不変の描画シーンにし、たどって、CPU か GPU の描画器へ渡す。
 *
 * <p><b>入口</b>: {@link RenderBackend}。<b>次に読む</b>: {@code l4_paint.scene_building}・{@code l4_paint.scene_traversal}・{@code l4_paint.software_renderer}・{@code l4_paint.gpu_renderer}。</p>
 */
package io.github.bulixengine.core.l4_paint;
