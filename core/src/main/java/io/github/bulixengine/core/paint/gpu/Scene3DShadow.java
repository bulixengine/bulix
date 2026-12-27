package io.github.bulixengine.core.paint.gpu;

import io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms;
import io.github.bulixengine.core.scene3d.CameraSpec;
import io.github.bulixengine.core.scene3d.InstancedBatcher;
import io.github.bulixengine.core.scene3d.Scene3DSnapshot;
import io.github.bulixengine.core.scene3d.Scene3DUploadPlan;
import io.github.bulixengine.core.scene3d.ShadowCamera;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.CompareOp;
import io.github.bulixengine.platform.gpu.CullMode;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.gpu.VertexLayout;
import java.nio.ByteBuffer;

/**
 * 主ライト（指向性）の影のパス（{@link Scene3DRenderer} の部品）: 影のカメラ（{@link ShadowCamera}）から影を落とす物を描き、深さを 1 枚の面
 * （{@link ShadowCamera#SIZE} 四方。RGBA8 の 3 成分に 24 ビットで詰める）へ書く。面は 1 枚だけ持ち、窓ごとに描き直して使い回す。影のある
 * 世界を描くまで作らず、しばらく使わなければ手放す。
 */
final class Scene3DShadow implements AutoCloseable {
    private final OwnedResources mine = new OwnedResources();
    private final OwnedTextures textures;
    /** 裏の面も描く（開いた形の内側に入った光も、その形で止まる）。 */
    private final GpuPipeline pipeline;
    private final ShadowCamera fit = new ShadowCamera();
    final Scene3DUploadPlan plan = new Scene3DUploadPlan();
    private GpuTexture map, depth;
    private int idle;
    private boolean on;

    Scene3DShadow(GpuDevice device) {
        pipeline = mine.own(device.createPipeline(new PipelineDesc(ShaderPrograms.SCENE3D_SHADOW, BlendOp.NONE, CompareOp.LESS, true, true,
                CullMode.NONE, VertexLayout.SCENE3D)));
        textures = mine.own(new OwnedTextures(device));
    }

    void nextFrame() {
        if (map != null && ++idle > SceneImages.IDLE_FRAMES) closeMap();
    }

    /** この世界の影の計画を立てる（影が要らなければ計画は空）。{@link InstancedBatcher#preparePlan} の後に呼ぶ。 */
    void prepare(Scene3DSnapshot world, CameraSpec view, InstancedBatcher batcher) {
        on = fit.fit(world, view);
        if (on) batcher.prepareShadowPlan(world, fit.camera(), plan);
        on = on && plan.instanceCount() > 0;
    }

    boolean on() { return on; }

    /** 描くスロットの数。 */
    int instances() { return on ? plan.instanceCount() : 0; }

    CameraSpec camera() { return fit.camera(); }

    GpuTexture map() { return map; }

    GpuPipeline pipeline() { return pipeline; }

    GpuPass begin(GpuFrame frame) {
        if (map == null) {
            int n = ShadowCamera.SIZE;
            map = textures.create(new TextureDesc(n, n, TextureFormat.RGBA8, true, 1, FilterMode.NEAREST), // 2 枚そろわなければ持たない
                    m -> depth = textures.create(new TextureDesc(n, n, TextureFormat.DEPTH24, true, 1, FilterMode.NEAREST)));
        }
        idle = 0;
        return frame.beginPass(map, depth, LoadOp.CLEAR, 0xFFFFFFFF, 1.0f, null);
    }

    /** ワールドの点から影の面の (u, v, 深さ) への 3 行と、(有無, 1 画素の長さ, 面の 1 辺, 深さのずらし) を {@code out} の今の位置へ。 */
    void writeUniforms(ByteBuffer out) {
        if (!on) {
            for (int i = 0; i < 16; i++) out.putFloat(0f);
            return;
        }
        float[] m = fit.camera().viewProjMatrix();
        for (int r = 0; r < 3; r++) {
            float k = r == 1 ? -0.5f : 0.5f; // 面の行は上から
            for (int c = 0; c < 16; c += 4) out.putFloat(k * m[c + r] + (c == 12 ? 0.5f : 0f));
        }
        out.putFloat(1f).putFloat(fit.texel()).putFloat(ShadowCamera.SIZE).putFloat(0.5f * fit.texel() / fit.depth());
    }

    long bytes() { return map == null ? 0L : 8L * ShadowCamera.SIZE * ShadowCamera.SIZE; }

    private void closeMap() {
        map = depth = null;
        textures.releaseAll();
    }

    @Override
    public void close() {
        map = depth = null;
        mine.close();
    }
}
