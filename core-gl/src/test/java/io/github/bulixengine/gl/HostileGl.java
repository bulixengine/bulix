package io.github.bulixengine.gl;

import static org.lwjgl.opengl.GL44C.*;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntPredicate;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL41C;
import org.lwjgl.opengl.GL45C;
import org.lwjgl.opengl.GLCapabilities;

/**
 * エンジンの描く結果を変えうる GL の状態を全て、既定と違う値にするホスト（BX-398 の試験）。{@link #place} が置き、{@link #read} が今の値を全て読む:
 * エンジンが描く前と後の {@link #read} が同じなら、ホストの状態は元のまま。
 */
final class HostileGl implements AutoCloseable {
    static final int UNITS = 16;
    private static final int COMPATIBILITY = 0x2, ALPHA_TEST = 0xBC0;
    private static final int[] SWITCHES = {GL_STENCIL_TEST, GL_COLOR_LOGIC_OP, GL_RASTERIZER_DISCARD, GL_DEPTH_CLAMP, GL_FRAMEBUFFER_SRGB, GL_POLYGON_SMOOTH,
            GL_SAMPLE_ALPHA_TO_COVERAGE, GL_SAMPLE_ALPHA_TO_ONE, GL_SAMPLE_COVERAGE, GL_SAMPLE_MASK, GL_PRIMITIVE_RESTART, GL_CLIP_DISTANCE0, GL_CLIP_DISTANCE0 + 1,
            GL_CLIP_DISTANCE0 + 2, GL_CLIP_DISTANCE0 + 3, GL_CLIP_DISTANCE0 + 4, GL_CLIP_DISTANCE0 + 5, GL_CLIP_DISTANCE0 + 6, GL_CLIP_DISTANCE0 + 7,
            GL_DEPTH_TEST, GL_CULL_FACE, GL_POLYGON_OFFSET_FILL, GL_MULTISAMPLE, GL_DITHER};
    private static final int[] INTEGERS = {GL_ACTIVE_TEXTURE, GL_ARRAY_BUFFER_BINDING, GL_UNIFORM_BUFFER_BINDING, GL_PIXEL_UNPACK_BUFFER_BINDING, GL_PIXEL_PACK_BUFFER_BINDING,
            GL_VERTEX_ARRAY_BINDING, GL_ELEMENT_ARRAY_BUFFER_BINDING, GL_CURRENT_PROGRAM, GL_READ_FRAMEBUFFER_BINDING, GL_DRAW_FRAMEBUFFER_BINDING, GL_RENDERBUFFER_BINDING,
            GL_DEPTH_FUNC, GL_DEPTH_WRITEMASK, GL_CULL_FACE_MODE, GL_FRONT_FACE, GL_LOGIC_OP_MODE, GL_STENCIL_FUNC, GL_BLEND_EQUATION_RGB, GL_BLEND_EQUATION_ALPHA,
            GL_BLEND_SRC_RGB, GL_BLEND_DST_RGB, GL_BLEND_SRC_ALPHA, GL_BLEND_DST_ALPHA,
            GL_UNPACK_ALIGNMENT, GL_UNPACK_ROW_LENGTH, GL_UNPACK_SKIP_ROWS, GL_UNPACK_SKIP_PIXELS, GL_UNPACK_SWAP_BYTES,
            GL_PACK_ALIGNMENT, GL_PACK_ROW_LENGTH, GL_PACK_SKIP_ROWS, GL_PACK_SKIP_PIXELS, GL_PACK_SWAP_BYTES};

    private final GLCapabilities caps = GL.getCapabilities();
    private final boolean compatible = (glGetInteger(GL_CONTEXT_PROFILE_MASK) & COMPATIBILITY) != 0;
    private final boolean clip = caps.OpenGL45 || caps.GL_ARB_clip_control;
    private final int[] textures = new int[2 * UNITS], buffers = new int[4];
    private final int sampler, vao, fbo, rbo, program;

