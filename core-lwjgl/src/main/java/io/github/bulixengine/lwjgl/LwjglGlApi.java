package io.github.bulixengine.lwjgl;

import io.github.bulixengine.gl.GlApi;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.ARBBufferStorage;
import org.lwjgl.opengl.ARBClipControl;
import org.lwjgl.opengl.ARBSamplerObjects;
import org.lwjgl.opengl.ARBTimerQuery;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GL40;
import org.lwjgl.opengl.GL41;
import org.lwjgl.opengl.GL44;
import org.lwjgl.opengl.GL45;
import org.lwjgl.opengl.GLCapabilities;

/**
 * GL の口 {@link GlApi} の LWJGL 版（計画書 §3.8 BX-259 ③）。1 つのコンテキストの能力（{@link GLCapabilities}）に付き、関数は LWJGL の
 * スレッドの現在の能力で呼ぶ（そのコンテキストを現在にするのは {@link GlfwGlPlatform} か、番を渡すホスト）。
 */
public final class LwjglGlApi implements GlApi {
    private final GLCapabilities caps;
    private final ByteBuffer booleans = BufferUtils.createByteBuffer(16);
    /** 1 つの値の問い合わせの受け皿（LWJGL の値を返す形は、呼ぶたびにバッファの包みを作る。フレームごとに 20 回余り問い合わせる）。 */
    private final IntBuffer integer = BufferUtils.createIntBuffer(4);

    public LwjglGlApi(GLCapabilities caps) {
        this.caps = caps;
    }

    /** このスレッドで今現在のコンテキストの口（LWJGL の能力を作ってあること）。 */
    public static LwjglGlApi current() {
        return new LwjglGlApi(GL.getCapabilities());
    }

    /** この口の能力（コンテキストを切り替えるときに LWJGL へ戻す）。 */
    public GLCapabilities capabilities() {
        return caps;
    }

    @Override
    public boolean version(int major, int minor) {
        return switch (major * 10 + minor) {
            case 30 -> caps.OpenGL30;
            case 31 -> caps.OpenGL31;
            case 32 -> caps.OpenGL32;
            case 33 -> caps.OpenGL33;
            case 40 -> caps.OpenGL40;
            case 41 -> caps.OpenGL41;
            case 42 -> caps.OpenGL42;
            case 43 -> caps.OpenGL43;
            case 44 -> caps.OpenGL44;
            case 45 -> caps.OpenGL45;
            case 46 -> caps.OpenGL46;
            default -> throw new IllegalArgumentException("知らない GL の版: " + major + "." + minor);
        };
    }

    @Override
    public boolean extension(String name) {
        return switch (name) {
            case "GL_ARB_buffer_storage" -> caps.GL_ARB_buffer_storage;
            case "GL_ARB_clip_control" -> caps.GL_ARB_clip_control;
            case "GL_ARB_sampler_objects" -> caps.GL_ARB_sampler_objects;
            case "GL_ARB_timer_query" -> caps.GL_ARB_timer_query;
            case "GL_EXT_framebuffer_multisample" -> caps.GL_EXT_framebuffer_multisample;
            default -> throw new IllegalArgumentException("この口が問い合わせない拡張: " + name);
        };
    }

    @Override public String glGetString(int name) { return GL11.glGetString(name); }
    @Override public void glEnable(int cap) { GL11.glEnable(cap); }
    @Override public void glDisable(int cap) { GL11.glDisable(cap); }
    @Override public boolean glIsEnabled(int cap) { return GL11.glIsEnabled(cap); }
    @Override public int glGetInteger(int pname) { GL11.glGetIntegerv(pname, integer); return integer.get(0); }
    @Override public void glGetIntegerv(int pname, int[] out) { GL11.glGetIntegerv(pname, out); }
    @Override public int glGetIntegeri(int target, int index) { GL30.glGetIntegeri_v(target, index, integer); return integer.get(0); }
    @Override public void glGetFloatv(int pname, float[] out) { GL11.glGetFloatv(pname, out); }
    @Override public boolean glGetBoolean(int pname) { booleans.clear(); GL11.glGetBooleanv(pname, booleans); return booleans.get(0) != 0; }

