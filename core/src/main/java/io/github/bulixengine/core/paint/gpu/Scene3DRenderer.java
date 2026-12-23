package io.github.bulixengine.core.paint.gpu;
import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.BufferUsage;
import io.github.bulixengine.platform.gpu.CullMode;
import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.platform.gpu.VertexLayout;

import io.github.bulixengine.core.kernel.gpu.PersistentVramBuffer;
import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms;
import io.github.bulixengine.core.scene3d.BlendMode3D;
import io.github.bulixengine.core.scene3d.Bloom3D;
import io.github.bulixengine.core.scene3d.CameraSpec;
import io.github.bulixengine.core.scene3d.InstancedBatcher;
import io.github.bulixengine.core.scene3d.LightDesc;
import io.github.bulixengine.core.scene3d.LinearColor;
import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.core.scene3d.Scene3DUploadPlan;
import io.github.bulixengine.core.scene3d.SceneLook;
import io.github.bulixengine.core.paint.port.PanelPixels;
import io.github.bulixengine.core.scene3d.Texture3D;
import io.github.bulixengine.core.scene3d.ViewLook;
import io.github.bulixengine.core.scene3d.ViewportSnapshot;
import io.github.bulixengine.core.scene3d.Scene3DSnapshot;
import io.github.bulixengine.core.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.scene3d.SkinRange;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * RHI ({@link GpuDevice}) 上で動く 3D インスタンスレンダラ。
 *
 * <p>世界の写しを、窓ごとの線形の HDR（RGBA16F・事前乗算）の面へ描き、{@link Scene3DPost} が背景・ブルーム・トーンマップを掛けて 8 bit の
 * sRGB の面にする。形は世界ごとに 1 つの {@link Scene3DGeometry} が変わった分だけ送り、同じ世界を映す窓が分け合う。同じ大きさで描き続ける間、
 * 自分では確保しない。</p>
 */
public final class Scene3DRenderer implements AutoCloseable {
    private static final int INITIAL_INSTANCE_CAPACITY = 256;
    /** 追加ライト配列（{@code uExtra}）の uniform ブロック内の位置（std140）。 */
    private static final int EXTRA_OFFSET = ShaderPrograms.SCENE3D.std140Offsets()[10];
    /** インスタンスの始まり（{@code uBaseInstance}）の位置。 */
    private static final int BASE_INSTANCE_OFFSET = ShaderPrograms.SCENE3D.std140Offsets()[8];
    private static final int SHADOW_OFFSET = ShaderPrograms.SCENE3D.std140Offsets()[11];
    private static final int SKIN_BASE_OFFSET = ShaderPrograms.SCENE3D.std140Offsets()[13];

    private final GpuDevice device;
    /** 4 通り: [blend ? 2 : 0 | doubleSided ? 1 : 0]。 */
    private final GpuPipeline[] pipelines = new GpuPipeline[4];
    private final Scene3DPost post;
    private final SceneImages images;
    private final Scene3DShadow shadow;
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(ShaderPrograms.SCENE3D.uniformBytes())
            .order(ByteOrder.nativeOrder());

    private GpuBuffer instanceGpuBuffer;
    /** 描く命令ごとに書き換えて結ぶ資源の組: インスタンスのバッファと骨の番号のページ・材質の画像と影の面。 */
    private final GpuBindings bindings = new GpuBindings(new GpuBuffer[2], new GpuTexture[2], uniforms);
    /** このフレームで、これまでの窓が使ったスロット数（後の窓は、この続きに書く。{@link #beginFrame} が頭へ戻す）。 */
    private int cursor;
    /** 容量を広げたときに手放した旧バッファ。同じフレームの先の窓の描画がまだ参照するので、次のフレームまで閉じない。 */
    private final java.util.List<GpuBuffer> retired = new java.util.ArrayList<>();
    private PersistentVramBuffer instanceBuffer;

    /** 窓の番号ごとの描画先と、世界の番号ごとの形。 */
    private final Map<Long, ViewTarget> targets = new HashMap<>();
    private final Map<Long, Scene3DGeometry> geometries = new HashMap<>();
    /** 描画の側の作業用（M4-5b）: 写しから作るカメラ・カリングとまとめ描きの計画（窓を 1 枚ずつ順に描くので 1 つずつ）。 */
    private final CameraSpec camera = new CameraSpec();
    private final InstancedBatcher batcher = new InstancedBatcher();
    private final Scene3DUploadPlan plan = new Scene3DUploadPlan();
    private final int[] fullRegion = new int[4];
    private ByteBuffer readbackScratch;
    private int fboReallocations;
    private int lastDrawCalls;
    private int lastInstanceCount;
    private boolean closed;

