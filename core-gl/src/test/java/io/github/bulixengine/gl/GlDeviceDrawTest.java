package io.github.bulixengine.gl;
import io.github.bulixengine.platform.gpu.CompareOp;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.core.paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.paint.gpu.GpuBackends;

import io.github.bulixengine.lwjgl.LwjglGlApi;

import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.BufferUsage;
import io.github.bulixengine.platform.gpu.CullMode;
import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.platform.gpu.VertexLayout;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/** G1 段 2: {@link GlDevice} のパイプラインと描画（{@code tex} プログラム。画面と同じ位置の画素を範囲だけ重ねる）。 */
class GlDeviceDrawTest {
    private static GpuRenderBackend host;
    private static String unavailable;

    @BeforeAll
    static void setUp() {
        try {
            host = GpuBackends.gl(8, 8);
            GLFW.glfwMakeContextCurrent(host.surface().windowHandle());
            GL.createCapabilities();
        } catch (Throwable t) {
            unavailable = t.toString();
            if (host != null) {
                host.close();
                host = null;
            }
        }
    }

    @AfterAll
    static void tearDown() {
        if (host != null) {
            GLFW.glfwMakeContextCurrent(0);
            host.close();
        }
    }

    private static GlDevice open() {
        Assumptions.assumeTrue(unavailable == null, "OpenGL を使えない: " + unavailable);
        return new GlDevice(LwjglGlApi.current());
    }

