package io.github.bulixengine.core.l4_paint.gpu_renderer.scene3d_on_gpu;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuOwnership;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuPipelines;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.OwnedTextures;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.SceneImages;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.description.FilterMode;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.PersistentVramBuffer;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.gpu.GpuBindings;
import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuPass;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.Scene3DPrograms;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.Fog3D;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.Bloom3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.DrawState;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.InstancedBatcher;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.LightDesc;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.Scene3DUploadPlan;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.SceneLook;
import io.github.bulixengine.core.l4_paint.renderer_ports.PanelPixels;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.ViewLook;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.l1_base.scene3d.geometry.SkinRange;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.WorkingColor;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * RHI ({@link GpuDevice}) 上で動く 3D インスタンスレンダラ。
 *
 * <p>世界の写しを、窓ごとの計算の値の HDR（{@link WorkingColor}。RGBA16F・事前乗算）の面へ描き、{@link Scene3DPost} が背景・ブルーム・トーンマップを掛けて 8 bit の
 * sRGB の面にする。形は世界ごとに 1 つの {@link Scene3DGeometry} が変わった分だけ送り、同じ世界を映す窓が分け合う。同じ大きさで描き続ける間、
 * 自分では確保しない。</p>
 */
public final class Scene3DRenderer implements AutoCloseable {
    private static final int INITIAL_INSTANCE_CAPACITY = 256;
    /** 定数の塊の中の位置（{@link Scene3DPrograms}）。 */
    private static final int CAMERA = Scene3DPrograms.offset("uCameraPos"), DISPLAY = Scene3DPrograms.offset("uDisplay"), FLAGS = Scene3DPrograms.offset("uFlags"),
            CUTOFF = Scene3DPrograms.offset("uCutoff"), SKIN_BASE = Scene3DPrograms.offset("uSkinBase"), LIGHTING = Scene3DPrograms.offset("uAmbientColor"),
            SHADOW = Scene3DPrograms.offset("uShadow"), EXTRA = Scene3DPrograms.offset("uExtra"), EXTRA_COUNT = Scene3DPrograms.offset("uExtraCount");

    private final GpuDevice device;
    /** 自分が開いた全ての物（部品・バッファ・窓の描画先・世界の形）。表は使うために指すだけ。 */
    private final OwnedResources mine = new OwnedResources();
    private final Scene3DPipelines pipelines;
    private final Scene3DPost post;
    private final SceneImages images;
    private final Scene3DShadow shadow;
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(Scene3DPrograms.uniformBytes()).order(ByteOrder.nativeOrder());

    private GpuBuffer instanceGpuBuffer;
    /** 書き換えて結ぶ資源の組: インスタンスのバッファと骨の番号のページ・材質の画像と光の表と影の面。 */
    private final GpuBindings bindings = new GpuBindings(new GpuBuffer[2], new GpuTexture[3], uniforms);
    /** このフレームで、これまでの窓が使ったスロット数（後の窓は、この続きに書く。{@link #beginFrame} が頭へ戻す）。 */
    private int cursor;
    /** 容量を広げたときに手放した旧バッファ。同じフレームの先の窓の描画がまだ参照するので、次のフレームまで閉じない。 */
    private final java.util.List<GpuBuffer> retired = new java.util.ArrayList<>();
    private PersistentVramBuffer instanceBuffer;

    /** 窓の番号ごとの描画先と、世界の番号ごとの形。 */
    private final Map<Long, ViewTarget> targets = new HashMap<>();
    private final Map<Long, Scene3DGeometry> geometries = new HashMap<>();
    /** 描画の側の作業用（BX-248B）: 写しから作るカメラ・カリングとまとめ描きの計画（窓を 1 枚ずつ順に描くので 1 つずつ）。 */
    private final CameraSpec camera = new CameraSpec();
    private final InstancedBatcher batcher = new InstancedBatcher();
    private final Scene3DUploadPlan plan = new Scene3DUploadPlan();
    private final int[] fullRegion = new int[4];
    private ByteBuffer readbackScratch;
    private int fboReallocations;
    private int lastDrawCalls;
    private int lastInstanceCount;
    private boolean closed;

    /** 窓 1 枚の描画先（大きさか標本の数が変われば作り直す）。 */
    private static final class ViewTarget implements AutoCloseable {
        private final OwnedResources mine = new OwnedResources();
        /** 仕上げの後の絵（RGBA8）と、計算の値の HDR（MSAA なら解決先）。 */
        final GpuTexture resolveTex, hdrTex;
        final GpuTexture drawColor;
        final GpuTexture drawDepth;
        final int width, height, samples;
        Scene3DPost.Chain chain;
        /** ブルームの計画と、その元の広がり（ブルームが無ければ null・-1）。 */
        Bloom3D.Plan bloom;
        float sigma;

