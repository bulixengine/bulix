// 生成物: scripts/file-generation/GenGlBindings.java が scripts/file-generation/khronos/gl.xml（KhronosGroup/OpenGL-Registry 6af574a1）と
// scripts/file-generation/khronos/gl-functions.txt から作った。手で直さない（GlFunctionsTest が生成し直して比べる）。
package io.github.bulixengine.desktop.gl;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.function.Function;

/**
 * GL の描画器が使う OpenGL の関数 107 個の FFM の呼び出しの部品（計画書 §3.8 BX-259 ③）。関数の形は Khronos の
 * {@code gl.xml} のまま（整数は {@code int}、{@code GLboolean} は {@code byte}、64 ビットの整数・{@code GLsync}・ポインタは {@code long}）。
 * 1 つの GL のコンテキストの関数の番地を持ち、そのコンテキストが現在のスレッドからだけ呼ぶ。配列・文字列・バッファを渡す形は
 * {@link FfmGlApi} が持つ。
 */
public final class GlFunctions {
    private static final Linker LINKER = Linker.nativeLinker();

    /** 関数の名前（番地の配列の添え字の順）。 */
    public static final List<String> NAMES = List.of(
            "glGetString", "glGetStringi", "glEnable", "glDisable", "glEnablei", "glDisablei",
            "glIsEnabled", "glGetIntegerv", "glGetIntegeri_v", "glGetInteger64i_v", "glGetFloatv", "glGetBooleanv",
            "glPixelStorei", "glViewport", "glScissor", "glViewportIndexedf", "glScissorIndexed", "glDepthRange",
            "glDepthRangeIndexed", "glClipControl", "glPolygonMode", "glClearColor", "glClearDepth", "glClear",
            "glColorMaski", "glDepthMask", "glDepthFunc", "glCullFace", "glFrontFace", "glPolygonOffset",
            "glBlendFuncSeparate", "glBlendFuncSeparatei", "glBlendEquationSeparate", "glBlendEquationSeparatei", "glFlush", "glFinish",
            "glActiveTexture", "glGenTextures", "glDeleteTextures", "glBindTexture", "glBindSampler", "glTexParameteri",
            "glTexImage2D", "glTexSubImage2D", "glTexBuffer", "glReadPixels", "glGenRenderbuffers", "glDeleteRenderbuffers",
            "glBindRenderbuffer", "glRenderbufferStorage", "glRenderbufferStorageMultisample", "glGenFramebuffers", "glDeleteFramebuffers", "glBindFramebuffer",
            "glFramebufferTexture2D", "glFramebufferRenderbuffer", "glCheckFramebufferStatus", "glBlitFramebuffer", "glGenBuffers", "glDeleteBuffers",
            "glBindBuffer", "glBindBufferBase", "glBindBufferRange", "glBufferData", "glBufferSubData", "glGetBufferSubData",
            "glBufferStorage", "glMapBufferRange", "glUnmapBuffer", "glGenVertexArrays", "glDeleteVertexArrays", "glBindVertexArray",
            "glEnableVertexAttribArray", "glVertexAttribPointer", "glVertexAttribI4i", "glGetVertexAttribIiv", "glCreateShader", "glShaderSource",
            "glCompileShader", "glGetShaderiv", "glGetShaderInfoLog", "glDeleteShader", "glCreateProgram", "glAttachShader",
            "glBindAttribLocation", "glLinkProgram", "glGetProgramiv", "glGetProgramInfoLog", "glDeleteProgram", "glUseProgram",
            "glGetUniformLocation", "glUniform1i", "glGetUniformBlockIndex", "glUniformBlockBinding", "glDrawArraysInstanced", "glDrawElementsInstanced",
            "glDrawElementsInstancedBaseVertex", "glFenceSync", "glClientWaitSync", "glWaitSync", "glDeleteSync", "glGenQueries",
            "glDeleteQueries", "glGetQueryiv", "glQueryCounter", "glGetQueryObjectiv", "glGetQueryObjecti64v");