    private static final class ViewTarget implements AutoCloseable {
        /** 仕上げの後の絵（RGBA8）と、線形の HDR（MSAA なら解決先）。 */
        GpuTexture resolveTex, hdrTex;
        GpuTexture drawColor;
        GpuTexture drawDepth;
        Scene3DPost.Chain chain;
        int width;
        int height;
        int samples;
        /** ブルームの計画と、その元の広がり（ブルームが無ければ null・0）。 */
        Bloom3D.Plan bloom;
        float sigma;

        @Override
        public void close() {
            if (chain != null) { chain.close(); chain = null; }
            if (drawDepth != null) { drawDepth.close(); drawDepth = null; }
            if (drawColor != null && drawColor != hdrTex) drawColor.close();
            drawColor = null;
            if (hdrTex != null) { hdrTex.close(); hdrTex = null; }
            if (resolveTex != null) { resolveTex.close(); resolveTex = null; }
        }

        long bytes() {
            return resolveTex == null ? 0L : (long) width * height * (4 + 8 + (samples == 1 ? 0 : 8 * samples) + 4 * samples) + chain.bytes();
        }
    }

    public Scene3DRenderer(GpuDevice device) {
        this.device = device;
        for (int blend = 0; blend <= 1; blend++) {
            for (int dbl = 0; dbl <= 1; dbl++) {
                boolean premul = blend == 1;
                boolean depthWrite = !premul;
                CullMode cull = dbl == 1 ? CullMode.NONE : CullMode.BACK;
                pipelines[(blend << 1) | dbl] = device.createPipeline(new PipelineDesc(
                        ShaderPrograms.SCENE3D, premul, true, depthWrite, cull, VertexLayout.SCENE3D));
            }
        }
        post = new Scene3DPost(device);
        images = new SceneImages(device);
        shadow = new Scene3DShadow(device);
        allocateInstanceBuffer(INITIAL_INSTANCE_CAPACITY);
    }

    private void allocateInstanceBuffer(int capacity) {
        if (instanceGpuBuffer != null) {
            retired.add(instanceGpuBuffer);
        }
        long bytes = (long) capacity * InstancedBatcher.INSTANCE_STRIDE_BYTES;
        instanceGpuBuffer = device.createBuffer(new BufferDesc(bytes, BufferUsage.RECORD));
        instanceBuffer = new PersistentVramBuffer(InstancedBatcher.INSTANCE_STRIDE_BYTES, capacity, instanceGpuBuffer);
    }

    private void ensureInstanceCapacity(int needed) {
        if (needed <= instanceBuffer.capacity()) return;
        int nextCap = instanceBuffer.capacity();
        while (nextCap < needed) {
            nextCap *= 2;
        }
        allocateInstanceBuffer(nextCap);
    }

    /** 今持っている描画先・形・材質の画像・板の絵・影の面のバイト。 */
    long heldBytes() {
        long sum = images.bytes() + shadow.bytes();
        for (ViewTarget t : targets.values()) sum += t.bytes();
        for (Scene3DGeometry g : geometries.values()) sum += g.bytes();
        return sum;
    }

    /**
     * 新しいフレームの頭（{@link GpuDevice#beginFrame} ごとに 1 回。装置はフレームの実体を使い回しうるので、実体の違いでは見分けない）:
     * インスタンスの範囲を頭から使い直し、前のフレームで手放したバッファを閉じる（実体は装置が、GPU の使い終わりまで残す）。
     */
    void beginFrame() {
        images.nextFrame();
        shadow.nextFrame();
        cursor = 0;
        if (retired.isEmpty()) return;
        for (GpuBuffer old : retired) old.close();
        retired.clear();
    }

