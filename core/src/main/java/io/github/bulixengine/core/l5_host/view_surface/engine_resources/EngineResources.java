package io.github.bulixengine.core.l5_host.view_surface.engine_resources;

import io.github.bulixengine.core.l3_layout.LayoutWorkers;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuShared;
import io.github.bulixengine.core.l4_paint.image_resources.ImageStore;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.platform.media.VideoDecoder;

/**
 * 1 つのエンジンのビューが分け合うもの: 配置の作業スレッド・画素の資源の総予算・復号した画像の置き場・GPU の物の置き場（画像とシェーダー）・動画の復号の口・GPU の装置と、公開のエンジン。作る・閉じるのは
 * {@code EngineRuntime}、ビュー（{@code EngineSurface}）は使うだけで、エンジンの実体を知らない。
 */
public record EngineResources(BulixEngine owner, LayoutWorkers workers, EngineBudget budget, ImageStore images, GpuShared gpu, VideoDecoder videoDecoder, EngineDevices devices) {
    public ResourcePool pool() { return budget.pool(); }
}
