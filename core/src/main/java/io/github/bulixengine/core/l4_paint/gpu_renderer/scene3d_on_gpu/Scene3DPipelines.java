package io.github.bulixengine.core.l4_paint.gpu_renderer.scene3d_on_gpu;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.Scene3DKind;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.Scene3DPrograms;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuPipelines;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.CompareOp;
import io.github.bulixengine.spi.gpu.description.CullMode;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.VertexLayout;

/**
 * 3D の物を描く口（{@link Scene3DRenderer} の部品。BX-405C）: シェーダーの種類（{@link Scene3DPrograms}）と重ね方の設定の組ごとに 1 つを、初めに要るときに
 * 借りて、番号で引く。組み立ては重いので、物が見えた時やライトを点けた時でなく、材質やライトが世界に入った時に済ませる（{@link #ready}）。
 */
final class Scene3DPipelines {
    /** {@link #index} が使うビット（重ね方 2・奥行きの比べ方 3・奥行きと色の書き込み・両面・骨・種類 3）。 */
    private static final int BITS = 12;

    private final GpuPipelines open;
    private final GpuPipeline[] looks = new GpuPipeline[1 << BITS], depth = new GpuPipeline[2];

    Scene3DPipelines(GpuPipelines open) {
        this.open = open;
    }

    /** 世界 {@code world} の全ての材質の口を、直射の光のある・無いのうち、なりうる方の全てで開く（パスの外で呼ぶ。{@code skinned} なら、骨で動く形のものも）。 */
    void ready(Scene3DSnapshot world, boolean skinned) {
        MaterialDesc[] materials = world.materials();
        for (int i = 1; i < materials.length; i++) { // 0 番は、材質を付けていない物の既定。使う物があれば、描く前に開く
            if (world.mayBe(false)) ready(materials[i], world.kind(materials[i], false), skinned);
            if (world.mayBe(true)) ready(materials[i], world.kind(materials[i], true), skinned);
        }
    }

    private void ready(MaterialDesc look, Scene3DKind kind, boolean skinned) {
        of(look, kind, false);
        if (skinned) of(look, kind, true);
    }

    /** 材質 {@code look} の形（{@code skin} なら骨で動く）を、種類 {@code kind} のシェーダーで描く口。 */
    GpuPipeline of(MaterialDesc look, Scene3DKind kind, boolean skin) {
        int at = index(look, kind, skin);
        GpuPipeline p = looks[at];
        if (p == null) {
            looks[at] = p = open.of(new PipelineDesc(Scene3DPrograms.of(kind, skin), look.blend(), look.state().depthFunc(),
                    look.writesDepth(), look.state().colorWrite(), look.doubleSided() ? CullMode.NONE : CullMode.BACK, VertexLayout.SCENE3D));
        }
        return p;
    }

    /** 影の深さだけを書く口。裏の面も描く（開いた形の内側に入った光も、その形で止まる）。 */
    GpuPipeline depth(boolean skin) {
        int at = skin ? 1 : 0;
        if (depth[at] == null) {
            depth[at] = open.of(new PipelineDesc(Scene3DPrograms.of(Scene3DKind.DEPTH, skin), BlendOp.NONE, CompareOp.LESS, true, true, CullMode.NONE, VertexLayout.SCENE3D));
        }
        return depth[at];
    }

    private static int index(MaterialDesc look, Scene3DKind kind, boolean skin) {
        return look.blend().ordinal() << 10 | look.state().depthFunc().ordinal() << 7 | (look.writesDepth() ? 64 : 0) | (look.state().colorWrite() ? 32 : 0)
                | (look.doubleSided() ? 16 : 0) | (skin ? 8 : 0) | kind.ordinal();
    }
}