    /** これから描くフレームの写しの組 {@code shown} に無い窓の描画先と板の絵、どの窓も映していない世界の形を手放す。 */
    void keepOnly(Scene3DSnapshots shown) {
        if (targets.isEmpty()) return;
        targets.entrySet().removeIf(e -> {
            if (shown.get(e.getKey()) != null) return false;
            e.getValue().close();
            return true;
        });
        geometries.entrySet().removeIf(e -> {
            if (shown.shows(e.getKey())) return false;
            e.getValue().close();
            return true;
        });
        images.keepOnly(shown);
    }

    /** 単独のフレームを開いて描画する（テスト・単発呼び出し用）。 */
    public GpuTexture render(ViewportSnapshot view, int width, int height) {
        beginFrame();
        GpuFrame frame = device.beginFrame();
        GpuTexture out = render(frame, view, PanelPixels.NONE, width, height);
        frame.end();
        return out;
    }

    /**
     * 開いている {@link GpuFrame} 上で 3D の窓の写しを描き、合成用カラーテクスチャを返す（呼び出し前に {@link #beginFrame} を呼び、開いたパスは閉じておくこと）。
     * ワールドは読まない（M4-5b）: カメラは写しを作業用のカメラへ写して描く範囲の縦横比を入れ、カリング・まとめ描きは作業用の計画へ組む。
     */
    public GpuTexture render(GpuFrame frame, ViewportSnapshot view, PanelPixels panels, int width, int height) {
        if (closed) throw new IllegalStateException("Scene3DRenderer is closed");
        int w = Math.max(1, width);
        int h = Math.max(1, height);

        Scene3DSnapshot world = view.world();
        CameraSpec cam = view.cameraInto(camera, w, h);
        Scene3DUploadPlan plan = this.plan;
        if (!world.retain()) throw new IllegalStateException("期限の切れた 3D の写し"); // 装置が形を読む（命令を積む）間、論理の側に区間を使い回させない
        try {
            return render(frame, view, panels, world, cam, plan, w, h);
        } finally {
            world.release();
        }
    }

    private GpuTexture render(GpuFrame frame, ViewportSnapshot view, PanelPixels panels, Scene3DSnapshot world, CameraSpec cam, Scene3DUploadPlan plan,
                              int w, int h) {
        batcher.preparePlan(world, cam, plan);
        shadow.prepare(world, cam, batcher);
        int base = cursor, shadowBase = base + plan.instanceCount(), poses = shadowBase + shadow.instances();
        ensureInstanceCapacity(Math.max(1, poses + batcher.poseSlots()));

        ViewTarget target = targets.computeIfAbsent(view.id(), id -> new ViewTarget());
        ensureTargets(target, w, h, view.look());
        Scene3DGeometry geometry = geometries.computeIfAbsent(world.worldId(), id -> new Scene3DGeometry(device));
        geometry.sync(world.geometry());

        lastDrawCalls = lastInstanceCount = 0;
        if (plan.instanceCount() > 0 || shadow.on()) {
            cursor = poses + batcher.poseSlots();
            batcher.writePoses(instanceBuffer, poses);
            batcher.writeInstances(world, plan, instanceBuffer, base);
            if (shadow.on()) batcher.writeInstances(world, shadow.plan, instanceBuffer, shadowBase);
            instanceBuffer.flush();
            images.ensureWhite(frame);
            uploadImages(frame, view, panels, plan);
            writeUniforms(world, cam);
        }
        if (shadow.on()) {
            uploadImages(frame, view, panels, shadow.plan);
            GpuPass depth = shadow.begin(frame);
            writeViewProj(shadow.camera());
            draw(depth, view, geometry, shadow.plan, shadowBase, true);
            depth.end();
            writeViewProj(cam);
        }

        GpuPass pass = frame.beginPass(target.drawColor, target.drawDepth, LoadOp.CLEAR, 0, 1.0f, null);
        draw(pass, view, geometry, plan, base, false);
        pass.end();

        if (target.drawColor != target.hdrTex) {
            fullRegion[2] = w;
            fullRegion[3] = h;
            frame.copy(target.drawColor, target.hdrTex, fullRegion);
        }
        target.chain.run(frame, world.look().clearColorArgb(), view.look(), target.bloom == null ? 0f : target.bloom.offset());
        return target.resolveTex;
    }

