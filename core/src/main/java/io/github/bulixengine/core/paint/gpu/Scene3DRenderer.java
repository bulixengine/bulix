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
import io.github.bulixengine.core.scene3d.MeshBuffers;
import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.core.scene3d.Scene3DUploadPlan;
import io.github.bulixengine.core.scene3d.SceneLook;
import io.github.bulixengine.core.paint.port.PanelImage;
import io.github.bulixengine.core.paint.port.PanelPixels;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.scene3d.Texture3D;
import io.github.bulixengine.core.scene3d.Scene3DSnapshot;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * RHI ({@link GpuDevice}) 上で動く 3D インスタンスレンダラ。
 *
 * <p>世界の写しを、世界ごとの線形の HDR（RGBA16F・事前乗算）の面へ描き、{@link Scene3DPost} が背景・ブルーム・トーンマップを掛けて 8 bit の
 * sRGB の面にする。形は {@link Scene3DGeometry} が変わった分だけ送る。同じ大きさで描き続ける間、自分では確保しない。</p>
 */
public final class Scene3DRenderer implements AutoCloseable {
    private static final int INITIAL_INSTANCE_CAPACITY = 256;
    /** 追加ライト配列（{@code uExtra}）の uniform ブロック内の位置（std140）。 */
    private static final int EXTRA_OFFSET = ShaderPrograms.SCENE3D.std140Offsets()[10];
    /** インスタンスの始まり（{@code uBaseInstance}）の位置。 */
    private static final int BASE_INSTANCE_OFFSET = ShaderPrograms.SCENE3D.std140Offsets()[8];
    /** 使われなくなった画像のテクスチャを手放すまでのフレーム数。 */
    private static final long IMAGE_IDLE_FRAMES = 300;

    /** 材質のベースカラー画像 → GPU テクスチャ。画像は不変なので初めて描くときに 1 回だけ上げ、板の絵（{@link PanelPixels}）は変わった範囲を上げる。 */
    private static final class ImageEntry {
        final GpuTexture texture;
        /** この画像で描く資源の組（インスタンスのバッファを取り替えたら作り直す）。 */
        GpuBindings bindings;
        long lastUsedFrame;
        /** 板の絵なら、上げた絵とその番号。 */
        PanelImage art;
        long version;

        ImageEntry(GpuTexture texture) { this.texture = texture; }

        long bytes() { return 4L * texture.width() * texture.height(); }
    }

    private final Map<Texture3D, ImageEntry> images = new IdentityHashMap<>();
    /** 画像の無い材質が読む 1×1 の白（サンプラーは常に何かを指す必要がある）。 */
    private ImageEntry white;
    private long frameSeq;
    /** 今持っている画像と板の絵のバイト（勘定用）。 */
    private long imageBytes;

    private final GpuDevice device;
    /** 4 通り: [blend ? 2 : 0 | doubleSided ? 1 : 0]。 */
    private final GpuPipeline[] pipelines = new GpuPipeline[4];
    private final Scene3DPost post;
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(ShaderPrograms.SCENE3D.uniformBytes())
            .order(ByteOrder.nativeOrder());

    private GpuBuffer instanceGpuBuffer;
    /** 頂点シェーダの 2 つの見え方（float と int）に結ぶ、今のインスタンスのバッファ。 */
    private GpuBuffer[] records;
    /** このフレームで、これまでのワールドが使ったスロット数（後のワールドは、この続きに書く）。 */
    private GpuFrame cursorFrame;
    private int cursor;
    /** 容量を広げたときに手放した旧バッファ。同じフレームの先のワールドの描画がまだ参照するので、次のフレームまで閉じない。 */
    private final java.util.List<GpuBuffer> retired = new java.util.ArrayList<>();
    private PersistentVramBuffer instanceBuffer;