    @Override
    public void glGetBooleanv(int pname, boolean[] out) {
        booleans.clear();
        GL11.glGetBooleanv(pname, booleans);
        for (int i = 0; i < out.length; i++) out[i] = booleans.get(i) != 0;
    }

    @Override public long glGetInteger64i(int target, int index) { return GL32.glGetInteger64i(target, index); }
    @Override public void glEnablei(int cap, int index) { GL30.glEnablei(cap, index); }
    @Override public void glDisablei(int cap, int index) { GL30.glDisablei(cap, index); }
    @Override public void glPixelStorei(int pname, int param) { GL11.glPixelStorei(pname, param); }
    @Override public void glViewport(int x, int y, int width, int height) { GL11.glViewport(x, y, width, height); }
    @Override public void glScissor(int x, int y, int width, int height) { GL11.glScissor(x, y, width, height); }
    @Override public void glViewportIndexedf(int index, float x, float y, float width, float height) { GL41.glViewportIndexedf(index, x, y, width, height); }
    @Override public void glScissorIndexed(int index, int x, int y, int width, int height) { GL41.glScissorIndexed(index, x, y, width, height); }
    @Override public void glDepthRange(double near, double far) { GL11.glDepthRange(near, far); }
    @Override public void glDepthRangeIndexed(int index, double near, double far) { GL41.glDepthRangeIndexed(index, near, far); }

    @Override
    public void glClipControl(int origin, int depth) {
        if (caps.OpenGL45) GL45.glClipControl(origin, depth);
        else ARBClipControl.glClipControl(origin, depth);
    }