    private void uploadImages(GpuFrame frame, ViewportSnapshot view, PanelPixels panels, Scene3DUploadPlan plan) {
        for (int i = 0, n = plan.batchCount(); i < n; i++) {
            Texture3D image = plan.batchTexture(i);
            if (image != null && image.panel() != null) images.ensurePanel(frame, view.id(), image.panel().number(), panels.image(image.panel()));
            else if (image != null) images.ensureImage(frame, image);
        }
    }

    /** 計画のまとめ描きを順に描く。{@code depthOnly} なら影の深さだけを書く（数えない）。 */
    private void draw(GpuPass pass, ViewportSnapshot view, Scene3DGeometry geometry, Scene3DUploadPlan plan, int base, boolean depthOnly) {
        GpuBuffer boundVertices = null, boundIndices = null;
        for (int batch = 0, batches = plan.batchCount(); batch < batches; batch++) {
            MeshHandle mesh = geometry.mesh(plan.batchMesh(batch));
            int instances = plan.batchSize(batch);
            if (mesh == null || instances <= 0) continue;

            SkinRange skin = mesh.skin();
            uniforms.putInt(BASE_INSTANCE_OFFSET, base + plan.batchFirst(batch));
            uniforms.putInt(SKIN_BASE_OFFSET, skin == null ? 0 : skin.first() - mesh.firstVertex()); // 頂点の番号はページの頭から数える
            bindings.records()[0] = instanceGpuBuffer;
            bindings.records()[1] = skin == null ? instanceGpuBuffer : geometry.buffer(skin.page());
            bindings.textures()[0] = images.texture(plan.batchTexture(batch), view.id());
            bindings.textures()[1] = shadow.on() && !depthOnly ? shadow.map() : images.white();
            int key = (plan.batchBlend(batch) == BlendMode3D.TRANSPARENT ? 2 : 0) | (plan.batchDoubleSided(batch) ? 1 : 0);
            pass.bind(depthOnly ? shadow.pipeline() : pipelines[key], bindings);
            GpuBuffer vertices = geometry.buffer(mesh.vertices()), indices = geometry.buffer(mesh.indices());
            if (vertices != boundVertices || indices != boundIndices) {
                pass.bindMesh(vertices, indices);
                boundVertices = vertices;
                boundIndices = indices;
            }
            pass.drawIndexedInstanced(mesh.indexCount(), (long) mesh.firstIndex() * mesh.indices().stride(), instances, mesh.firstVertex(), 0);
            if (depthOnly) continue;
            lastDrawCalls++;
            lastInstanceCount += instances;
        }
    }

    /** 1 枚の窓の全てのまとめ描きに共通の定数（インスタンスの始まりは、まとめ描きごとに書く）。 */
    private void writeUniforms(Scene3DSnapshot world, CameraSpec cam) {
        SceneLook look = world.look();
        LightDesc light = world.light();
        writeViewProj(cam);
        uniforms.position(4 * 16);
        put4(cam.viewX(), cam.viewY(), cam.viewZ(), 0f);
        put4(light.dirX(), light.dirY(), light.dirZ(), 0f);
        float k = light.intensity();
        put4(light.lightR() * k, light.lightG() * k, light.lightB() * k, 0f);
        put4(light.ambientR(), light.ambientG(), light.ambientB(), 0f);
        put4(look.blockR(), look.blockG(), look.blockB(), 0f);
        put4(look.fogNear(), look.fogScale(), cam.viewOffset(), look.fog() ? 1f : 0f);
        int fog = look.fogRgb();
        put4(LinearColor.channel(fog, 16), LinearColor.channel(fog, 8), LinearColor.channel(fog, 0), 0f);
        int extras = light.extraCount();
        uniforms.putInt(0).putInt(extras);
        uniforms.position(EXTRA_OFFSET);
        float[] extraData = light.extraData();
        for (int i = 0, n = extras * LightDesc.VEC4_PER_EXTRA * 4; i < n; i++) uniforms.putFloat(extraData[i]);
        uniforms.position(SHADOW_OFFSET);
        shadow.writeUniforms(uniforms);
        uniforms.clear();
    }

    private void writeViewProj(CameraSpec cam) {
        float[] vp = cam.viewProjMatrix();
        uniforms.clear();
        boolean z01 = device.caps().zeroToOneDepth();
        for (int c4 = 0; c4 < 16; c4 += 4) { // 上を先頭の行へ（どの API も描画先の行を上から持つ。M9-2G）
            put4(vp[c4], -vp[c4 + 1], z01 ? 0.5f * vp[c4 + 2] + 0.5f * vp[c4 + 3] : vp[c4 + 2], vp[c4 + 3]);
        }
        uniforms.clear();
    }

