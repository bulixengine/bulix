package io.github.bulixengine.desktop.gl;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.gl.GlApi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

/**
 * GL の口 {@link GlApi} の FFM 版（計画書 §3.8 BX-259 ③。Java 25）: 生成した呼び出しの部品 {@link GlFunctions} の上で、配列・文字列・
 * 直接のバッファを C の形（番地）へ写す。1 つの GL のコンテキストに付き、そのコンテキストを現在にしたスレッドだけが呼ぶ
 * （小さな値の受け渡しの面はそのスレッドのもの）。版と拡張は作るときに 1 度だけ問い合わせる（コンテキストが現在であること）。
 */
public final class FfmGlApi implements GlApi {
    private static final int GL_EXTENSIONS = 0x1F03, GL_MAJOR_VERSION = 0x821B, GL_MINOR_VERSION = 0x821C, GL_NUM_EXTENSIONS = 0x821D;
    private static final int GL_INFO_LOG_LENGTH = 0x8B84;
    private static final int SCRATCH_BYTES = 256;

    private final GlFunctions f;
    /** 小さな値（数個の int・float・GLboolean・名前 1 つ）の受け渡しの面。 */
    private final MemorySegment scratch;
    private final int version;
    private final Set<String> extensions = new HashSet<>();

    /** 現在のコンテキストの GL の口を開く所（窓の系ごとに、関数の引き方が違う。試験は偽物を開く）。 */
    @FunctionalInterface
    public interface Opener {
        GlApi open(Arena arena);
    }

    /** 今現在のコンテキストの関数を {@code resolve}（名前 → 番地）で引いて、口を開く。OpenGL 3.2 に満たなければ投げる。 */
    public static FfmGlApi open(Function<String, MemorySegment> resolve, Arena arena) {
        GlFunctions functions = new GlFunctions(resolve);
        if (!functions.has("glBlitFramebuffer")) throw new IllegalStateException("OpenGL 3.2 の関数が無い: " + functions.missing());
        FfmGlApi gl = new FfmGlApi(functions, arena);
        if (!gl.version(3, 2)) throw new IllegalStateException("OpenGL 3.2 に満たない: " + gl.describe());
        return gl;
    }

    /**
     * 今現在のコンテキストの関数 {@code functions} の上に作る。受け渡しの面は {@code arena} に取る（{@code arena} は呼び手のもので、コンテキストと
     * 一緒に閉じる）。
     */
    public FfmGlApi(GlFunctions functions, Arena arena) {
        this.f = functions;
        this.scratch = arena.allocate(SCRATCH_BYTES, 16);
        this.version = glGetInteger(GL_MAJOR_VERSION) * 10 + glGetInteger(GL_MINOR_VERSION);
        int n = glGetInteger(GL_NUM_EXTENSIONS);
        for (int i = 0; i < n; i++) {
            long s = f.glGetStringi(GL_EXTENSIONS, i);
            if (s != 0L) extensions.add(cString(s));
        }
    }

    /** 生成した呼び出しの部品（口に無い関数を直に呼ぶ試験と、関数の有無の問い合わせ）。 */
    public GlFunctions functions() {
        return f;
    }

    /** {@code GL_VENDOR}・{@code GL_RENDERER}・{@code GL_VERSION} を 1 行にしたもの（記録用）。 */
    public String describe() {
        return glGetString(0x1F00) + " / " + glGetString(0x1F01) + " / " + glGetString(0x1F02);
    }

    private static String cString(long address) {
        return address == 0L ? "" : MemorySegment.ofAddress(address).reinterpret(Long.MAX_VALUE).getString(0, StandardCharsets.UTF_8);
    }

    private static long address(ByteBuffer buffer) {
        if (buffer == null) return 0L;
        if (!buffer.isDirect()) throw new IllegalArgumentException("GL へ渡すバッファは直接のバッファ");
        return MemorySegment.ofBuffer(buffer).address();
    }

    private static int size(ByteBuffer buffer) {
        return buffer == null ? 0 : buffer.remaining();
    }

    /** {@code count} 個の配列を受ける {@code glGet*v} の受け渡し（大きな配列だけ一時の面を取る）。 */
    @FunctionalInterface
    private interface Getv {
        void get(MemorySegment out);
    }