    private final Map<Long, WorldTarget> targets = new HashMap<>();
    /** 描画の側の作業用（M4-5b）: 写しから作るカメラ・カリングとまとめ描きの計画（1 ワールドずつ順に描くので 1 つずつ）。 */
    private final CameraSpec camera = new CameraSpec();
    private final InstancedBatcher batcher = new InstancedBatcher();
    private final Scene3DUploadPlan plan = new Scene3DUploadPlan();
    private final int[] fullRegion = new int[4];
    private ByteBuffer readbackScratch, panelBytes = ByteBuffer.allocateDirect(0);
    /** 大きさの変わった板のテクスチャ（{@link #retired} と同じ理由で次のフレームに閉じる）。 */
    private final java.util.List<GpuTexture> retiredImages = new java.util.ArrayList<>(0);
    private int fboReallocations;
    private int lastDrawCalls;
    private int lastInstanceCount;
    private boolean closed;

    private final class WorldTarget implements AutoCloseable {
        final Scene3DGeometry geometry = new Scene3DGeometry(device);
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

        void closeTargets() {
            if (chain != null) { chain.close(); chain = null; }
            if (drawDepth != null) { drawDepth.close(); drawDepth = null; }
            if (drawColor != null && drawColor != hdrTex) drawColor.close();
            drawColor = null;
            if (hdrTex != null) { hdrTex.close(); hdrTex = null; }
            if (resolveTex != null) { resolveTex.close(); resolveTex = null; }
        }

        @Override
        public void close() {
            closeTargets();
            geometry.close();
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
        allocateInstanceBuffer(INITIAL_INSTANCE_CAPACITY);
    }

    /** 画像 {@code image}（null なら白）で描く資源の組。 */
    private GpuBindings bindingsFor(Texture3D image) {
        ImageEntry e = image == null ? white : images.get(image);
        e.lastUsedFrame = frameSeq;
        if (e.bindings == null || e.bindings.records() != records) {
            e.bindings = new GpuBindings(records, new GpuTexture[] {e.texture}, uniforms);
        }
        return e.bindings;
    }