    private void put4(float x, float y, float z, float w) { uniforms.putFloat(x).putFloat(y).putFloat(z).putFloat(w); }

    /** レンダリング済みカラーテクスチャからトップダウン順 ARGB ピクセルを読み出す（テスト・CPU フォールバック用）。 */
    public int[] readTexturePixelsArgb(GpuTexture tex, int width, int height) {
        int[] out = new int[width * height];
        if (tex == null || width <= 0 || height <= 0) return out;
        GpuFrame frame = device.beginFrame();
        readTexturePixelsArgb(frame, tex, width, height, out);
        frame.end();
        return out;
    }

    /** 開いているフレーム上でテクスチャからトップダウン順 ARGB ピクセルを読み出す。 */
    public void readTexturePixelsArgb(GpuFrame frame, GpuTexture tex, int width, int height, int[] out) {
        int need = width * height * 4;
        if (readbackScratch == null || readbackScratch.capacity() < need) {
            readbackScratch = ByteBuffer.allocateDirect(need).order(ByteOrder.BIG_ENDIAN);
        }
        readbackScratch.clear().limit(need);
        frame.readback(tex, new int[]{0, 0, width, height}, readbackScratch);
        readbackScratch.flip();
        IntBuffer ib = readbackScratch.asIntBuffer();
        int n = width * height;
        for (int i = 0; i < n; i++) {
            out[i] = Integer.rotateRight(ib.get(i), 8);
        }
    }

    public boolean isPersistent() { return device.caps().persistentMap(); }
    public PersistentVramBuffer instanceBuffer() { return instanceBuffer; }
    public GpuBuffer instanceGpuBuffer() { return instanceGpuBuffer; }
    public int fboReallocations() { return fboReallocations; }
    public int lastDrawCalls() { return lastDrawCalls; }
    public int lastInstanceCount() { return lastInstanceCount; }

    private void ensureTargets(ViewTarget t, int width, int height, ViewLook look) {
        int wanted = look.msaaSamples();
        int samples = wanted <= 1 ? 1 : Math.min(wanted, Math.max(1, device.caps().maxSamples()));
        float sigma = look.bloom() ? look.bloomSigma() : 0f;
        boolean sized = t.resolveTex != null && t.width == width && t.height == height && t.samples == samples;
        if (sized && t.sigma == sigma) return;
        Bloom3D.Plan plan = look.bloom() ? Bloom3D.plan(sigma, width, height) : null;
        int levels = plan == null ? 0 : plan.levels(), had = t.bloom == null ? 0 : t.bloom.levels();
        t.bloom = plan;
        t.sigma = sigma;
        if (sized && levels == had) return;
        if (!sized) {
            t.close();
            t.width = width;
            t.height = height;
            t.samples = samples;
            t.resolveTex = device.createTexture(TextureDesc.rgba8Linear(width, height, true));
            t.hdrTex = device.createTexture(new TextureDesc(width, height, TextureFormat.RGBA16F, true, 1, FilterMode.LINEAR));
            t.drawColor = samples == 1 ? t.hdrTex
                    : device.createTexture(new TextureDesc(width, height, TextureFormat.RGBA16F, true, samples, FilterMode.NEAREST));
            t.drawDepth = device.createTexture(new TextureDesc(width, height, TextureFormat.DEPTH24, true, samples, FilterMode.NEAREST));
            fboReallocations++;
        }
        if (t.chain != null) t.chain.close();
        t.chain = post.new Chain(t.hdrTex, t.resolveTex, levels);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (ViewTarget t : targets.values()) t.close();
        targets.clear();
        for (Scene3DGeometry g : geometries.values()) g.close();
        geometries.clear();
        images.close();
        shadow.close();
        if (instanceGpuBuffer != null) {
            instanceGpuBuffer.close();
            instanceGpuBuffer = null;
        }
        for (GpuBuffer old : retired) old.close();
        retired.clear();
        post.close();
        for (int i = 0; i < pipelines.length; i++) {
            if (pipelines[i] != null) {
                pipelines[i].close();
                pipelines[i] = null;
            }
        }
    }
}