    private void getv(long bytes, Getv call, java.util.function.Consumer<MemorySegment> read) {
        if (bytes <= SCRATCH_BYTES) {
            call.get(scratch);
            read.accept(scratch);
            return;
        }
        try (Arena temp = Arena.ofConfined()) {
            MemorySegment m = temp.allocate(bytes, 16);
            call.get(m);
            read.accept(m);
        }
    }

    @Override
    public boolean version(int major, int minor) {
        return version >= major * 10 + minor;
    }

    @Override
    public boolean extension(String name) {
        return extensions.contains(name);
    }

    @Override public String glGetString(int name) { return cString(f.glGetString(name)); }
    @Override public void glEnable(int cap) { f.glEnable(cap); }
    @Override public void glDisable(int cap) { f.glDisable(cap); }
    @Override public boolean glIsEnabled(int cap) { return f.glIsEnabled(cap) != 0; }

    @Override
    public int glGetInteger(int pname) {
        f.glGetIntegerv(pname, scratch.address());
        return scratch.get(JAVA_INT, 0);
    }

    @Override
    public void glGetIntegerv(int pname, int[] out) {
        getv(4L * Math.max(16, out.length), m -> f.glGetIntegerv(pname, m.address()), m -> MemorySegment.copy(m, JAVA_INT, 0, out, 0, out.length));
    }

    @Override
    public int glGetIntegeri(int target, int index) {
        f.glGetIntegeri_v(target, index, scratch.address());
        return scratch.get(JAVA_INT, 0);
    }

    @Override
    public void glGetFloatv(int pname, float[] out) {
        getv(4L * Math.max(16, out.length), m -> f.glGetFloatv(pname, m.address()), m -> MemorySegment.copy(m, JAVA_FLOAT, 0, out, 0, out.length));
    }

    @Override
    public boolean glGetBoolean(int pname) {
        f.glGetBooleanv(pname, scratch.address());
        return scratch.get(JAVA_BYTE, 0) != 0;
    }

    @Override
    public void glGetBooleanv(int pname, boolean[] out) {
        getv(Math.max(16, out.length), m -> f.glGetBooleanv(pname, m.address()), m -> {
            for (int i = 0; i < out.length; i++) out[i] = m.get(JAVA_BYTE, i) != 0;
        });
    }

    @Override
    public long glGetInteger64i(int target, int index) {
        f.glGetInteger64i_v(target, index, scratch.address());
        return scratch.get(JAVA_LONG, 0);
    }

