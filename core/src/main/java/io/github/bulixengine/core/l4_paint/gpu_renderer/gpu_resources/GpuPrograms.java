package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 組み立てたシェーダーの置き場（BX-403。計画書 §2.3・§2.4）。エンジンが 1 つ持ち、同じ装置の組（{@link GpuDevice#shareGroup}）の上の描画器は、同じ
 * シェーダーを 1 度だけ組み立てる（ビューを開く時間のほとんどは、シェーダーの組み立てだった）。描画器はそれぞれ、自分の装置の描く口を開いて閉じる
 * （{@link GpuPipelines}）。組み立てた物が壊れるのは、最後の 1 つが閉じて、それぞれの装置が使い終えた後。スレッドセーフ。
 */
final class GpuPrograms {
    /** 装置の組とシェーダー（頂点の並びはシェーダーごとに 1 つ。違えば装置が断る。重ね方などの描き方は、装置が描く口ごとに分ける）。 */
    private record Key(Object group, ShaderProgram shader) {}

    /** 開いた描く口 1 つと、それを開いた装置。 */
    private record Use(GpuDevice device, GpuPipeline pipeline) {}

    private final Map<Key, List<Use>> open = new HashMap<>();

    private static Key key(GpuDevice device, PipelineDesc desc) {
        return new Key(device.shareGroup(), desc.shader());
    }

    /** {@code desc} の描く口を {@code device} で開く（同じシェーダーの描く口が開いていれば、その組み立てを使う）。 */
    synchronized GpuPipeline open(GpuDevice device, PipelineDesc desc) {
        List<Use> uses = open.get(key(device, desc));
        GpuPipeline p = uses == null ? device.createPipeline(desc) : device.sharePipeline(desc, uses.get(0).pipeline());
        open.computeIfAbsent(key(device, desc), k -> new ArrayList<>()).add(new Use(device, p));
        return p;
    }

    /** {@link #open} で開いた描く口を閉じる。 */
    synchronized void close(GpuDevice device, GpuPipeline pipeline) {
        forget(device, pipeline);
        pipeline.close();
    }

    /** 閉じずに一覧から外す（装置の文脈へもう入れない: 物は文脈と一緒に消えるので、ほかの描画器はこれを使って開かない）。 */
    synchronized void forget(GpuDevice device, GpuPipeline pipeline) {
        Key key = key(device, pipeline.desc());
        List<Use> uses = open.get(key);
        if (uses != null && uses.removeIf(u -> u.pipeline() == pipeline) && uses.isEmpty()) open.remove(key);
    }
}