    /** 画像がまだ GPU に無ければ上げる（先頭の行が上・端は張り付き。sRGB の形式なので、読むと線形になってから補間される）。 */
    private void ensureImage(GpuFrame frame, Texture3D img) {
        ImageEntry e = images.get(img);
        if (e == null) {
            int w = img.width(), h = img.height();
            ByteBuffer bytes = ByteBuffer.allocateDirect(w * h * 4);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = img.argb(x, y);
                    bytes.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
                }
            }
            bytes.flip();
            GpuTexture tex = device.createTexture(new TextureDesc(w, h, TextureFormat.RGBA8_SRGB, false, 1,
                    img.isNearest() ? FilterMode.NEAREST : FilterMode.LINEAR));
            frame.upload(tex, 0, 0, w, h, bytes);
            e = new ImageEntry(tex);
            images.put(img, e);
            imageBytes += e.bytes();
        }
        e.lastUsedFrame = frameSeq;
    }

    /** 板の絵が前に上げたものと違えば上げる（続きの番号なら変わった範囲だけ）。 */
    private void ensurePanel(GpuFrame frame, Texture3D panel, PanelImage art) {
        ImageEntry e = images.get(panel);
        Pixmap pm = art.pixels();
        boolean same = e != null && e.art == art;
        if (!same || e.version != art.version()) {
            boolean part = same && e.version == art.version() - 1;
            int x0 = part ? art.x0() : 0, y0 = part ? art.y0() : 0, x1 = part ? art.x1() : pm.width(), y1 = part ? art.y1() : pm.height();
            if (e == null || e.texture.width() != pm.width() || e.texture.height() != pm.height()) {
                if (e != null) {
                    retiredImages.add(e.texture);
                    imageBytes -= e.bytes();
                }
                images.put(panel, e = new ImageEntry(device.createTexture(new TextureDesc(pm.width(), pm.height(), TextureFormat.RGBA8_SRGB, false, 1,
                        FilterMode.LINEAR))));
                imageBytes += e.bytes();
            }
            if (x1 > x0 && y1 > y0) frame.upload(e.texture, x0, y0, x1 - x0, y1 - y0, encode(pm, x0, y0, x1, y1));
            e.art = art;
            e.version = art.version();
        }
        e.lastUsedFrame = frameSeq;
    }

    /** 事前乗算の画素の範囲を、sRGB のテクスチャの並びへ（作業用のバッファを使い回す）。 */
    private ByteBuffer encode(Pixmap pm, int x0, int y0, int x1, int y1) {
        int need = (x1 - x0) * (y1 - y0) * 4;
        if (panelBytes.capacity() < need) panelBytes = ByteBuffer.allocateDirect(need).order(ByteOrder.BIG_ENDIAN);
        panelBytes.clear();
        int[] px = pm.pixels();
        for (int y = y0; y < y1; y++) {
            for (int x = x0, i = y * pm.width() + x0; x < x1; x++, i++) panelBytes.putInt(Integer.rotateLeft(Texture3D.linearPremultiplied(px[i]), 8));
        }
        return panelBytes.flip();
    }

    /** しばらく使われていない画像のテクスチャを閉じる（描画が終わった古いフレームの分だけなので、使用中のものには触れない）。 */
    private void sweepIdleImages() {
        if (images.isEmpty()) return;
        images.values().removeIf(e -> {
            if (frameSeq - e.lastUsedFrame <= IMAGE_IDLE_FRAMES) return false;
            e.texture.close();
            imageBytes -= e.bytes();
            return true;
        });
    }

    private void closeRetiredImages() {
        for (GpuTexture t : retiredImages) t.close();
        retiredImages.clear();
    }

    private void allocateInstanceBuffer(int capacity) {
        if (instanceGpuBuffer != null) {
            retired.add(instanceGpuBuffer);
        }
        long bytes = (long) capacity * InstancedBatcher.INSTANCE_STRIDE_BYTES;
        instanceGpuBuffer = device.createBuffer(new BufferDesc(bytes, BufferUsage.RECORD));
        records = new GpuBuffer[] {instanceGpuBuffer, instanceGpuBuffer}; // 先のワールドの描画は、前のバッファの組をもう結んである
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

    /** 今持っている材質の画像と板の絵のバイト。 */
    long imageBytes() { return imageBytes; }

    /** 単独のフレームを開いて描画する（テスト・単発呼び出し用）。 */
    public GpuTexture render(Scene3DSnapshot world, int width, int height) {
        GpuFrame frame = device.beginFrame();
        GpuTexture out = render(frame, world, PanelPixels.NONE, width, height);
        frame.end();
        return out;
    }

    /**
     * 開いている {@link GpuFrame} 上で 3D ワールドの写しを描き、合成用カラーテクスチャを返す（呼び出し前に開いたパスは閉じておくこと）。
     * ワールドは読まない（M4-5b）: カメラは写しを作業用のカメラへ写して描く範囲の縦横比を入れ、カリング・まとめ描きは作業用の計画へ組む。
     */
    public GpuTexture render(GpuFrame frame, Scene3DSnapshot world, PanelPixels panels, int width, int height) {
        if (closed) throw new IllegalStateException("Scene3DRenderer is closed");
        int w = Math.max(1, width);
        int h = Math.max(1, height);

        if (frame != cursorFrame) {
            frameSeq++;
            sweepIdleImages(); // 新しいフレーム: 範囲を頭から使い直し、前のフレームで手放したバッファを閉じる
            cursorFrame = frame;
            cursor = 0;
            for (GpuBuffer old : retired) old.close();
            retired.clear();
            closeRetiredImages();
        }
        CameraSpec cam = world.cameraInto(camera, w, h);
        Scene3DUploadPlan plan = this.plan;
        batcher.preparePlan(world, cam, plan);
        int base = cursor;
        ensureInstanceCapacity(Math.max(1, base + plan.instanceCount()));

        SceneLook look = world.look();
        WorldTarget target = targets.get(world.worldId());
        if (target == null) targets.put(world.worldId(), target = new WorldTarget());
        ensureTargets(target, w, h, look);
        MeshBuffers meshes = world.geometry().pin(); // 写す間だけ、論理の側に区間を使い回させない
        try {
            target.geometry.sync(meshes);
        } finally {
            meshes.unpin();
        }

        int drawCalls = 0;
        int instancesDrawn = 0;

        boolean hasDraw = plan.instanceCount() > 0;
        if (hasDraw) {
            cursor = base + batcher.writeInstances(world, plan, instanceBuffer, base);
            instanceBuffer.flush();
            for (int i = 0, n = plan.batchCount(); i < n; i++) {
                Texture3D image = plan.batchTexture(i);
                if (image != null && image.panel() != null) ensurePanel(frame, image, panels.image(image.panel()));
                else if (image != null) ensureImage(frame, image);
            }
            if (white == null) {
                white = new ImageEntry(device.createTexture(TextureDesc.rgba8(1, 1, false)));
                ByteBuffer one = ByteBuffer.allocateDirect(4);
                one.putInt(0, -1);
                frame.upload(white.texture, 0, 0, 1, 1, one);
            }
        }

        GpuPass pass = frame.beginPass(target.drawColor, target.drawDepth, LoadOp.CLEAR, 0, 1.0f, null);
        if (hasDraw) {
            writeUniforms(world, look, cam);
            GpuBuffer boundVertices = null, boundIndices = null;
            for (int batch = 0, batches = plan.batchCount(); batch < batches; batch++) {
                MeshHandle mesh = target.geometry.mesh(plan.batchMesh(batch));
                int instances = plan.batchSize(batch);
                if (mesh == null || instances <= 0) continue;

                uniforms.putInt(BASE_INSTANCE_OFFSET, base + plan.batchFirst(batch));
                int key = (plan.batchBlend(batch) == BlendMode3D.TRANSPARENT ? 2 : 0) | (plan.batchDoubleSided(batch) ? 1 : 0);
                pass.bind(pipelines[key], bindingsFor(plan.batchTexture(batch)));
                GpuBuffer vertices = target.geometry.buffer(mesh.vertices()), indices = target.geometry.buffer(mesh.indices());
                if (vertices != boundVertices || indices != boundIndices) {
                    pass.bindMesh(vertices, indices);
                    boundVertices = vertices;
                    boundIndices = indices;
                }
                pass.drawIndexedInstanced(mesh.indexCount(), (long) mesh.firstIndex() * mesh.indices().stride(),
                        instances, mesh.firstVertex(), 0);
                drawCalls++;
                instancesDrawn += instances;
            }
        }
        pass.end();

        if (target.drawColor != target.hdrTex) {
            fullRegion[2] = w;
            fullRegion[3] = h;
            frame.copy(target.drawColor, target.hdrTex, fullRegion);
        }
        target.chain.run(frame, look, target.bloom == null ? 0f : target.bloom.offset());

        lastDrawCalls = drawCalls;
        lastInstanceCount = instancesDrawn;
        return target.resolveTex;
    }

    /** 1 つの世界の全てのまとめ描きに共通の定数（インスタンスの始まりは、まとめ描きごとに書く）。 */
    private void writeUniforms(Scene3DSnapshot world, SceneLook look, CameraSpec cam) {
        LightDesc light = world.light();
        float[] vp = cam.viewProjMatrix();
        uniforms.clear();
        boolean z01 = device.caps().zeroToOneDepth();
        for (int c4 = 0; c4 < 16; c4 += 4) { // 上を先頭の行へ（どの API も描画先の行を上から持つ。M9-2G）
            put4(vp[c4], -vp[c4 + 1], z01 ? 0.5f * vp[c4 + 2] + 0.5f * vp[c4 + 3] : vp[c4 + 2], vp[c4 + 3]);
        }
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

    private void ensureTargets(WorldTarget t, int width, int height, SceneLook look) {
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
            t.closeTargets();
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
        for (WorldTarget t : targets.values()) {
            t.close();
        }
        targets.clear();
        for (ImageEntry e : images.values()) e.texture.close();
        images.clear();
        imageBytes = 0;
        if (white != null) { white.texture.close(); white = null; }
        if (instanceGpuBuffer != null) {
            instanceGpuBuffer.close();
            instanceGpuBuffer = null;
        }
        for (GpuBuffer old : retired) old.close();
        retired.clear();
        closeRetiredImages();
        post.close();
        for (int i = 0; i < pipelines.length; i++) {
            if (pipelines[i] != null) {
                pipelines[i].close();
                pipelines[i] = null;
            }
        }
    }
}