        ViewTarget(GpuDevice device, int width, int height, int samples) {
            this.width = width;
            this.height = height;
            this.samples = samples;
            OwnedTextures textures = mine.own(new OwnedTextures(device));
            try {
                resolveTex = textures.create(TextureDesc.rgba8Linear(width, height, true));
                hdrTex = textures.create(new TextureDesc(width, height, TextureFormat.RGBA16F, true, 1, FilterMode.LINEAR));
                drawColor = samples == 1 ? hdrTex : textures.create(new TextureDesc(width, height, TextureFormat.RGBA16F, true, samples, FilterMode.NEAREST));
                drawDepth = textures.create(new TextureDesc(width, height, TextureFormat.DEPTH24, true, samples, FilterMode.NEAREST));
            } catch (RuntimeException | Error e) {
                mine.closeAfter(e);
                throw e;
            }
        }

        /** 仕上げのパスの列を、広がり {@code sigma} のブルーム（-1 なら無し）に合わせる（段の数が変わったときだけ作り直す）。 */
        void bloom(Scene3DPost post, float sigma) {
            if (chain != null && this.sigma == sigma) return;
            Bloom3D.Plan plan = sigma >= 0f ? Bloom3D.plan(sigma, width, height) : null;
            int levels = plan == null ? 0 : plan.levels();
            if (chain == null || chain.levels != levels) {
                Scene3DPost.Chain old = chain;
                chain = null;
                mine.release(old);
                chain = mine.own(post.new Chain(hdrTex, resolveTex, levels));
            }
            bloom = plan;
            this.sigma = sigma;
        }

        @Override
        public void close() { mine.close(); }

        long bytes() {
            return (long) width * height * (4 + 8 + (samples == 1 ? 0 : 8 * samples) + 4 * samples) + (chain == null ? 0L : chain.bytes());
        }
    }

