package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;

/**
 * 描画器が分け合う GPU の物の置き場（BX-403）: 書き換えない画像と、組み立てたシェーダーと、作業用の層。エンジンが 1 組を持ち、全てのビューの描画器を作るときに渡す
 * （分け合えるのは同じ装置の組の中だけで、それは置き場が見分ける）。窓と、エンジンの無い描画器は自分だけの 1 組を持つ（{@link #alone}）。
 *
 * @param own 1 つの描画器だけのもの（使用量は、その描画器の勘定に数える）
 */
public record GpuShared(GpuImages images, GpuPrograms programs, GpuLayerPool layers, boolean own) implements AutoCloseable {
    /** エンジンの置き場（使用量は予算 {@code pool} に数える）。 */
    public static GpuShared of(ResourcePool pool) {
        return of(GpuImages.of(pool), pool);
    }

    /** 画像の置き場を渡す（試験: 上限を替える）。 */
    public static GpuShared of(GpuImages images, ResourcePool pool) {
        return new GpuShared(images, new GpuPrograms(), GpuLayerPool.of(pool), false);
    }

    /** 1 つの描画器だけの置き場。 */
    public static GpuShared alone() {
        return new GpuShared(GpuImages.of(ResourcePool.unlimited()), new GpuPrograms(), GpuLayerPool.alone(), true);
    }

    /** 勘定を閉じる（描画器は先に全て閉じてある）。 */
    @Override
    public void close() {
        images.close();
        layers.close();
    }
}