    private static final MethodHandle MH_glGetString = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_glGetStringi = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_LONG, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glEnable = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glDisable = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glEnablei = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glDisablei = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glIsEnabled = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_BYTE, JAVA_INT));
    private static final MethodHandle MH_glGetIntegerv = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glGetIntegeri_v = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glGetInteger64i_v = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glGetFloatv = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glGetBooleanv = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glPixelStorei = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glViewport = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glScissor = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glViewportIndexedf = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT));
    private static final MethodHandle MH_glScissorIndexed = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glDepthRange = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_DOUBLE, JAVA_DOUBLE));
    private static final MethodHandle MH_glDepthRangeIndexed = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_DOUBLE, JAVA_DOUBLE));
    private static final MethodHandle MH_glClipControl = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glPolygonMode = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glClearColor = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT));
    private static final MethodHandle MH_glClearDepth = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_DOUBLE));
    private static final MethodHandle MH_glClear = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glColorMaski = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_BYTE, JAVA_BYTE, JAVA_BYTE, JAVA_BYTE));
    private static final MethodHandle MH_glDepthMask = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_BYTE));
    private static final MethodHandle MH_glDepthFunc = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glCullFace = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glFrontFace = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glPolygonOffset = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_FLOAT, JAVA_FLOAT));
    private static final MethodHandle MH_glBlendFuncSeparate = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glBlendFuncSeparatei = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glBlendEquationSeparate = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glBlendEquationSeparatei = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glFlush = LINKER.downcallHandle(FunctionDescriptor.ofVoid());
    private static final MethodHandle MH_glFinish = LINKER.downcallHandle(FunctionDescriptor.ofVoid());
    private static final MethodHandle MH_glActiveTexture = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glGenTextures = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glDeleteTextures = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glBindTexture = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glBindSampler = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glTexParameteri = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glTexImage2D = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glTexSubImage2D = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glTexBuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glReadPixels = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glGenRenderbuffers = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glDeleteRenderbuffers = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glBindRenderbuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glRenderbufferStorage = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glRenderbufferStorageMultisample = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glGenFramebuffers = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glDeleteFramebuffers = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glBindFramebuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glFramebufferTexture2D = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glFramebufferRenderbuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glCheckFramebufferStatus = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glBlitFramebuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glGenBuffers = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glDeleteBuffers = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glBindBuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glBindBufferBase = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glBindBufferRange = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_glBufferData = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_glBufferSubData = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_glGetBufferSubData = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_glBufferStorage = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_glMapBufferRange = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_glUnmapBuffer = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_BYTE, JAVA_INT));
    private static final MethodHandle MH_glGenVertexArrays = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glDeleteVertexArrays = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glBindVertexArray = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glEnableVertexAttribArray = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glVertexAttribPointer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_BYTE, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glVertexAttribI4i = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glGetVertexAttribIiv = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glCreateShader = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glShaderSource = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_glCompileShader = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glGetShaderiv = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glGetShaderInfoLog = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_glDeleteShader = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glCreateProgram = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT));
    private static final MethodHandle MH_glAttachShader = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glBindAttribLocation = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glLinkProgram = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glGetProgramiv = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glGetProgramInfoLog = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_glDeleteProgram = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glUseProgram = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT));
    private static final MethodHandle MH_glGetUniformLocation = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glUniform1i = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glGetUniformBlockIndex = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glUniformBlockBinding = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glDrawArraysInstanced = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glDrawElementsInstanced = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_glDrawElementsInstancedBaseVertex = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glFenceSync = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_LONG, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glClientWaitSync = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glWaitSync = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glDeleteSync = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG));
    private static final MethodHandle MH_glGenQueries = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glDeleteQueries = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glGetQueryiv = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glQueryCounter = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_glGetQueryObjectiv = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_glGetQueryObjecti64v = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_LONG));

    private final MemorySegment[] fn = new MemorySegment[107];

    /** 関数の番地を {@code resolve}（名前 → 番地。無ければ {@code null} か番地 0）で引く。 */
    public GlFunctions(Function<String, MemorySegment> resolve) {
        for (int i = 0; i < fn.length; i++) {
            MemorySegment s = resolve.apply(NAMES.get(i));
            fn[i] = s == null || s.address() == 0L ? MemorySegment.NULL : s;
        }
    }

    /** 関数 {@code name}（{@link #NAMES} にある名前）がこのコンテキストにあるか。 */
    public boolean has(String name) {
        int i = NAMES.indexOf(name);
        if (i < 0) throw new IllegalArgumentException("一覧に無い関数: " + name);
        return fn[i].address() != 0L;
    }

    /** このコンテキストに無い関数の名前。 */
    public List<String> missing() {
        return NAMES.stream().filter(n -> !has(n)).toList();
    }

    private MemorySegment need(int i) {
        MemorySegment s = fn[i];
        if (s.address() == 0L) throw new UnsupportedOperationException("この GL のコンテキストに無い関数: " + NAMES.get(i));
        return s;
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new IllegalStateException(t);
    }

    /** {@code const GLubyte* glGetString(GLenum name)}（GL 1.0）。 */
    public long glGetString(int name) {
        try { return (long) MH_glGetString.invokeExact(need(0), name); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code const GLubyte* glGetStringi(GLenum name, GLuint index)}（GL 3.0）。 */
    public long glGetStringi(int name, int index) {
        try { return (long) MH_glGetStringi.invokeExact(need(1), name, index); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glEnable(GLenum cap)}（GL 1.0）。 */
    public void glEnable(int cap) {
        try { MH_glEnable.invokeExact(need(2), cap); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDisable(GLenum cap)}（GL 1.0）。 */
    public void glDisable(int cap) {
        try { MH_glDisable.invokeExact(need(3), cap); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glEnablei(GLenum target, GLuint index)}（GL 3.0）。 */
    public void glEnablei(int target, int index) {
        try { MH_glEnablei.invokeExact(need(4), target, index); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDisablei(GLenum target, GLuint index)}（GL 3.0）。 */
    public void glDisablei(int target, int index) {
        try { MH_glDisablei.invokeExact(need(5), target, index); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code GLboolean glIsEnabled(GLenum cap)}（GL 1.0）。 */
    public byte glIsEnabled(int cap) {
        try { return (byte) MH_glIsEnabled.invokeExact(need(6), cap); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetIntegerv(GLenum pname, GLint* data)}（GL 1.0）。 */
    public void glGetIntegerv(int pname, long data) {
        try { MH_glGetIntegerv.invokeExact(need(7), pname, data); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetIntegeri_v(GLenum target, GLuint index, GLint* data)}（GL 3.0）。 */
    public void glGetIntegeri_v(int target, int index, long data) {
        try { MH_glGetIntegeri_v.invokeExact(need(8), target, index, data); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetInteger64i_v(GLenum target, GLuint index, GLint64* data)}（GL 3.2）。 */
    public void glGetInteger64i_v(int target, int index, long data) {
        try { MH_glGetInteger64i_v.invokeExact(need(9), target, index, data); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetFloatv(GLenum pname, GLfloat* data)}（GL 1.0）。 */
    public void glGetFloatv(int pname, long data) {
        try { MH_glGetFloatv.invokeExact(need(10), pname, data); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetBooleanv(GLenum pname, GLboolean* data)}（GL 1.0）。 */
    public void glGetBooleanv(int pname, long data) {
        try { MH_glGetBooleanv.invokeExact(need(11), pname, data); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glPixelStorei(GLenum pname, GLint param)}（GL 1.0）。 */
    public void glPixelStorei(int pname, int param) {
        try { MH_glPixelStorei.invokeExact(need(12), pname, param); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glViewport(GLint x, GLint y, GLsizei width, GLsizei height)}（GL 1.0）。 */
    public void glViewport(int x, int y, int width, int height) {
        try { MH_glViewport.invokeExact(need(13), x, y, width, height); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glScissor(GLint x, GLint y, GLsizei width, GLsizei height)}（GL 1.0）。 */
    public void glScissor(int x, int y, int width, int height) {
        try { MH_glScissor.invokeExact(need(14), x, y, width, height); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glViewportIndexedf(GLuint index, GLfloat x, GLfloat y, GLfloat w, GLfloat h)}（GL 4.1）。 */
    public void glViewportIndexedf(int index, float x, float y, float w, float h) {
        try { MH_glViewportIndexedf.invokeExact(need(15), index, x, y, w, h); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glScissorIndexed(GLuint index, GLint left, GLint bottom, GLsizei width, GLsizei height)}（GL 4.1）。 */
    public void glScissorIndexed(int index, int left, int bottom, int width, int height) {
        try { MH_glScissorIndexed.invokeExact(need(16), index, left, bottom, width, height); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDepthRange(GLdouble n, GLdouble f)}（GL 1.0）。 */
    public void glDepthRange(double n, double f) {
        try { MH_glDepthRange.invokeExact(need(17), n, f); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDepthRangeIndexed(GLuint index, GLdouble n, GLdouble f)}（GL 4.1）。 */
    public void glDepthRangeIndexed(int index, double n, double f) {
        try { MH_glDepthRangeIndexed.invokeExact(need(18), index, n, f); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glClipControl(GLenum origin, GLenum depth)}（GL 4.5）。 */
    public void glClipControl(int origin, int depth) {
        try { MH_glClipControl.invokeExact(need(19), origin, depth); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glPolygonMode(GLenum face, GLenum mode)}（GL 1.0）。 */
    public void glPolygonMode(int face, int mode) {
        try { MH_glPolygonMode.invokeExact(need(20), face, mode); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glClearColor(GLfloat red, GLfloat green, GLfloat blue, GLfloat alpha)}（GL 1.0）。 */
    public void glClearColor(float red, float green, float blue, float alpha) {
        try { MH_glClearColor.invokeExact(need(21), red, green, blue, alpha); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glClearDepth(GLdouble depth)}（GL 1.0）。 */
    public void glClearDepth(double depth) {
        try { MH_glClearDepth.invokeExact(need(22), depth); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glClear(GLbitfield mask)}（GL 1.0）。 */
    public void glClear(int mask) {
        try { MH_glClear.invokeExact(need(23), mask); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glColorMaski(GLuint index, GLboolean r, GLboolean g, GLboolean b, GLboolean a)}（GL 3.0）。 */
    public void glColorMaski(int index, byte r, byte g, byte b, byte a) {
        try { MH_glColorMaski.invokeExact(need(24), index, r, g, b, a); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDepthMask(GLboolean flag)}（GL 1.0）。 */
    public void glDepthMask(byte flag) {
        try { MH_glDepthMask.invokeExact(need(25), flag); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDepthFunc(GLenum func)}（GL 1.0）。 */
    public void glDepthFunc(int func) {
        try { MH_glDepthFunc.invokeExact(need(26), func); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glCullFace(GLenum mode)}（GL 1.0）。 */
    public void glCullFace(int mode) {
        try { MH_glCullFace.invokeExact(need(27), mode); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glFrontFace(GLenum mode)}（GL 1.0）。 */
    public void glFrontFace(int mode) {
        try { MH_glFrontFace.invokeExact(need(28), mode); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glPolygonOffset(GLfloat factor, GLfloat units)}（GL 1.1）。 */
    public void glPolygonOffset(float factor, float units) {
        try { MH_glPolygonOffset.invokeExact(need(29), factor, units); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBlendFuncSeparate(GLenum sfactorRGB, GLenum dfactorRGB, GLenum sfactorAlpha, GLenum dfactorAlpha)}（GL 1.4）。 */
    public void glBlendFuncSeparate(int sfactorRGB, int dfactorRGB, int sfactorAlpha, int dfactorAlpha) {
        try { MH_glBlendFuncSeparate.invokeExact(need(30), sfactorRGB, dfactorRGB, sfactorAlpha, dfactorAlpha); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBlendFuncSeparatei(GLuint buf, GLenum srcRGB, GLenum dstRGB, GLenum srcAlpha, GLenum dstAlpha)}（GL 4.0）。 */
    public void glBlendFuncSeparatei(int buf, int srcRGB, int dstRGB, int srcAlpha, int dstAlpha) {
        try { MH_glBlendFuncSeparatei.invokeExact(need(31), buf, srcRGB, dstRGB, srcAlpha, dstAlpha); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBlendEquationSeparate(GLenum modeRGB, GLenum modeAlpha)}（GL 2.0）。 */
    public void glBlendEquationSeparate(int modeRGB, int modeAlpha) {
        try { MH_glBlendEquationSeparate.invokeExact(need(32), modeRGB, modeAlpha); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBlendEquationSeparatei(GLuint buf, GLenum modeRGB, GLenum modeAlpha)}（GL 4.0）。 */
    public void glBlendEquationSeparatei(int buf, int modeRGB, int modeAlpha) {
        try { MH_glBlendEquationSeparatei.invokeExact(need(33), buf, modeRGB, modeAlpha); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glFlush()}（GL 1.0）。 */
    public void glFlush() {
        try { MH_glFlush.invokeExact(need(34)); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glFinish()}（GL 1.0）。 */
    public void glFinish() {
        try { MH_glFinish.invokeExact(need(35)); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glActiveTexture(GLenum texture)}（GL 1.3）。 */
    public void glActiveTexture(int texture) {
        try { MH_glActiveTexture.invokeExact(need(36), texture); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGenTextures(GLsizei n, GLuint* textures)}（GL 1.1）。 */
    public void glGenTextures(int n, long textures) {
        try { MH_glGenTextures.invokeExact(need(37), n, textures); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDeleteTextures(GLsizei n, const GLuint* textures)}（GL 1.1）。 */
    public void glDeleteTextures(int n, long textures) {
        try { MH_glDeleteTextures.invokeExact(need(38), n, textures); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBindTexture(GLenum target, GLuint texture)}（GL 1.1）。 */
    public void glBindTexture(int target, int texture) {
        try { MH_glBindTexture.invokeExact(need(39), target, texture); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBindSampler(GLuint unit, GLuint sampler)}（GL 3.3）。 */
    public void glBindSampler(int unit, int sampler) {
        try { MH_glBindSampler.invokeExact(need(40), unit, sampler); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glTexParameteri(GLenum target, GLenum pname, GLint param)}（GL 1.0）。 */
    public void glTexParameteri(int target, int pname, int param) {
        try { MH_glTexParameteri.invokeExact(need(41), target, pname, param); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glTexImage2D(GLenum target, GLint level, GLint internalformat, GLsizei width, GLsizei height, GLint border, GLenum format, GLenum type, const void* pixels)}（GL 1.0）。 */
    public void glTexImage2D(int target, int level, int internalformat, int width, int height, int border, int format, int type, long pixels) {
        try { MH_glTexImage2D.invokeExact(need(42), target, level, internalformat, width, height, border, format, type, pixels); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glTexSubImage2D(GLenum target, GLint level, GLint xoffset, GLint yoffset, GLsizei width, GLsizei height, GLenum format, GLenum type, const void* pixels)}（GL 1.1）。 */
    public void glTexSubImage2D(int target, int level, int xoffset, int yoffset, int width, int height, int format, int type, long pixels) {
        try { MH_glTexSubImage2D.invokeExact(need(43), target, level, xoffset, yoffset, width, height, format, type, pixels); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glTexBuffer(GLenum target, GLenum internalformat, GLuint buffer)}（GL 3.1）。 */
    public void glTexBuffer(int target, int internalformat, int buffer) {
        try { MH_glTexBuffer.invokeExact(need(44), target, internalformat, buffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glReadPixels(GLint x, GLint y, GLsizei width, GLsizei height, GLenum format, GLenum type, void* pixels)}（GL 1.0）。 */
    public void glReadPixels(int x, int y, int width, int height, int format, int type, long pixels) {
        try { MH_glReadPixels.invokeExact(need(45), x, y, width, height, format, type, pixels); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGenRenderbuffers(GLsizei n, GLuint* renderbuffers)}（GL 3.0）。 */
    public void glGenRenderbuffers(int n, long renderbuffers) {
        try { MH_glGenRenderbuffers.invokeExact(need(46), n, renderbuffers); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDeleteRenderbuffers(GLsizei n, const GLuint* renderbuffers)}（GL 3.0）。 */
    public void glDeleteRenderbuffers(int n, long renderbuffers) {
        try { MH_glDeleteRenderbuffers.invokeExact(need(47), n, renderbuffers); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBindRenderbuffer(GLenum target, GLuint renderbuffer)}（GL 3.0）。 */
    public void glBindRenderbuffer(int target, int renderbuffer) {
        try { MH_glBindRenderbuffer.invokeExact(need(48), target, renderbuffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glRenderbufferStorage(GLenum target, GLenum internalformat, GLsizei width, GLsizei height)}（GL 3.0）。 */
    public void glRenderbufferStorage(int target, int internalformat, int width, int height) {
        try { MH_glRenderbufferStorage.invokeExact(need(49), target, internalformat, width, height); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glRenderbufferStorageMultisample(GLenum target, GLsizei samples, GLenum internalformat, GLsizei width, GLsizei height)}（GL 3.0）。 */
    public void glRenderbufferStorageMultisample(int target, int samples, int internalformat, int width, int height) {
        try { MH_glRenderbufferStorageMultisample.invokeExact(need(50), target, samples, internalformat, width, height); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGenFramebuffers(GLsizei n, GLuint* framebuffers)}（GL 3.0）。 */
    public void glGenFramebuffers(int n, long framebuffers) {
        try { MH_glGenFramebuffers.invokeExact(need(51), n, framebuffers); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDeleteFramebuffers(GLsizei n, const GLuint* framebuffers)}（GL 3.0）。 */
    public void glDeleteFramebuffers(int n, long framebuffers) {
        try { MH_glDeleteFramebuffers.invokeExact(need(52), n, framebuffers); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBindFramebuffer(GLenum target, GLuint framebuffer)}（GL 3.0）。 */
    public void glBindFramebuffer(int target, int framebuffer) {
        try { MH_glBindFramebuffer.invokeExact(need(53), target, framebuffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glFramebufferTexture2D(GLenum target, GLenum attachment, GLenum textarget, GLuint texture, GLint level)}（GL 3.0）。 */
    public void glFramebufferTexture2D(int target, int attachment, int textarget, int texture, int level) {
        try { MH_glFramebufferTexture2D.invokeExact(need(54), target, attachment, textarget, texture, level); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glFramebufferRenderbuffer(GLenum target, GLenum attachment, GLenum renderbuffertarget, GLuint renderbuffer)}（GL 3.0）。 */
    public void glFramebufferRenderbuffer(int target, int attachment, int renderbuffertarget, int renderbuffer) {
        try { MH_glFramebufferRenderbuffer.invokeExact(need(55), target, attachment, renderbuffertarget, renderbuffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code GLenum glCheckFramebufferStatus(GLenum target)}（GL 3.0）。 */
    public int glCheckFramebufferStatus(int target) {
        try { return (int) MH_glCheckFramebufferStatus.invokeExact(need(56), target); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBlitFramebuffer(GLint srcX0, GLint srcY0, GLint srcX1, GLint srcY1, GLint dstX0, GLint dstY0, GLint dstX1, GLint dstY1, GLbitfield mask, GLenum filter)}（GL 3.0）。 */
    public void glBlitFramebuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) {
        try { MH_glBlitFramebuffer.invokeExact(need(57), srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGenBuffers(GLsizei n, GLuint* buffers)}（GL 1.5）。 */
    public void glGenBuffers(int n, long buffers) {
        try { MH_glGenBuffers.invokeExact(need(58), n, buffers); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDeleteBuffers(GLsizei n, const GLuint* buffers)}（GL 1.5）。 */
    public void glDeleteBuffers(int n, long buffers) {
        try { MH_glDeleteBuffers.invokeExact(need(59), n, buffers); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBindBuffer(GLenum target, GLuint buffer)}（GL 1.5）。 */
    public void glBindBuffer(int target, int buffer) {
        try { MH_glBindBuffer.invokeExact(need(60), target, buffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBindBufferBase(GLenum target, GLuint index, GLuint buffer)}（GL 3.0）。 */
    public void glBindBufferBase(int target, int index, int buffer) {
        try { MH_glBindBufferBase.invokeExact(need(61), target, index, buffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBindBufferRange(GLenum target, GLuint index, GLuint buffer, GLintptr offset, GLsizeiptr size)}（GL 3.0）。 */
    public void glBindBufferRange(int target, int index, int buffer, long offset, long size) {
        try { MH_glBindBufferRange.invokeExact(need(62), target, index, buffer, offset, size); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBufferData(GLenum target, GLsizeiptr size, const void* data, GLenum usage)}（GL 1.5）。 */
    public void glBufferData(int target, long size, long data, int usage) {
        try { MH_glBufferData.invokeExact(need(63), target, size, data, usage); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBufferSubData(GLenum target, GLintptr offset, GLsizeiptr size, const void* data)}（GL 1.5）。 */
    public void glBufferSubData(int target, long offset, long size, long data) {
        try { MH_glBufferSubData.invokeExact(need(64), target, offset, size, data); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetBufferSubData(GLenum target, GLintptr offset, GLsizeiptr size, void* data)}（GL 1.5）。 */
    public void glGetBufferSubData(int target, long offset, long size, long data) {
        try { MH_glGetBufferSubData.invokeExact(need(65), target, offset, size, data); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBufferStorage(GLenum target, GLsizeiptr size, const void* data, GLbitfield flags)}（GL 4.4）。 */
    public void glBufferStorage(int target, long size, long data, int flags) {
        try { MH_glBufferStorage.invokeExact(need(66), target, size, data, flags); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void* glMapBufferRange(GLenum target, GLintptr offset, GLsizeiptr length, GLbitfield access)}（GL 3.0）。 */
    public long glMapBufferRange(int target, long offset, long length, int access) {
        try { return (long) MH_glMapBufferRange.invokeExact(need(67), target, offset, length, access); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code GLboolean glUnmapBuffer(GLenum target)}（GL 1.5）。 */
    public byte glUnmapBuffer(int target) {
        try { return (byte) MH_glUnmapBuffer.invokeExact(need(68), target); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGenVertexArrays(GLsizei n, GLuint* arrays)}（GL 3.0）。 */
    public void glGenVertexArrays(int n, long arrays) {
        try { MH_glGenVertexArrays.invokeExact(need(69), n, arrays); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDeleteVertexArrays(GLsizei n, const GLuint* arrays)}（GL 3.0）。 */
    public void glDeleteVertexArrays(int n, long arrays) {
        try { MH_glDeleteVertexArrays.invokeExact(need(70), n, arrays); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBindVertexArray(GLuint array)}（GL 3.0）。 */
    public void glBindVertexArray(int array) {
        try { MH_glBindVertexArray.invokeExact(need(71), array); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glEnableVertexAttribArray(GLuint index)}（GL 2.0）。 */
    public void glEnableVertexAttribArray(int index) {
        try { MH_glEnableVertexAttribArray.invokeExact(need(72), index); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glVertexAttribPointer(GLuint index, GLint size, GLenum type, GLboolean normalized, GLsizei stride, const void* pointer)}（GL 2.0）。 */
    public void glVertexAttribPointer(int index, int size, int type, byte normalized, int stride, long pointer) {
        try { MH_glVertexAttribPointer.invokeExact(need(73), index, size, type, normalized, stride, pointer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glVertexAttribI4i(GLuint index, GLint x, GLint y, GLint z, GLint w)}（GL 3.0）。 */
    public void glVertexAttribI4i(int index, int x, int y, int z, int w) {
        try { MH_glVertexAttribI4i.invokeExact(need(74), index, x, y, z, w); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetVertexAttribIiv(GLuint index, GLenum pname, GLint* params)}（GL 3.0）。 */
    public void glGetVertexAttribIiv(int index, int pname, long params) {
        try { MH_glGetVertexAttribIiv.invokeExact(need(75), index, pname, params); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code GLuint glCreateShader(GLenum type)}（GL 2.0）。 */
    public int glCreateShader(int type) {
        try { return (int) MH_glCreateShader.invokeExact(need(76), type); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glShaderSource(GLuint shader, GLsizei count, const GLchar*const* string, const GLint* length)}（GL 2.0）。 */
    public void glShaderSource(int shader, int count, long string, long length) {
        try { MH_glShaderSource.invokeExact(need(77), shader, count, string, length); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glCompileShader(GLuint shader)}（GL 2.0）。 */
    public void glCompileShader(int shader) {
        try { MH_glCompileShader.invokeExact(need(78), shader); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetShaderiv(GLuint shader, GLenum pname, GLint* params)}（GL 2.0）。 */
    public void glGetShaderiv(int shader, int pname, long params) {
        try { MH_glGetShaderiv.invokeExact(need(79), shader, pname, params); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetShaderInfoLog(GLuint shader, GLsizei bufSize, GLsizei* length, GLchar* infoLog)}（GL 2.0）。 */
    public void glGetShaderInfoLog(int shader, int bufSize, long length, long infoLog) {
        try { MH_glGetShaderInfoLog.invokeExact(need(80), shader, bufSize, length, infoLog); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDeleteShader(GLuint shader)}（GL 2.0）。 */
    public void glDeleteShader(int shader) {
        try { MH_glDeleteShader.invokeExact(need(81), shader); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code GLuint glCreateProgram()}（GL 2.0）。 */
    public int glCreateProgram() {
        try { return (int) MH_glCreateProgram.invokeExact(need(82)); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glAttachShader(GLuint program, GLuint shader)}（GL 2.0）。 */
    public void glAttachShader(int program, int shader) {
        try { MH_glAttachShader.invokeExact(need(83), program, shader); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glBindAttribLocation(GLuint program, GLuint index, const GLchar* name)}（GL 2.0）。 */
    public void glBindAttribLocation(int program, int index, long name) {
        try { MH_glBindAttribLocation.invokeExact(need(84), program, index, name); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glLinkProgram(GLuint program)}（GL 2.0）。 */
    public void glLinkProgram(int program) {
        try { MH_glLinkProgram.invokeExact(need(85), program); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetProgramiv(GLuint program, GLenum pname, GLint* params)}（GL 2.0）。 */
    public void glGetProgramiv(int program, int pname, long params) {
        try { MH_glGetProgramiv.invokeExact(need(86), program, pname, params); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetProgramInfoLog(GLuint program, GLsizei bufSize, GLsizei* length, GLchar* infoLog)}（GL 2.0）。 */
    public void glGetProgramInfoLog(int program, int bufSize, long length, long infoLog) {
        try { MH_glGetProgramInfoLog.invokeExact(need(87), program, bufSize, length, infoLog); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDeleteProgram(GLuint program)}（GL 2.0）。 */
    public void glDeleteProgram(int program) {
        try { MH_glDeleteProgram.invokeExact(need(88), program); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glUseProgram(GLuint program)}（GL 2.0）。 */
    public void glUseProgram(int program) {
        try { MH_glUseProgram.invokeExact(need(89), program); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code GLint glGetUniformLocation(GLuint program, const GLchar* name)}（GL 2.0）。 */
    public int glGetUniformLocation(int program, long name) {
        try { return (int) MH_glGetUniformLocation.invokeExact(need(90), program, name); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glUniform1i(GLint location, GLint v0)}（GL 2.0）。 */
    public void glUniform1i(int location, int v0) {
        try { MH_glUniform1i.invokeExact(need(91), location, v0); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code GLuint glGetUniformBlockIndex(GLuint program, const GLchar* uniformBlockName)}（GL 3.1）。 */
    public int glGetUniformBlockIndex(int program, long uniformBlockName) {
        try { return (int) MH_glGetUniformBlockIndex.invokeExact(need(92), program, uniformBlockName); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glUniformBlockBinding(GLuint program, GLuint uniformBlockIndex, GLuint uniformBlockBinding)}（GL 3.1）。 */
    public void glUniformBlockBinding(int program, int uniformBlockIndex, int uniformBlockBinding) {
        try { MH_glUniformBlockBinding.invokeExact(need(93), program, uniformBlockIndex, uniformBlockBinding); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDrawArraysInstanced(GLenum mode, GLint first, GLsizei count, GLsizei instancecount)}（GL 3.1）。 */
    public void glDrawArraysInstanced(int mode, int first, int count, int instancecount) {
        try { MH_glDrawArraysInstanced.invokeExact(need(94), mode, first, count, instancecount); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDrawElementsInstanced(GLenum mode, GLsizei count, GLenum type, const void* indices, GLsizei instancecount)}（GL 3.1）。 */
    public void glDrawElementsInstanced(int mode, int count, int type, long indices, int instancecount) {
        try { MH_glDrawElementsInstanced.invokeExact(need(95), mode, count, type, indices, instancecount); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDrawElementsInstancedBaseVertex(GLenum mode, GLsizei count, GLenum type, const void* indices, GLsizei instancecount, GLint basevertex)}（GL 3.2）。 */
    public void glDrawElementsInstancedBaseVertex(int mode, int count, int type, long indices, int instancecount, int basevertex) {
        try { MH_glDrawElementsInstancedBaseVertex.invokeExact(need(96), mode, count, type, indices, instancecount, basevertex); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code GLsync glFenceSync(GLenum condition, GLbitfield flags)}（GL 3.2）。 */
    public long glFenceSync(int condition, int flags) {
        try { return (long) MH_glFenceSync.invokeExact(need(97), condition, flags); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code GLenum glClientWaitSync(GLsync sync, GLbitfield flags, GLuint64 timeout)}（GL 3.2）。 */
    public int glClientWaitSync(long sync, int flags, long timeout) {
        try { return (int) MH_glClientWaitSync.invokeExact(need(98), sync, flags, timeout); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glWaitSync(GLsync sync, GLbitfield flags, GLuint64 timeout)}（GL 3.2）。 */
    public void glWaitSync(long sync, int flags, long timeout) {
        try { MH_glWaitSync.invokeExact(need(99), sync, flags, timeout); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDeleteSync(GLsync sync)}（GL 3.2）。 */
    public void glDeleteSync(long sync) {
        try { MH_glDeleteSync.invokeExact(need(100), sync); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGenQueries(GLsizei n, GLuint* ids)}（GL 1.5）。 */
    public void glGenQueries(int n, long ids) {
        try { MH_glGenQueries.invokeExact(need(101), n, ids); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glDeleteQueries(GLsizei n, const GLuint* ids)}（GL 1.5）。 */
    public void glDeleteQueries(int n, long ids) {
        try { MH_glDeleteQueries.invokeExact(need(102), n, ids); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetQueryiv(GLenum target, GLenum pname, GLint* params)}（GL 1.5）。 */
    public void glGetQueryiv(int target, int pname, long params) {
        try { MH_glGetQueryiv.invokeExact(need(103), target, pname, params); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glQueryCounter(GLuint id, GLenum target)}（GL 3.3）。 */
    public void glQueryCounter(int id, int target) {
        try { MH_glQueryCounter.invokeExact(need(104), id, target); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetQueryObjectiv(GLuint id, GLenum pname, GLint* params)}（GL 1.5）。 */
    public void glGetQueryObjectiv(int id, int pname, long params) {
        try { MH_glGetQueryObjectiv.invokeExact(need(105), id, pname, params); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void glGetQueryObjecti64v(GLuint id, GLenum pname, GLint64* params)}（GL 3.3）。 */
    public void glGetQueryObjecti64v(int id, int pname, long params) {
        try { MH_glGetQueryObjecti64v.invokeExact(need(106), id, pname, params); } catch (Throwable t) { throw rethrow(t); }
    }
}
