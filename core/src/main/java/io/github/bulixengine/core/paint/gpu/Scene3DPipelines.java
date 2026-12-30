package io.github.bulixengine.core.paint.gpu;

import io.github.bulixengine.core.kernel.gpu.shader.Scene3DKind;
import io.github.bulixengine.core.kernel.gpu.shader.Scene3DPrograms;
import io.github.bulixengine.core.scene3d.MaterialDesc;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.CompareOp;
import io.github.bulixengine.platform.gpu.CullMode;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.VertexLayout;

/**
 * 3D の物を描く口（{@link Scene3DRenderer} の部品。M9-13C）: シェーダーの種類（{@link Scene3DPrograms}）と重ね方の設定の組ごとに 1 つを、初めに要るときに
 * 借りて、番号で引く。組み立ては重いので、物が見えた時でなく、材質が世界に入った時に済ませる（{@link #ready}）。
 */
final class Scene3DPipelines {
    /** {@link #index} が使うビット（重ね方 2・奥行きの比べ方 3・奥行きと色の書き込み・両面・骨・種類 2）。 */
    private static final int BITS = 11;

    private final GpuPipelines open;
    private final GpuPipeline[] looks = new GpuPipeline[1 << BITS], depth = new GpuPipeline[2];

    Scene3DPipelines(GpuPipelines open) {
        this.open = open;
    }

    /** 材質 {@code materials} の全ての口を開く（パスの外で呼ぶ。{@code skinned} なら、骨で動く形のものも）。 */
    void ready(MaterialDesc[] materials, boolean skinned) {
        for (int i = 1; i < materials.length; i++) { // 0 番は、材質を付けていない物の既定。使う物があれば、描く前に開く
            of(materials[i], false);
            if (skinned) of(materials[i], true);
        }
    }

    /** 材質 {@code look} の形（{@code skin} なら骨で動く）を描く口。 */
    GpuPipeline of(MaterialDesc look, boolean skin) {
        int at = index(look, skin);
        GpuPipeline p = looks[at];
        if (p == null) {
            looks[at] = p = open.of(new PipelineDesc(Scene3DPrograms.of(look.kind(), skin), look.blend(), look.state().depthFunc(),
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

    private static int index(MaterialDesc look, boolean skin) {
        return look.blend().ordinal() << 9 | look.state().depthFunc().ordinal() << 6 | (look.writesDepth() ? 32 : 0) | (look.state().colorWrite() ? 16 : 0)
                | (look.doubleSided() ? 8 : 0) | (skin ? 4 : 0) | look.kind().ordinal();
    }
}