    public Scene3DRenderer(GpuPipelines open) {
        this.device = open.device;
        this.pipelines = new Scene3DPipelines(open);
        try {
            post = new Scene3DPost(open);
            images = mine.own(new SceneImages(device));
            shadow = mine.own(new Scene3DShadow(device));
            allocateInstanceBuffer(INITIAL_INSTANCE_CAPACITY);
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    private void allocateInstanceBuffer(int capacity) {
        long bytes = (long) capacity * InstancedBatcher.INSTANCE_STRIDE_BYTES;
        GpuBuffer next = mine.own(device.createBuffer(new BufferDesc(bytes, BufferUsage.RECORD)));
        if (instanceGpuBuffer != null) retired.add(instanceGpuBuffer);
        instanceGpuBuffer = next;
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
    public long heldBytes() {
        long sum = images.bytes() + shadow.bytes();
        for (ViewTarget t : targets.values()) sum += t.bytes();
        for (Scene3DGeometry g : geometries.values()) sum += g.bytes();
        return sum;
    }

    /**
     * 新しいフレームの頭（{@link GpuDevice#beginFrame} ごとに 1 回。装置はフレームの実体を使い回しうるので、実体の違いでは見分けない）:
     * インスタンスの範囲を頭から使い直し、前のフレームで手放したバッファを閉じる（実体は装置が、GPU の使い終わりまで残す）。
     */
    public void beginFrame() {
        images.nextFrame();
        shadow.nextFrame();
        cursor = 0;
        if (!retired.isEmpty()) GpuOwnership.releaseIf(retired, b -> true, b -> b, mine::release);
    }

    /** これから描くフレームの写しの組 {@code shown} に無い窓の描画先と板の絵、どの窓も映していない世界の形を手放す。 */
    public void keepOnly(Scene3DSnapshots shown) {
        images.keepOnly(shown);
        if (targets.isEmpty()) return;
        GpuOwnership.releaseIf(targets.entrySet(), e -> shown.get(e.getKey()) == null, Map.Entry::getValue, mine::release);
        GpuOwnership.releaseIf(geometries.entrySet(), e -> !shown.shows(e.getKey()), Map.Entry::getValue, mine::release);
    }

    /** 単独のフレームを開いて描画する（テスト・単発呼び出し用）。 */
    public GpuTexture render(ViewportSnapshot view, int width, int height) {
        beginFrame();
        GpuTexture[] out = new GpuTexture[1];
        GpuOwnership.once(device, frame -> out[0] = render(frame, view, PanelPixels.NONE, width, height));
        return out[0];
    }

    /**
     * 開いている {@link GpuFrame} 上で 3D の窓の写しを描き、合成用カラーテクスチャを返す（呼び出し前に {@link #beginFrame} を呼び、開いたパスは閉じておくこと）。
     * ワールドは読まない（BX-248B）: カメラは写しを作業用のカメラへ写して描く範囲の縦横比を入れ、カリング・まとめ描きは作業用の計画へ組む。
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

        ViewTarget target = target(view.id(), w, h, view.look());
        Scene3DGeometry geometry = geometries.computeIfAbsent(world.worldId(), id -> mine.own(new Scene3DGeometry(device)));
        geometry.sync(world.geometry());
        geometry.ready(world, pipelines);

        lastDrawCalls = lastInstanceCount = 0;
        if (plan.instanceCount() > 0 || shadow.on()) {
            cursor = poses + batcher.poseSlots();
            batcher.writePoses(instanceBuffer, poses);
            batcher.writeInstances(world, plan, instanceBuffer, base);
            if (shadow.on()) batcher.writeInstances(world, shadow.plan, instanceBuffer, shadowBase);
            instanceBuffer.flush();
            images.ensureWhite(frame);
            prepare(frame, view, panels, geometry, plan, false);
            writeUniforms(world, cam);
        }
        if (shadow.on()) {
            prepare(frame, view, panels, geometry, shadow.plan, true);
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
        target.chain.run(frame, world.look(), view.look(), target.bloom == null ? 0f : target.bloom.offset());
        return target.resolveTex;
    }

    /** パスを開く前に、計画のまとめ描きが使う画像を上げ、描く口を開く（{@link Scene3DGeometry#ready} で開いていないもの）。 */
    private void prepare(GpuFrame frame, ViewportSnapshot view, PanelPixels panels, Scene3DGeometry geometry, Scene3DUploadPlan plan, boolean depthOnly) {
        WorkingColor working = view.world().look().working();
        for (int i = 0, n = plan.batchCount(); i < n; i++) {
            MaterialDesc look = plan.batchLook(i);
            Texture3D image = look.baseColorMap();
            if (image != null && image.panel() != null) images.ensurePanel(frame, view.id(), image.panel().number(), panels.image(image.panel()), working);
            else if (image != null) images.ensureImage(frame, image, working);
            if (!depthOnly && look.lightMap() != null) images.ensureImage(frame, look.lightMap(), working);
            MeshHandle mesh = geometry.mesh(plan.batchMesh(i));
            if (mesh != null) pipeline(view.world(), look, mesh.skin() != null, depthOnly);
        }
    }

    private GpuPipeline pipeline(Scene3DSnapshot world, MaterialDesc look, boolean skin, boolean depthOnly) {
        return depthOnly ? pipelines.depth(skin) : pipelines.of(look, world.kind(look), skin);
    }

    /** 計画のまとめ描きを順に描く。{@code depthOnly} なら影の深さだけを書く（数えない）。結び直すのは、材質か骨の番号が前の命令と違うときだけ。 */
    private void draw(GpuPass pass, ViewportSnapshot view, Scene3DGeometry geometry, Scene3DUploadPlan plan, int base, boolean depthOnly) {
        GpuBuffer boundVertices = null, boundIndices = null;
        MaterialDesc bound = null;
        SkinRange boundSkin = null;
        float factor = 0f, units = 0f; // パスの始まりの奥行きのずらし
        for (int batch = 0, batches = plan.batchCount(); batch < batches; batch++) {
            MeshHandle mesh = geometry.mesh(plan.batchMesh(batch));
            int instances = plan.batchSize(batch);
            if (mesh == null || instances <= 0) continue;

            SkinRange skin = mesh.skin();
            MaterialDesc look = plan.batchLook(batch);
            if (look != bound || skin != boundSkin) {
                uniforms.putInt(FLAGS, look.flags()).putFloat(CUTOFF, (look.cutoffByte() - 0.5f) / 255f); // 段の中間で比べ、丸めの差で揺れない
                uniforms.putInt(SKIN_BASE, skin == null ? 0 : skin.first() - mesh.firstVertex()); // 頂点の番号はページの頭から数える
                bindings.records()[0] = instanceGpuBuffer;
                bindings.records()[1] = skin == null ? instanceGpuBuffer : geometry.buffer(skin.page());
                bindings.textures()[0] = images.texture(look.baseColorMap(), view.id());
                bindings.textures()[1] = images.texture(depthOnly ? null : look.lightMap(), view.id());
                bindings.textures()[2] = shadow.on() && !depthOnly ? shadow.map() : images.white();
                DrawState state = look.state();
                if (!depthOnly && (state.offsetFactor() != factor || state.offsetUnits() != units)) {
                    pass.depthBias(factor = state.offsetFactor(), units = state.offsetUnits());
                }
                pass.bind(pipeline(view.world(), look, skin != null, depthOnly), bindings);
                bound = look;
                boundSkin = skin;
            }
            GpuBuffer vertices = geometry.buffer(mesh.vertices()), indices = geometry.buffer(mesh.indices());
            if (vertices != boundVertices || indices != boundIndices) {
                pass.bindMesh(vertices, indices);
                boundVertices = vertices;
                boundIndices = indices;
            }
            pass.drawIndexedInstanced(mesh.indexCount(), (long) mesh.firstIndex() * mesh.indices().stride(), instances, mesh.firstVertex(), base + plan.batchFirst(batch));
            if (depthOnly) continue;
            lastDrawCalls++;
            lastInstanceCount += instances;
        }
    }

    /** 1 枚の窓の全てのまとめ描きに共通の定数（材質の設定は、結ぶたびに書く）。 */
    private void writeUniforms(Scene3DSnapshot world, CameraSpec cam) {
        SceneLook look = world.look();
        LightDesc light = world.light();
        writeViewProj(cam);
        uniforms.position(CAMERA);
        put4(cam.viewX(), cam.viewY(), cam.viewZ(), 0f);
        put4(look.fogNear(), look.fogScale(), cam.viewOffset(), (look.fog() == Fog3D.CYLINDER && cam.orthographic() ? Fog3D.SPHERE : look.fog()).ordinal());
        put4(look.fogColor(16), look.fogColor(8), look.fogColor(0), (look.clearColorArgb() >>> 24) / 255f);
        uniforms.position(LIGHTING);
        put4(light.ambientR(), light.ambientG(), light.ambientB(), 0f);
        put4(look.blockLight(16), look.blockLight(8), look.blockLight(0), 0f);
        put4(light.dirX(), light.dirY(), light.dirZ(), light.sunny() ? 1f : 0f);
        float k = light.intensity();
        put4(light.lightR() * k, light.lightG() * k, light.lightB() * k, 0f);
        uniforms.position(SHADOW);
        shadow.writeUniforms(uniforms);
        uniforms.position(EXTRA);
        int extras = light.extraCount();
        float[] extraData = light.extraData();
        for (int i = 0, n = extras * LightDesc.VEC4_PER_EXTRA * 4; i < n; i++) uniforms.putFloat(extraData[i]);
        uniforms.clear();
        uniforms.putInt(EXTRA_COUNT, extras).putInt(DISPLAY, look.working() == WorkingColor.DISPLAY ? 1 : 0);
    }

    private void writeViewProj(CameraSpec cam) {
        float[] vp = cam.viewProjMatrix();
        uniforms.clear();
        boolean z01 = device.caps().zeroToOneDepth();
        for (int c4 = 0; c4 < 16; c4 += 4) { // 上を先頭の行へ（どの API も描画先の行を上から持つ。BX-313G）
            put4(vp[c4], -vp[c4 + 1], z01 ? 0.5f * vp[c4 + 2] + 0.5f * vp[c4 + 3] : vp[c4 + 2], vp[c4 + 3]);
        }
        uniforms.clear();
    }

    private void put4(float x, float y, float z, float w) { uniforms.putFloat(x).putFloat(y).putFloat(z).putFloat(w); }

    /** レンダリング済みカラーテクスチャからトップダウン順 ARGB ピクセルを読み出す（テスト・CPU フォールバック用）。 */
    public int[] readTexturePixelsArgb(GpuTexture tex, int width, int height) {
        int[] out = new int[width * height];
        if (tex == null || width <= 0 || height <= 0) return out;
        GpuOwnership.once(device, frame -> readTexturePixelsArgb(frame, tex, width, height, out));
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

    /** 窓 {@code id} の描画先（大きさ・標本の数・ブルームを {@code look} に合わせる）。 */
    private ViewTarget target(long id, int width, int height, ViewLook look) {
        int wanted = look.msaaSamples();
        int samples = wanted <= 1 ? 1 : Math.min(wanted, Math.max(1, device.caps().maxSamples()));
        ViewTarget t = targets.get(id);
        if (t != null && (t.width != width || t.height != height || t.samples != samples)) {
            targets.remove(id);
            mine.release(t);
            t = null;
        }
        if (t == null) {
            targets.put(id, t = mine.own(new ViewTarget(device, width, height, samples)));
            fboReallocations++;
        }
        t.bloom(post, look.bloom() ? look.bloomSigma() : -1f);
        return t;
    }

    @Override
    public void close() {
        closed = true;
        targets.clear();
        geometries.clear();
        retired.clear();
        instanceGpuBuffer = null;
        mine.close();
    }
}