    @Override public void glPolygonMode(int face, int mode) { GL11.glPolygonMode(face, mode); }
    @Override public void glClearColor(float r, float g, float b, float a) { GL11.glClearColor(r, g, b, a); }
    @Override public void glClearDepth(double depth) { GL11.glClearDepth(depth); }
    @Override public void glClear(int mask) { GL11.glClear(mask); }
    @Override public void glColorMaski(int buffer, boolean r, boolean g, boolean b, boolean a) { GL30.glColorMaski(buffer, r, g, b, a); }
    @Override public void glDepthMask(boolean flag) { GL11.glDepthMask(flag); }
    @Override public void glDepthFunc(int func) { GL11.glDepthFunc(func); }
    @Override public void glCullFace(int mode) { GL11.glCullFace(mode); }
    @Override public void glFrontFace(int mode) { GL11.glFrontFace(mode); }
    @Override public void glPolygonOffset(float factor, float units) { GL11.glPolygonOffset(factor, units); }
    @Override public void glBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) { GL14.glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha); }
    @Override public void glBlendFuncSeparatei(int buffer, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) { GL40.glBlendFuncSeparatei(buffer, srcRgb, dstRgb, srcAlpha, dstAlpha); }
    @Override public void glBlendEquationSeparate(int rgb, int alpha) { GL20.glBlendEquationSeparate(rgb, alpha); }
    @Override public void glBlendEquationSeparatei(int buffer, int rgb, int alpha) { GL40.glBlendEquationSeparatei(buffer, rgb, alpha); }
    @Override public void glFlush() { GL11.glFlush(); }
    @Override public void glFinish() { GL11.glFinish(); }

    @Override public void glActiveTexture(int texture) { GL13.glActiveTexture(texture); }
    @Override public int glGenTextures() { return GL11.glGenTextures(); }
    @Override public void glDeleteTextures(int texture) { GL11.glDeleteTextures(texture); }
    @Override public void glBindTexture(int target, int texture) { GL11.glBindTexture(target, texture); }

    @Override
    public void glBindSampler(int unit, int sampler) {
        if (caps.OpenGL33) GL33.glBindSampler(unit, sampler);
        else ARBSamplerObjects.glBindSampler(unit, sampler);
    }

    @Override public void glTexParameteri(int target, int pname, int param) { GL11.glTexParameteri(target, pname, param); }

    @Override
    public void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, ByteBuffer pixels) {
        GL11.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels);
    }

    @Override
    public void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        GL11.glTexSubImage2D(target, level, x, y, width, height, format, type, pixels);
    }

    @Override public void glTexBuffer(int target, int internalFormat, int buffer) { GL31.glTexBuffer(target, internalFormat, buffer); }

    @Override
    public void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        GL11.glReadPixels(x, y, width, height, format, type, pixels);
    }

    @Override public int glGenRenderbuffers() { return GL30.glGenRenderbuffers(); }
    @Override public void glDeleteRenderbuffers(int renderbuffer) { GL30.glDeleteRenderbuffers(renderbuffer); }
    @Override public void glBindRenderbuffer(int target, int renderbuffer) { GL30.glBindRenderbuffer(target, renderbuffer); }
    @Override public void glRenderbufferStorage(int target, int internalFormat, int width, int height) { GL30.glRenderbufferStorage(target, internalFormat, width, height); }

    @Override
    public void glRenderbufferStorageMultisample(int target, int samples, int internalFormat, int width, int height) {
        GL30.glRenderbufferStorageMultisample(target, samples, internalFormat, width, height);
    }

    @Override public int glGenFramebuffers() { return GL30.glGenFramebuffers(); }
    @Override public void glDeleteFramebuffers(int framebuffer) { GL30.glDeleteFramebuffers(framebuffer); }
    @Override public void glBindFramebuffer(int target, int framebuffer) { GL30.glBindFramebuffer(target, framebuffer); }

    @Override
    public void glFramebufferTexture2D(int target, int attachment, int texTarget, int texture, int level) {
        GL30.glFramebufferTexture2D(target, attachment, texTarget, texture, level);
    }

    @Override
    public void glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) {
        GL30.glFramebufferRenderbuffer(target, attachment, renderbufferTarget, renderbuffer);
    }

    @Override public int glCheckFramebufferStatus(int target) { return GL30.glCheckFramebufferStatus(target); }

    @Override
    public void glBlitFramebuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) {
        GL30.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter);
    }

    @Override public int glGenBuffers() { return GL15.glGenBuffers(); }
    @Override public void glDeleteBuffers(int buffer) { GL15.glDeleteBuffers(buffer); }
    @Override public void glBindBuffer(int target, int buffer) { GL15.glBindBuffer(target, buffer); }
    @Override public void glBindBufferBase(int target, int index, int buffer) { GL30.glBindBufferBase(target, index, buffer); }
    @Override public void glBindBufferRange(int target, int index, int buffer, long offset, long size) { GL30.glBindBufferRange(target, index, buffer, offset, size); }
    @Override public void glBufferData(int target, ByteBuffer data, int usage) { GL15.glBufferData(target, data, usage); }
    @Override public void glBufferData(int target, long size, int usage) { GL15.glBufferData(target, size, usage); }
    @Override public void glBufferSubData(int target, long offset, ByteBuffer data) { GL15.glBufferSubData(target, offset, data); }
    @Override public void glGetBufferSubData(int target, long offset, ByteBuffer data) { GL15.glGetBufferSubData(target, offset, data); }

    @Override
    public void glBufferStorage(int target, long size, int flags) {
        if (caps.OpenGL44) GL44.glBufferStorage(target, size, flags);
        else ARBBufferStorage.glBufferStorage(target, size, flags);
    }

    @Override
    public ByteBuffer glMapBufferRange(int target, long offset, long length, int access) {
        return GL30.glMapBufferRange(target, offset, length, access);
    }

    @Override public boolean glUnmapBuffer(int target) { return GL15.glUnmapBuffer(target); }

    @Override public int glGenVertexArrays() { return GL30.glGenVertexArrays(); }
    @Override public void glDeleteVertexArrays(int array) { GL30.glDeleteVertexArrays(array); }
    @Override public void glBindVertexArray(int array) { GL30.glBindVertexArray(array); }
    @Override public void glEnableVertexAttribArray(int index) { GL20.glEnableVertexAttribArray(index); }

    @Override
    public void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) {
        GL20.glVertexAttribPointer(index, size, type, normalized, stride, offset);
    }

    @Override public void glVertexAttribI4i(int index, int x, int y, int z, int w) { GL30.glVertexAttribI4i(index, x, y, z, w); }
    @Override public void glGetVertexAttribIiv(int index, int pname, int[] out) { GL30.glGetVertexAttribIiv(index, pname, out); }

    @Override public int glCreateShader(int type) { return GL20.glCreateShader(type); }
    @Override public void glShaderSource(int shader, String source) { GL20.glShaderSource(shader, source); }
    @Override public void glCompileShader(int shader) { GL20.glCompileShader(shader); }
    @Override public int glGetShaderi(int shader, int pname) { return GL20.glGetShaderi(shader, pname); }
    @Override public String glGetShaderInfoLog(int shader) { return GL20.glGetShaderInfoLog(shader); }
    @Override public void glDeleteShader(int shader) { GL20.glDeleteShader(shader); }
    @Override public int glCreateProgram() { return GL20.glCreateProgram(); }
    @Override public void glAttachShader(int program, int shader) { GL20.glAttachShader(program, shader); }
    @Override public void glBindAttribLocation(int program, int index, String name) { GL20.glBindAttribLocation(program, index, name); }
    @Override public void glLinkProgram(int program) { GL20.glLinkProgram(program); }
    @Override public int glGetProgrami(int program, int pname) { return GL20.glGetProgrami(program, pname); }
    @Override public String glGetProgramInfoLog(int program) { return GL20.glGetProgramInfoLog(program); }
    @Override public void glDeleteProgram(int program) { GL20.glDeleteProgram(program); }
    @Override public void glUseProgram(int program) { GL20.glUseProgram(program); }
    @Override public int glGetUniformLocation(int program, String name) { return GL20.glGetUniformLocation(program, name); }
    @Override public void glUniform1i(int location, int value) { GL20.glUniform1i(location, value); }
    @Override public int glGetUniformBlockIndex(int program, String name) { return GL31.glGetUniformBlockIndex(program, name); }
    @Override public void glUniformBlockBinding(int program, int blockIndex, int binding) { GL31.glUniformBlockBinding(program, blockIndex, binding); }

    @Override
    public void glDrawArraysInstanced(int mode, int first, int count, int instances) {
        GL31.glDrawArraysInstanced(mode, first, count, instances);
    }

    @Override
    public void glDrawElementsInstanced(int mode, int count, int type, long offset, int instances) {
        GL31.glDrawElementsInstanced(mode, count, type, offset, instances);
    }

    @Override
    public void glDrawElementsInstancedBaseVertex(int mode, int count, int type, long offset, int instances, int baseVertex) {
        GL32.glDrawElementsInstancedBaseVertex(mode, count, type, offset, instances, baseVertex);
    }

    @Override public long glFenceSync(int condition, int flags) { return GL32.glFenceSync(condition, flags); }
    @Override public int glClientWaitSync(long sync, int flags, long timeoutNanos) { return GL32.glClientWaitSync(sync, flags, timeoutNanos); }
    @Override public void glWaitSync(long sync, int flags, long timeout) { GL32.glWaitSync(sync, flags, timeout); }
    @Override public void glDeleteSync(long sync) { GL32.glDeleteSync(sync); }
    @Override public int glGenQueries() { return GL15.glGenQueries(); }
    @Override public void glDeleteQueries(int query) { GL15.glDeleteQueries(query); }
    @Override public int glGetQueryi(int target, int pname) { return GL15.glGetQueryi(target, pname); }

    @Override
    public void glQueryCounter(int query, int target) {
        if (caps.OpenGL33) GL33.glQueryCounter(query, target);
        else ARBTimerQuery.glQueryCounter(query, target);
    }

    @Override public int glGetQueryObjecti(int query, int pname) { return GL15.glGetQueryObjecti(query, pname); }

    @Override
    public long glGetQueryObjecti64(int query, int pname) {
        return caps.OpenGL33 ? GL33.glGetQueryObjecti64(query, pname) : ARBTimerQuery.glGetQueryObjecti64(query, pname);
    }
}