    /** 物を作る（文脈が現在であること）。状態は変えたままにしてよい（{@link #place} が決める）。 */
    HostileGl() {
        glGenBuffers(buffers);
        for (int b : buffers) {
            glBindBuffer(GL_ARRAY_BUFFER, b);
            glBufferData(GL_ARRAY_BUFFER, 1 << 20, GL_STATIC_DRAW);
        }
        glGenTextures(textures);
        for (int u = 0; u < UNITS; u++) {
            glBindTexture(GL_TEXTURE_2D, textures[u]);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 4, 4, 0, GL_RGBA, GL_UNSIGNED_BYTE, new int[16]);
            glBindTexture(GL_TEXTURE_BUFFER, textures[UNITS + u]);
            glTexBuffer(GL_TEXTURE_BUFFER, GL_R32F, buffers[0]);
        }
        sampler = caps.OpenGL33 ? glGenSamplers() : 0;
        if (sampler != 0) {
            glSamplerParameteri(sampler, GL_TEXTURE_MIN_FILTER, GL_NEAREST_MIPMAP_NEAREST); // 段の無い画像なら黒になる
            glSamplerParameteri(sampler, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glSamplerParameteri(sampler, GL_TEXTURE_WRAP_S, GL_REPEAT);
            glSamplerParameteri(sampler, GL_TEXTURE_WRAP_T, GL_MIRRORED_REPEAT);
        }
        vao = glGenVertexArrays();
        glBindVertexArray(vao);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[1]);
        fbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[0], 0);
        rbo = glGenRenderbuffers();
        int vs = shader(GL_VERTEX_SHADER, "#version 150\nvoid main() { gl_Position = vec4(0); }");
        int fs = shader(GL_FRAGMENT_SHADER, "#version 150\nout vec4 c;\nvoid main() { c = vec4(1); }");
        program = glCreateProgram();
        glAttachShader(program, vs);
        glAttachShader(program, fs);
        glLinkProgram(program);
        glDeleteShader(vs);
        glDeleteShader(fs);
        while (glGetError() != GL_NO_ERROR) { }
    }

    private static int shader(int type, String source) {
        int s = glCreateShader(type);
        glShaderSource(s, source);
        glCompileShader(s);
        return s;
    }

    /** 全ての状態を、エンジンの要る値と違うものにする。 */
    void place() {
        for (int s : SWITCHES) glEnable(s);
        glDisable(GL_MULTISAMPLE);
        glDisable(GL_DITHER);
        if (compatible) {
            glEnable(ALPHA_TEST); // 比べ方は既定の ALWAYS でも、切り替えが戻ることを見る
        }
        if (caps.OpenGL40) glEnable(GL_SAMPLE_SHADING_40);
        if (caps.OpenGL43) glEnable(GL_PRIMITIVE_RESTART_FIXED_INDEX);
        glPrimitiveRestartIndex(1);
        glLogicOp(GL_INVERT);
        glStencilFunc(GL_NEVER, 1, 0xFF);
        glSampleCoverage(0.25f, true);
        glSampleMaski(0, 0);
        glPolygonMode(GL_FRONT_AND_BACK, GL_LINE);
        glPolygonOffset(3, 5);
        glEnable(GL_SCISSOR_TEST);
        glEnable(GL_BLEND);
        glBlendFuncSeparate(GL_ZERO, GL_SRC_COLOR, GL_DST_ALPHA, GL_ONE);
        glBlendEquationSeparate(GL_MIN, GL_MAX);
        glDepthFunc(GL_NEVER);
        glDepthMask(false);
        glClearDepth(0.25);
        glDepthRange(1, 0.5);
        glCullFace(GL_FRONT_AND_BACK);
        glFrontFace(GL_CW);
        glClearColor(0.5f, 0.25f, 0.125f, 0.75f);
        glColorMask(false, true, false, true);
        glViewport(3, 5, 7, 11);
        glScissor(1, 2, 3, 4);
        if (caps.OpenGL41) {
            GL41C.glViewportIndexedf(0, 1.5f, 2.5f, 9.5f, 8.5f);
            GL41C.glViewportIndexedf(1, 4.5f, 5.5f, 6.5f, 7.5f);
            GL41C.glScissorIndexed(1, 9, 8, 7, 6);
            GL41C.glDepthRangeIndexed(1, 0.25, 0.75);
            glDisablei(GL_SCISSOR_TEST, 1);
        }
        glColorMaski(1, true, false, true, false);
        glDisablei(GL_BLEND, 1);
        if (caps.OpenGL40) {
            org.lwjgl.opengl.GL40C.glBlendFuncSeparatei(1, GL_ONE, GL_ZERO, GL_ZERO, GL_ONE);
            org.lwjgl.opengl.GL40C.glBlendEquationSeparatei(1, GL_FUNC_SUBTRACT, GL_FUNC_REVERSE_SUBTRACT);
        }
        if (clip) {
            if (caps.OpenGL45) GL45C.glClipControl(GL45C.GL_UPPER_LEFT, GL45C.GL_ZERO_TO_ONE);
            else org.lwjgl.opengl.ARBClipControl.glClipControl(GL45C.GL_UPPER_LEFT, GL45C.GL_ZERO_TO_ONE);
        }
        for (int u = 0; u < UNITS; u++) {
            glActiveTexture(GL_TEXTURE0 + u);
            glBindTexture(GL_TEXTURE_2D, textures[u]);
            glBindTexture(GL_TEXTURE_BUFFER, textures[UNITS + u]);
            if (sampler != 0) glBindSampler(u, sampler);
        }
        glActiveTexture(GL_TEXTURE0 + 5);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, buffers[2]);
        glBindBufferRange(GL_UNIFORM_BUFFER, 0, buffers[0], 1024, 2048);
        glBindBuffer(GL_UNIFORM_BUFFER, buffers[3]);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, buffers[2]);
        glBindBuffer(GL_PIXEL_PACK_BUFFER, buffers[3]);
        if (caps.OpenGL44) glBindBuffer(GL_QUERY_BUFFER, buffers[1]);
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glBindRenderbuffer(GL_RENDERBUFFER, rbo);
        glUseProgram(program);
        glVertexAttribI4i(GlSharedProgram.BASE_INSTANCE, 7, 8, 9, 10);
        int n = 2;
        for (int p : new int[]{GL_UNPACK_ROW_LENGTH, GL_UNPACK_SKIP_ROWS, GL_UNPACK_SKIP_PIXELS, GL_PACK_ROW_LENGTH, GL_PACK_SKIP_ROWS, GL_PACK_SKIP_PIXELS}) glPixelStorei(p, n++);
        for (int p : new int[]{GL_UNPACK_ALIGNMENT, GL_PACK_ALIGNMENT}) glPixelStorei(p, 8);
        for (int p : new int[]{GL_UNPACK_SWAP_BYTES, GL_PACK_SWAP_BYTES}) glPixelStorei(p, 1);
        int e = glGetError();
        if (e != GL_NO_ERROR) throw new IllegalStateException("状態を置けない: 0x" + Integer.toHexString(e));
    }

    private static final int GL_SAMPLE_SHADING_40 = 0x8C36, GL_PRIMITIVE_RESTART_FIXED_INDEX = 0x8D69;

    /** 今の状態（名前 → 値）。読んだ後も状態は変わらない。 */
    Map<String, String> read() {
        Map<String, String> out = new LinkedHashMap<>();
        for (int s : SWITCHES) out.put("切り替え " + Integer.toHexString(s), "" + glIsEnabled(s));
        if (compatible) out.put("ALPHA_TEST", "" + glIsEnabled(ALPHA_TEST));
        if (caps.OpenGL40) out.put("SAMPLE_SHADING", "" + glIsEnabled(GL_SAMPLE_SHADING_40));
        if (caps.OpenGL43) out.put("PRIMITIVE_RESTART_FIXED_INDEX", "" + glIsEnabled(GL_PRIMITIVE_RESTART_FIXED_INDEX));
        for (int p : INTEGERS) out.put("値 " + Integer.toHexString(p), "" + glGetInteger(p));
        if (caps.OpenGL44) out.put("QUERY_BUFFER", "" + glGetInteger(GL_QUERY_BUFFER_BINDING));
        if (clip) out.put("CLIP", glGetInteger(GL45C.GL_CLIP_ORIGIN) + " " + glGetInteger(GL45C.GL_CLIP_DEPTH_MODE));
        for (int p : new int[]{GL_VIEWPORT, GL_SCISSOR_BOX, GL_DEPTH_RANGE, GL_COLOR_CLEAR_VALUE, GL_DEPTH_CLEAR_VALUE, GL_POLYGON_OFFSET_FACTOR, GL_POLYGON_OFFSET_UNITS, GL_COLOR_WRITEMASK}) {
            float[] v = new float[4];
            glGetFloatv(p, v);
            out.put("値 " + Integer.toHexString(p), Arrays.toString(v));
        }
        int[] mode = new int[2];
        glGetIntegerv(GL_POLYGON_MODE, mode);
        out.put("POLYGON_MODE", Arrays.toString(mode));
        for (int i = 0; i < 2; i++) {
            int[] mask = new int[4];
            glGetIntegeri_v(GL_COLOR_WRITEMASK, i, mask);
            out.put("書き込み " + i, Arrays.toString(mask) + glIsEnabledi(GL_BLEND, i));
            if (caps.OpenGL40) {
                out.put("混ぜ方 " + i, glGetIntegeri(GL_BLEND_SRC_RGB, i) + " " + glGetIntegeri(GL_BLEND_DST_RGB, i) + " " + glGetIntegeri(GL_BLEND_SRC_ALPHA, i) + " "
                        + glGetIntegeri(GL_BLEND_DST_ALPHA, i) + " " + glGetIntegeri(GL_BLEND_EQUATION_RGB, i) + " " + glGetIntegeri(GL_BLEND_EQUATION_ALPHA, i));
            }
            if (caps.OpenGL41) {
                float[] view = new float[4];
                double[] range = new double[2];
                int[] box = new int[4];
                GL41C.glGetFloati_v(GL_VIEWPORT, i, view);
                GL41C.glGetDoublei_v(GL_DEPTH_RANGE, i, range);
                glGetIntegeri_v(GL_SCISSOR_BOX, i, box);
                out.put("視野 " + i, Arrays.toString(view) + Arrays.toString(range) + Arrays.toString(box) + glIsEnabledi(GL_SCISSOR_TEST, i));
            }
        }
        out.put("定数のバッファ", glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 0) + " " + glGetInteger64i(GL_UNIFORM_BUFFER_START, 0) + " " + glGetInteger64i(GL_UNIFORM_BUFFER_SIZE, 0));
        int[] attribute = new int[4];
        glGetVertexAttribIiv(GlSharedProgram.BASE_INSTANCE, GL_CURRENT_VERTEX_ATTRIB, attribute);
        out.put("頂点の入力の値", Arrays.toString(attribute));
        int active = glGetInteger(GL_ACTIVE_TEXTURE);
        for (int u = 0; u < UNITS; u++) {
            glActiveTexture(GL_TEXTURE0 + u);
            out.put("ユニット " + u, glGetInteger(GL_TEXTURE_BINDING_2D) + " " + glGetInteger(GL_TEXTURE_BINDING_BUFFER) + " " + (sampler == 0 ? 0 : glGetInteger(GL_SAMPLER_BINDING)));
        }
        glActiveTexture(active);
        return out;
    }

    /** 既定と違う行の数（{@code differs} は、同じ番号の行が違うか）。 */
    static long count(int n, IntPredicate differs) {
        return java.util.stream.IntStream.range(0, n).filter(differs).count();
    }

    @Override
    public void close() {
        if (caps.OpenGL44) glBindBuffer(GL_QUERY_BUFFER, 0);
        glUseProgram(0);
        glDeleteProgram(program);
        glDeleteTextures(textures);
        glDeleteBuffers(buffers);
        if (sampler != 0) glDeleteSamplers(sampler);
        glDeleteVertexArrays(vao);
        glDeleteFramebuffers(fbo);
        glDeleteRenderbuffers(rbo);
    }
}