    private static ByteBuffer uniforms(float x0, float y0, float x1, float y1, float vw, float vh, float opacity) {
        ByteBuffer u = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder());
        u.putFloat(x0).putFloat(y0).putFloat(x1).putFloat(y1).putFloat(vw).putFloat(vh).putFloat(opacity);
        u.flip();
        return u;
    }

    private static int px(ByteBuffer rgba, int w, int x, int y) {
        int o = (y * w + x) * 4;
        return ((rgba.get(o) & 0xFF) << 24) | ((rgba.get(o + 1) & 0xFF) << 16) | ((rgba.get(o + 2) & 0xFF) << 8) | (rgba.get(o + 3) & 0xFF);
    }

    private static ByteBuffer read(GpuDevice d, GpuTexture t, int w, int h) {
        GpuFrame f = d.beginFrame();
        ByteBuffer out = ByteBuffer.allocateDirect(w * h * 4);
        f.readback(t, new int[]{0, 0, w, h}, out);
        f.end();
        return out;
    }

    /** 8x8 のソース: 左上 (1,1) は赤、右下 (6,6) は青、他は緑。 */
    private static GpuTexture source(GpuDevice d) {
        GpuTexture src = d.createTexture(TextureDesc.rgba8(8, 8, true));
        ByteBuffer px = ByteBuffer.allocateDirect(8 * 8 * 4);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int rgba = (x == 1 && y == 1) ? 0xFF0000FF : (x == 6 && y == 6) ? 0x0000FFFF : 0x00FF00FF;
                px.putInt(rgba);
            }
        }
        px.flip();
        GpuFrame f = d.beginFrame();
        f.upload(src, 0, 0, 8, 8, px);
        f.end();
        return src;
    }

    @Test
    void drawsTheSelectedRegionOfTheSourceAtTheSamePosition() {
        GlDevice d = open();
        GpuTexture src = source(d), dst = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuPipeline p = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(dst, LoadOp.CLEAR, 0x00000000, null);
        pass.bind(p, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, uniforms(1, 1, 7, 7, 8, 8, 1f)));
        pass.drawInstanced(4, 1, 0);
        pass.end();
        f.end();
        ByteBuffer out = read(d, dst, 8, 8);
        assertEquals(0xFF0000FF, px(out, 8, 1, 1), "左上の赤が同じ位置（上から数える）に出る");
        assertEquals(0x0000FFFF, px(out, 8, 6, 6), "右下の青");
        assertEquals(0x00FF00FF, px(out, 8, 3, 4));
        assertEquals(0x00000000, px(out, 8, 0, 0), "範囲の外は描かない");
        assertEquals(0x00000000, px(out, 8, 7, 7));
        assertEquals(0x00000000, px(out, 8, 0, 3));
    }

    @Test
    void opacityScalesThePremultipliedColor() {
        GlDevice d = open();
        GpuTexture src = source(d), dst = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuPipeline p = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(dst, LoadOp.CLEAR, 0x00000000, null);
        pass.bind(p, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, uniforms(0, 0, 8, 8, 8, 8, 0.5f)));
        pass.drawInstanced(4, 1, 0);
        pass.end();
        f.end();
        int c = px(read(d, dst, 8, 8), 8, 1, 1);
        assertEquals(128, (c >>> 24) & 0xFF, 1, "R");
        assertEquals(0, (c >>> 16) & 0xFF);
        assertEquals(128, c & 0xFF, 1, "A");
    }

    @Test
    void premultipliedBlendComposesOverWhatIsThere() {
        GlDevice d = open();
        GpuTexture src = source(d), dst = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuPipeline over = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
        GpuPipeline replace = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms.byId("tex"), BlendOp.NONE));
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(dst, LoadOp.CLEAR, 0xFF0000FF, null); // 不透明な青
        pass.bind(over, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, uniforms(0, 0, 8, 8, 8, 8, 0.5f)));
        pass.drawInstanced(4, 1, 0);
        pass.end();
        f.end();
        int c = px(read(d, dst, 8, 8), 8, 3, 3); // 緑の半透明を青の上へ
        assertEquals(0, (c >>> 24) & 0xFF, 1, "R");
        assertEquals(128, (c >>> 16) & 0xFF, 1, "G = 0.5");
        assertEquals(128, (c >>> 8) & 0xFF, 1, "B = 1 - 0.5");
        assertEquals(255, c & 0xFF, "A");
        // 合成なし（置き換え）
        f = d.beginFrame();
        pass = f.beginPass(dst, LoadOp.CLEAR, 0xFF0000FF, null);
        pass.bind(replace, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, uniforms(0, 0, 8, 8, 8, 8, 1f)));
        pass.drawInstanced(4, 1, 0);
        pass.end();
        f.end();
        assertEquals(0x00FF00FF, px(read(d, dst, 8, 8), 8, 3, 3));
    }

    /**
     * 行の向き（M9-2G）: GL の装置もテクスチャと描画先の行を上から持つ（Vulkan と同じ。上下を返すのはウィンドウへ出す所だけ）。上げた画素の
     * 先頭の行も、描いた絵の上の行も、GL のテクスチャの行 0（{@code glGetTexImage} の先頭）にある。以前は GL だけ下から持ち、上げる・読む・
     * 鋏・写す・シェーダーの各所で上下を返していた。
     */
    @Test
    void rowsAreStoredTopDownLikeVulkan() {
        GlDevice d = open();
        GpuTexture src = source(d), dst = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuPipeline p = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(dst, LoadOp.CLEAR, 0x00000000, new int[]{0, 0, 8, 4}); // 上の半分だけ
        pass.bind(p, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, uniforms(0, 0, 8, 8, 8, 8, 1f)));
        pass.drawInstanced(4, 1, 0);
        pass.end();
        f.end();
        ByteBuffer out = read(d, dst, 8, 8);
        assertEquals(0xFF0000FF, px(out, 8, 1, 1));
        assertEquals(0x00000000, px(out, 8, 6, 6), "鋏は上の半分（下の半分の青は描かない）");
        for (GpuTexture t : new GpuTexture[]{src, dst}) {
            ByteBuffer raw = ByteBuffer.allocateDirect(8 * 8 * 4);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, (int) d.nativeHandle(t));
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, raw);
            assertEquals(0xFF0000FF, px(raw, 8, 1, 1), "赤は GL の行 1（上から 2 行目）");
        }
    }

    @Test
    void drawingRestoresTheHostGlState() {
        GlDevice d = open();
        GpuTexture src = source(d), dst = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuPipeline p = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED, CompareOp.LESS, false, true, CullMode.NONE, VertexLayout.NONE));
        int hostProgram = GL20.glCreateProgram();
        int hv = GL20.glCreateShader(GL20.GL_VERTEX_SHADER), hf = GL20.glCreateShader(GL20.GL_FRAGMENT_SHADER);
        GL20.glShaderSource(hv, "#version 150\nvoid main() { gl_Position = vec4(0.0); }\n");
        GL20.glShaderSource(hf, "#version 150\nout vec4 o;\nvoid main() { o = vec4(1.0); }\n");
        GL20.glCompileShader(hv);
        GL20.glCompileShader(hf);
        GL20.glAttachShader(hostProgram, hv);
        GL20.glAttachShader(hostProgram, hf);
        GL20.glLinkProgram(hostProgram);
        assertNotEquals(0, GL20.glGetProgrami(hostProgram, GL20.GL_LINK_STATUS), "ホスト側の作業用プログラム");
        int hostVao = GL30.glGenVertexArrays();
        int hostTex = GL11.glGenTextures();
        GL20.glUseProgram(hostProgram);
        GL30.glBindVertexArray(hostVao);
        GL13.glActiveTexture(GL13.GL_TEXTURE3);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, hostTex);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        GL13.glActiveTexture(GL13.GL_TEXTURE3);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glDepthFunc(GL11.GL_GEQUAL); // 奥から手前へ数えるホスト
        GL11.glClearDepth(0.25);
        GpuTexture depth = d.createTexture(new TextureDesc(8, 8, TextureFormat.DEPTH24, true, 1));
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(dst, depth, LoadOp.CLEAR, 0, 1f, null);
        pass.bind(p, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, uniforms(0, 0, 8, 8, 8, 8, 1f)));
        pass.drawInstanced(4, 1, 0);
        pass.end();
        f.end();
        assertEquals(GL11.GL_GEQUAL, GL11.glGetInteger(GL11.GL_DEPTH_FUNC));
        assertEquals(0.25f, GL11.glGetFloat(GL11.GL_DEPTH_CLEAR_VALUE), 1e-6f);
        assertEquals(hostProgram, GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM));
        assertEquals(hostVao, GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING));
        assertEquals(GL13.GL_TEXTURE3, GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE));
        assertEquals(hostTex, GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D));
        assertFalse(GL11.glIsEnabled(GL11.GL_BLEND));
        assertEquals(GL11.GL_SRC_ALPHA, GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_SRC_RGB));
        assertEquals(GL11.GL_ONE, GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_DST_RGB));
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        assertEquals(0, GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), "ユニット 0 に結んだ作業用テクスチャは戻っている");
        GL20.glUseProgram(0);
        GL30.glBindVertexArray(0);
    }

    @Test
    void baseInstanceIsRefusedOnGl32() {
        GlDevice d = open();
        GpuTexture src = source(d), dst = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuPipeline p = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(dst, LoadOp.LOAD, 0, null);
        pass.bind(p, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, uniforms(0, 0, 8, 8, 8, 8, 1f)));
        assertThrows(UnsupportedOperationException.class, () -> pass.drawInstanced(4, 1, 5));
        pass.end();
        f.end();
    }

    @Test
    void msaaRenderTargetResolvesIntoSingleSampleTexture() {
        GlDevice d = open();
        int samples = Math.min(4, d.caps().maxSamples());
        Assumptions.assumeTrue(samples >= 2, "MSAA 非対応");
        GpuTexture src = source(d);
        GpuTexture msaa = d.createTexture(new TextureDesc(
                8, 8, TextureFormat.RGBA8, true, samples, FilterMode.NEAREST));
        GpuTexture resolved = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuPipeline p = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(msaa, LoadOp.CLEAR, 0x00000000, null);
        pass.bind(p, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, uniforms(0, 0, 8, 8, 8, 8, 1f)));
        pass.drawInstanced(4, 1, 0);
        pass.end();
        f.copy(msaa, resolved, new int[]{0, 0, 8, 8});
        f.end();
        ByteBuffer out = read(d, resolved, 8, 8);
        assertEquals(0xFF0000FF, px(out, 8, 1, 1), "MSAA resolve 後の赤 (1,1)");
        assertEquals(0x0000FFFF, px(out, 8, 6, 6), "MSAA resolve 後の青 (6,6)");
        assertEquals(0x00FF00FF, px(out, 8, 3, 3), "MSAA resolve 後の緑 (3,3)");
        msaa.close();
        resolved.close();
        src.close();
        p.close();
    }

    private static void putUnlitInstance(ByteBuffer buf, float z, int argb) {
        buf.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buf.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buf.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        buf.putFloat(0).putFloat(0).putFloat(z).putFloat(1);
        buf.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        buf.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        buf.putFloat(0).putFloat(0).putFloat(1).putInt(2); // t6f.x=1, t6i.w=unlit(2)
        buf.putInt(argb).putInt(0).putInt(0).putInt(0);
    }

    private static ByteBuffer scene3dUniforms(int baseInstance) {
        ByteBuffer u = ByteBuffer.allocateDirect(ShaderPrograms.SCENE3D.uniformBytes()).order(ByteOrder.nativeOrder());
        u.putFloat(1).putFloat(0).putFloat(0).putFloat(0);
        u.putFloat(0).putFloat(1).putFloat(0).putFloat(0);
        u.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        u.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        u.putFloat(0).putFloat(0).putFloat(-5).putFloat(0);
        u.putFloat(0).putFloat(0).putFloat(1).putFloat(0);
        u.putFloat(0).putFloat(0).putFloat(0).putFloat(0);
        u.putFloat(1).putFloat(1).putFloat(1).putFloat(0);
        u.position(ShaderPrograms.SCENE3D.std140Offsets()[8]);
        u.putInt(baseInstance);
        u.putInt(0); // uExtraCount（追加ライト無し）
        u.position(ShaderPrograms.SCENE3D.uniformBytes()); // uExtra[24]・影・骨は 0 のまま
        u.flip();
        return u;
    }

    /** 1 辺 {@code 2 * half} の正方形の頂点（白・光は無し）。 */
    private static GpuBuffer quad(GlDevice d, float half) {
        int vbBytes = 4 * VertexLayout.SCENE3D.strideBytes();
        GpuBuffer vb = d.createBuffer(new BufferDesc(vbBytes, BufferUsage.VERTEX));
        ByteBuffer vbData = vb.map().duplicate().order(ByteOrder.nativeOrder());
        float[][] corners = {{-half, -half}, {half, -half}, {half, half}, {-half, half}};
        for (float[] c : corners) {
            vbData.putFloat(c[0]).putFloat(c[1]).putFloat(0f);
            vbData.putFloat(0f).putFloat(0f).putFloat(1f);
            vbData.putFloat(0f).putFloat(0f);
            vbData.putInt(-1).putInt(0); // 色は白、光は無し（照らさない材質）
        }
        vb.markDirty(0, vbBytes);
        return vb;
    }

    private static GpuBuffer quadIndices(GlDevice d) {
        int ibBytes = 6 * 4;
        GpuBuffer ib = d.createBuffer(new BufferDesc(ibBytes, BufferUsage.INDEX));
        ByteBuffer ibData = ib.map().duplicate().order(ByteOrder.nativeOrder());
        for (int idx : new int[]{0, 1, 2, 0, 2, 3}) ibData.putInt(idx);
        ib.markDirty(0, ibBytes);
        return ib;
    }

    @Test
    void aBufferThatReusesTheNameOfAClosedOneIsReadAnew() {
        GlDevice d = open();
        GpuTexture color = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuTexture depth = d.createTexture(new TextureDesc(8, 8, TextureFormat.DEPTH24, true, 1, FilterMode.NEAREST));
        GpuTexture white = d.createTexture(TextureDesc.rgba8(1, 1, false));
        GpuPipeline p = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("scene3d"), BlendOp.NONE, CompareOp.LESS, true, true, CullMode.NONE, VertexLayout.SCENE3D));
        GpuBuffer ib = quadIndices(d), inst = d.createBuffer(new BufferDesc(128, BufferUsage.RECORD));
        putUnlitInstance(inst.map().duplicate().order(ByteOrder.nativeOrder()), 0, 0xFF00FF00);
        inst.markDirty(0, 128);
        float[] sizes = {1, 0.25f, 1};
        for (float half : sizes) {
            GpuBuffer vb = quad(d, half); // 前の輪で閉じたバッファの番号を使い回す
            GpuFrame f = d.beginFrame();
            GpuPass pass = f.beginPass(color, depth, LoadOp.CLEAR, 0x00000000, 1.0f, null);
            pass.bind(p, new GpuBindings(new GpuBuffer[] {inst, inst}, new GpuTexture[] {white, white, white}, scene3dUniforms(0)));
            pass.bindMesh(vb, ib);
            pass.drawIndexedInstanced(6, 0L, 1, 0, 0);
            pass.end();
            f.end();
            assertEquals(half == 1 ? 0x00FF00FF : 0, px(read(d, color, 8, 8), 8, 1, 1), "角の画素（大きさ " + half + "）");
            vb.close();
        }
        for (AutoCloseable c : new AutoCloseable[] {inst, ib, p, white, depth, color}) assertDoesNotThrow(c::close);
    }

    /** ホストが奥行きのずらしを入れたままでも、3D の描き方に混ざらず、フレームの後は元のまま。 */
    @Test
    void theHostsPolygonOffsetDoesNotMoveOurDepth() {
        GlDevice d = open();
        GpuTexture color = d.createTexture(TextureDesc.rgba8(8, 8, true)), one = d.createTexture(TextureDesc.rgba8(1, 1, false));
        GpuTexture depth = d.createTexture(new TextureDesc(8, 8, TextureFormat.DEPTH24, true, 1, FilterMode.NEAREST));
        GpuPipeline p = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("scene3d"), BlendOp.NONE, CompareOp.LESS, true, true, CullMode.NONE, VertexLayout.SCENE3D));
        GpuBuffer vb = quad(d, 1), ib = quadIndices(d), inst = d.createBuffer(new BufferDesc(128, BufferUsage.RECORD));
        putUnlitInstance(inst.map().duplicate().order(ByteOrder.nativeOrder()), 0, 0xFF00FF00);
        inst.markDirty(0, 128);
        GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
        GL11.glPolygonOffset(0f, 1 << 24); // 奥行きの幅の全部: 混ざれば、どの面も消した奥行きより手前でなくなる
        try {
            GpuFrame f = d.beginFrame();
            GpuPass pass = f.beginPass(color, depth, LoadOp.CLEAR, 0, 1.0f, null);
            pass.bind(p, new GpuBindings(new GpuBuffer[] {inst, inst}, new GpuTexture[] {one, one, one}, scene3dUniforms(0)));
            pass.bindMesh(vb, ib);
            pass.drawIndexedInstanced(6, 0L, 1, 0, 0);
            pass.end();
            f.end();
            assertEquals(0x00FF00FF, px(read(d, color, 8, 8), 8, 4, 4));
            assertTrue(GL11.glIsEnabled(GL11.GL_POLYGON_OFFSET_FILL));
            assertEquals(1 << 24, GL11.glGetFloat(GL11.GL_POLYGON_OFFSET_UNITS));
        } finally {
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(0f, 0f);
        }
        for (AutoCloseable c : new AutoCloseable[] {inst, ib, vb, p, depth, one, color}) assertDoesNotThrow(c::close);
    }

    @Test
    void depth24OcclusionKeepsCloserMeshFragment() {
        GlDevice d = open();
        GpuTexture color = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuTexture depth = d.createTexture(new TextureDesc(
                8, 8, TextureFormat.DEPTH24, true, 1, FilterMode.NEAREST));
        GpuPipeline p = d.createPipeline(new PipelineDesc(
                io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms.byId("scene3d"), BlendOp.NONE, CompareOp.LESS, true, true, CullMode.NONE, VertexLayout.SCENE3D));

        GpuBuffer vb = quad(d, 1), ib = quadIndices(d);

        int instBytes = 2 * 128;
        GpuBuffer inst = d.createBuffer(new BufferDesc(instBytes, BufferUsage.RECORD));
        ByteBuffer instData = inst.map().duplicate().order(ByteOrder.nativeOrder());
        putUnlitInstance(instData, -0.5f, 0xFF00FF00); // 手前: 緑
        putUnlitInstance(instData, +0.5f, 0xFFFF0000); // 奥: 赤
        inst.markDirty(0, instBytes);

        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(color, depth, LoadOp.CLEAR, 0x00000000, 1.0f, null);
        GpuBuffer[] recs = {inst, inst};
        GpuTexture one = d.createTexture(TextureDesc.rgba8(1, 1, false));
        GpuTexture[] noTex = {one, one, one}; // 材質の画像と影の面と光の表（無印の材質は読まない）
        pass.bind(p, new GpuBindings(recs, noTex, scene3dUniforms(0)));
        pass.bindMesh(vb, ib);
        pass.drawIndexedInstanced(6, 0L, 1, 0, 0);
        pass.bind(p, new GpuBindings(recs, noTex, scene3dUniforms(1)));
        pass.drawIndexedInstanced(6, 0L, 1, 0, 0);
        pass.end();
        f.end();

        assertEquals(0x00FF00FF, px(read(d, color, 8, 8), 8, 4, 4), "手前 (-0.5) の緑が奥 (+0.5) の赤に上書きされない");
        inst.close();
        ib.close();
        vb.close();
        p.close();
        depth.close();
        color.close();
    }
}