    @Override public void glEnablei(int cap, int index) { f.glEnablei(cap, index); }
    @Override public void glDisablei(int cap, int index) { f.glDisablei(cap, index); }
    @Override public void glPixelStorei(int pname, int param) { f.glPixelStorei(pname, param); }
    @Override public void glViewport(int x, int y, int width, int height) { f.glViewport(x, y, width, height); }
    @Override public void glScissor(int x, int y, int width, int height) { f.glScissor(x, y, width, height); }
    @Override public void glViewportIndexedf(int index, float x, float y, float width, float height) { f.glViewportIndexedf(index, x, y, width, height); }
    @Override public void glScissorIndexed(int index, int x, int y, int width, int height) { f.glScissorIndexed(index, x, y, width, height); }
    @Override public void glDepthRange(double near, double far) { f.glDepthRange(near, far); }
    @Override public void glDepthRangeIndexed(int index, double near, double far) { f.glDepthRangeIndexed(index, near, far); }
    @Override public void glClipControl(int origin, int depth) { f.glClipControl(origin, depth); }
    @Override public void glPolygonMode(int face, int mode) { f.glPolygonMode(face, mode); }
    @Override public void glClearColor(float r, float g, float b, float a) { f.glClearColor(r, g, b, a); }
    @Override public void glClearDepth(double depth) { f.glClearDepth(depth); }
    @Override public void glClear(int mask) { f.glClear(mask); }
    @Override public void glColorMaski(int buffer, boolean r, boolean g, boolean b, boolean a) { f.glColorMaski(buffer, bool(r), bool(g), bool(b), bool(a)); }
    @Override public void glDepthMask(boolean flag) { f.glDepthMask(bool(flag)); }
    @Override public void glDepthFunc(int func) { f.glDepthFunc(func); }
    @Override public void glCullFace(int mode) { f.glCullFace(mode); }
    @Override public void glFrontFace(int mode) { f.glFrontFace(mode); }
    @Override public void glPolygonOffset(float factor, float units) { f.glPolygonOffset(factor, units); }
    @Override public void glBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) { f.glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha); }
    @Override public void glBlendFuncSeparatei(int buffer, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) { f.glBlendFuncSeparatei(buffer, srcRgb, dstRgb, srcAlpha, dstAlpha); }
    @Override public void glBlendEquationSeparate(int rgb, int alpha) { f.glBlendEquationSeparate(rgb, alpha); }
    @Override public void glBlendEquationSeparatei(int buffer, int rgb, int alpha) { f.glBlendEquationSeparatei(buffer, rgb, alpha); }
    @Override public void glFlush() { f.glFlush(); }
    @Override public void glFinish() { f.glFinish(); }

    private static byte bool(boolean b) {
        return b ? (byte) 1 : (byte) 0;
    }

    /** {@code glGen*}・{@code glDelete*} の形（数・名前の配列の番地）。 */
    @FunctionalInterface
    private interface Names {
        void call(int n, long names);
    }

    /** 名前を 1 つ作る {@code glGen*}。 */
    private int genOne(Names gen) {
        scratch.set(JAVA_INT, 0, 0);
        gen.call(1, scratch.address());
        return scratch.get(JAVA_INT, 0);
    }

    /** 名前を 1 つ消す {@code glDelete*}。 */
    private void deleteOne(Names delete, int name) {
        scratch.set(JAVA_INT, 0, name);
        delete.call(1, scratch.address());
    }

    @Override public void glActiveTexture(int texture) { f.glActiveTexture(texture); }
    @Override public int glGenTextures() { return genOne(f::glGenTextures); }
    @Override public void glDeleteTextures(int texture) { deleteOne(f::glDeleteTextures, texture); }
    @Override public void glBindTexture(int target, int texture) { f.glBindTexture(target, texture); }
    @Override public void glBindSampler(int unit, int sampler) { f.glBindSampler(unit, sampler); }
    @Override public void glTexParameteri(int target, int pname, int param) { f.glTexParameteri(target, pname, param); }

    @Override
    public void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, ByteBuffer pixels) {
        f.glTexImage2D(target, level, internalFormat, width, height, border, format, type, address(pixels));
    }

    @Override
    public void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        f.glTexSubImage2D(target, level, x, y, width, height, format, type, address(pixels));
    }

    @Override public void glTexBuffer(int target, int internalFormat, int buffer) { f.glTexBuffer(target, internalFormat, buffer); }

    @Override
    public void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        f.glReadPixels(x, y, width, height, format, type, address(pixels));
    }

    @Override public int glGenRenderbuffers() { return genOne(f::glGenRenderbuffers); }
    @Override public void glDeleteRenderbuffers(int renderbuffer) { deleteOne(f::glDeleteRenderbuffers, renderbuffer); }
    @Override public void glBindRenderbuffer(int target, int renderbuffer) { f.glBindRenderbuffer(target, renderbuffer); }
    @Override public void glRenderbufferStorage(int target, int internalFormat, int width, int height) { f.glRenderbufferStorage(target, internalFormat, width, height); }

    @Override
    public void glRenderbufferStorageMultisample(int target, int samples, int internalFormat, int width, int height) {
        f.glRenderbufferStorageMultisample(target, samples, internalFormat, width, height);
    }

    @Override public int glGenFramebuffers() { return genOne(f::glGenFramebuffers); }
    @Override public void glDeleteFramebuffers(int framebuffer) { deleteOne(f::glDeleteFramebuffers, framebuffer); }
    @Override public void glBindFramebuffer(int target, int framebuffer) { f.glBindFramebuffer(target, framebuffer); }

    @Override
    public void glFramebufferTexture2D(int target, int attachment, int texTarget, int texture, int level) {
        f.glFramebufferTexture2D(target, attachment, texTarget, texture, level);
    }

    @Override
    public void glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) {
        f.glFramebufferRenderbuffer(target, attachment, renderbufferTarget, renderbuffer);
    }

    @Override public int glCheckFramebufferStatus(int target) { return f.glCheckFramebufferStatus(target); }

    @Override
    public void glBlitFramebuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) {
        f.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter);
    }

    @Override public int glGenBuffers() { return genOne(f::glGenBuffers); }
    @Override public void glDeleteBuffers(int buffer) { deleteOne(f::glDeleteBuffers, buffer); }
    @Override public void glBindBuffer(int target, int buffer) { f.glBindBuffer(target, buffer); }
    @Override public void glBindBufferBase(int target, int index, int buffer) { f.glBindBufferBase(target, index, buffer); }
    @Override public void glBindBufferRange(int target, int index, int buffer, long offset, long size) { f.glBindBufferRange(target, index, buffer, offset, size); }
    @Override public void glBufferData(int target, ByteBuffer data, int usage) { f.glBufferData(target, size(data), address(data), usage); }
    @Override public void glBufferData(int target, long size, int usage) { f.glBufferData(target, size, 0L, usage); }
    @Override public void glBufferSubData(int target, long offset, ByteBuffer data) { f.glBufferSubData(target, offset, size(data), address(data)); }
    @Override public void glGetBufferSubData(int target, long offset, ByteBuffer data) { f.glGetBufferSubData(target, offset, size(data), address(data)); }

    /** GL 4.4 と {@code GL_ARB_buffer_storage} は同じ名前の関数（どちらかがあれば番地が引ける）。 */
    @Override public void glBufferStorage(int target, long size, int flags) { f.glBufferStorage(target, size, 0L, flags); }

    @Override
    public ByteBuffer glMapBufferRange(int target, long offset, long length, int access) {
        long p = f.glMapBufferRange(target, offset, length, access);
        if (p == 0L) return null;
        return MemorySegment.ofAddress(p).reinterpret(length).asByteBuffer().order(ByteOrder.nativeOrder());
    }

    @Override public boolean glUnmapBuffer(int target) { return f.glUnmapBuffer(target) != 0; }

    @Override public int glGenVertexArrays() { return genOne(f::glGenVertexArrays); }
    @Override public void glDeleteVertexArrays(int array) { deleteOne(f::glDeleteVertexArrays, array); }
    @Override public void glBindVertexArray(int array) { f.glBindVertexArray(array); }
    @Override public void glEnableVertexAttribArray(int index) { f.glEnableVertexAttribArray(index); }

    @Override
    public void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) {
        f.glVertexAttribPointer(index, size, type, bool(normalized), stride, offset);
    }

    @Override public void glVertexAttribI4i(int index, int x, int y, int z, int w) { f.glVertexAttribI4i(index, x, y, z, w); }

    @Override
    public void glGetVertexAttribIiv(int index, int pname, int[] out) {
        getv(4L * Math.max(16, out.length), m -> f.glGetVertexAttribIiv(index, pname, m.address()), m -> MemorySegment.copy(m, JAVA_INT, 0, out, 0, out.length));
    }

    @Override public int glCreateShader(int type) { return f.glCreateShader(type); }

    @Override
    public void glShaderSource(int shader, String source) {
        try (Arena temp = Arena.ofConfined()) {
            byte[] utf8 = source.getBytes(StandardCharsets.UTF_8);
            MemorySegment text = temp.allocate(utf8.length + 1L);
            MemorySegment.copy(utf8, 0, text, JAVA_BYTE, 0, utf8.length);
            MemorySegment strings = temp.allocate(JAVA_LONG);
            strings.set(JAVA_LONG, 0, text.address());
            MemorySegment lengths = temp.allocate(JAVA_INT);
            lengths.set(JAVA_INT, 0, utf8.length);
            f.glShaderSource(shader, 1, strings.address(), lengths.address());
        }
    }

    @Override public void glCompileShader(int shader) { f.glCompileShader(shader); }

    @Override
    public int glGetShaderi(int shader, int pname) {
        f.glGetShaderiv(shader, pname, scratch.address());
        return scratch.get(JAVA_INT, 0);
    }

    @Override
    public String glGetShaderInfoLog(int shader) {
        int length = glGetShaderi(shader, GL_INFO_LOG_LENGTH);
        if (length <= 0) return "";
        try (Arena temp = Arena.ofConfined()) {
            MemorySegment text = temp.allocate(length);
            MemorySegment written = temp.allocate(JAVA_INT);
            f.glGetShaderInfoLog(shader, length, written.address(), text.address());
            return log(text, written.get(JAVA_INT, 0));
        }
    }

    @Override public void glDeleteShader(int shader) { f.glDeleteShader(shader); }
    @Override public int glCreateProgram() { return f.glCreateProgram(); }
    @Override public void glAttachShader(int program, int shader) { f.glAttachShader(program, shader); }

    @Override
    public void glBindAttribLocation(int program, int index, String name) {
        try (Arena temp = Arena.ofConfined()) {
            f.glBindAttribLocation(program, index, temp.allocateFrom(name).address());
        }
    }

    @Override public void glLinkProgram(int program) { f.glLinkProgram(program); }

    @Override
    public int glGetProgrami(int program, int pname) {
        f.glGetProgramiv(program, pname, scratch.address());
        return scratch.get(JAVA_INT, 0);
    }

    @Override
    public String glGetProgramInfoLog(int program) {
        int length = glGetProgrami(program, GL_INFO_LOG_LENGTH);
        if (length <= 0) return "";
        try (Arena temp = Arena.ofConfined()) {
            MemorySegment text = temp.allocate(length);
            MemorySegment written = temp.allocate(JAVA_INT);
            f.glGetProgramInfoLog(program, length, written.address(), text.address());
            return log(text, written.get(JAVA_INT, 0));
        }
    }

    private static String log(MemorySegment text, int written) {
        byte[] b = new byte[Math.max(0, Math.min(written, (int) text.byteSize()))];
        MemorySegment.copy(text, JAVA_BYTE, 0, b, 0, b.length);
        return new String(b, StandardCharsets.UTF_8);
    }

    @Override public void glDeleteProgram(int program) { f.glDeleteProgram(program); }
    @Override public void glUseProgram(int program) { f.glUseProgram(program); }

    @Override
    public int glGetUniformLocation(int program, String name) {
        try (Arena temp = Arena.ofConfined()) {
            return f.glGetUniformLocation(program, temp.allocateFrom(name).address());
        }
    }

    @Override public void glUniform1i(int location, int value) { f.glUniform1i(location, value); }

    @Override
    public int glGetUniformBlockIndex(int program, String name) {
        try (Arena temp = Arena.ofConfined()) {
            return f.glGetUniformBlockIndex(program, temp.allocateFrom(name).address());
        }
    }

    @Override public void glUniformBlockBinding(int program, int blockIndex, int binding) { f.glUniformBlockBinding(program, blockIndex, binding); }

    @Override
    public void glDrawArraysInstanced(int mode, int first, int count, int instances) {
        f.glDrawArraysInstanced(mode, first, count, instances);
    }

    @Override
    public void glDrawElementsInstanced(int mode, int count, int type, long offset, int instances) {
        f.glDrawElementsInstanced(mode, count, type, offset, instances);
    }

    @Override
    public void glDrawElementsInstancedBaseVertex(int mode, int count, int type, long offset, int instances, int baseVertex) {
        f.glDrawElementsInstancedBaseVertex(mode, count, type, offset, instances, baseVertex);
    }

    @Override public long glFenceSync(int condition, int flags) { return f.glFenceSync(condition, flags); }
    @Override public int glClientWaitSync(long sync, int flags, long timeoutNanos) { return f.glClientWaitSync(sync, flags, timeoutNanos); }
    @Override public void glWaitSync(long sync, int flags, long timeout) { f.glWaitSync(sync, flags, timeout); }
    @Override public void glDeleteSync(long sync) { f.glDeleteSync(sync); }
    @Override public int glGenQueries() { return genOne(f::glGenQueries); }
    @Override public void glDeleteQueries(int query) { deleteOne(f::glDeleteQueries, query); }
    @Override public void glQueryCounter(int query, int target) { f.glQueryCounter(query, target); }

    @Override
    public int glGetQueryi(int target, int pname) {
        f.glGetQueryiv(target, pname, scratch.address());
        return scratch.get(JAVA_INT, 0);
    }


    @Override
    public int glGetQueryObjecti(int query, int pname) {
        f.glGetQueryObjectiv(query, pname, scratch.address());
        return scratch.get(JAVA_INT, 0);
    }

    /** GL 3.3 と {@code GL_ARB_timer_query} は同じ名前の関数。 */
    @Override
    public long glGetQueryObjecti64(int query, int pname) {
        f.glGetQueryObjecti64v(query, pname, scratch.address());
        return scratch.get(JAVA_LONG, 0);
    }
}
