package com.nishiyu.enderframelib.core.paint.gl;

import static com.nishiyu.enderframelib.core.paint.gl.Gl.*;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.FilterMode;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuTexture;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.TextureDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.TextureFormat;
import java.nio.ByteBuffer;

/**
 * {@link GlDevice} のテクスチャと描画先（計画書 §3.8 M6c ③ で {@link GlDevice} から分けた）: GL のテクスチャか、MSAA・深度の
 * レンダーバッファと、描画先にするときのフレームバッファ（色だけと、深度つき）を持つ。
 */
final class GlTexture implements GpuTexture {
    final GlApi gl;
    final int id, rboId, w, h, samples;
    final TextureFormat format;
    final boolean renderTarget, owned;
    /** 使う範囲（M9-2H。{@link GpuTexture#use}。下端の原点の側に置く: GL の行 0 から {@code uh} 行）。 */
    int uw, uh;
    private int fbo;
    private int depthFbo;
    private int attachedDepthRbo;

    GlTexture(GlApi gl, int id, int rboId, int w, int h, TextureFormat format, int samples, boolean renderTarget, boolean owned) {
        this.gl = gl;
        this.id = id;
        this.rboId = rboId;
        this.w = this.uw = w;
        this.h = this.uh = h;
        this.format = format;
        this.samples = samples;
        this.renderTarget = renderTarget;
        this.owned = owned;
    }

    /** {@code desc} のテクスチャを作る（{@code samples} は装置の上限に丸めた数）。 */
    static GlTexture create(GlApi gl, TextureDesc desc, int samples) {
        if (desc.format() == TextureFormat.DEPTH24) {
            int rbo = renderbuffer(gl, samples, GL_DEPTH_COMPONENT24, desc.width(), desc.height());
            return new GlTexture(gl, 0, rbo, desc.width(), desc.height(), desc.format(), samples, desc.renderTarget(), true);
        }
        int internal, format, type;
        switch (desc.format()) {
            case RGBA8 -> { internal = GL_RGBA8; format = GL_RGBA; type = GL_UNSIGNED_BYTE; }
            case R8 -> { internal = GL_R8; format = GL_RED; type = GL_UNSIGNED_BYTE; }
            case RGBA16F -> { internal = GL_RGBA16F; format = GL_RGBA; type = GL_HALF_FLOAT; }
            default -> throw new UnsupportedOperationException(desc.format().name());
        }
        if (samples > 1) {
            int rbo = renderbuffer(gl, samples, internal, desc.width(), desc.height());
            return new GlTexture(gl, 0, rbo, desc.width(), desc.height(), desc.format(), samples, true, true);
        }
        int id = gl.glGenTextures();
        int prev = gl.glGetInteger(GL_TEXTURE_BINDING_2D);
        gl.glBindTexture(GL_TEXTURE_2D, id);
        int glFilter = desc.filter() == FilterMode.LINEAR ? GL_LINEAR : GL_NEAREST;
        gl.glTexImage2D(GL_TEXTURE_2D, 0, internal, desc.width(), desc.height(), 0, format, type, (ByteBuffer) null);
        gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, glFilter);
        gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, glFilter);
        gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        gl.glBindTexture(GL_TEXTURE_2D, prev);
        return new GlTexture(gl, id, 0, desc.width(), desc.height(), desc.format(), 1, desc.renderTarget(), true);
    }

    private static int renderbuffer(GlApi gl, int samples, int internal, int w, int h) {
        int rbo = gl.glGenRenderbuffers();
        int prevRbo = gl.glGetInteger(GL_RENDERBUFFER_BINDING);
        gl.glBindRenderbuffer(GL_RENDERBUFFER, rbo);
        if (samples > 1) gl.glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, internal, w, h);
        else gl.glRenderbufferStorage(GL_RENDERBUFFER, internal, w, h);
        gl.glBindRenderbuffer(GL_RENDERBUFFER, prevRbo);
        return rbo;
    }

    /** 描画先のフレームバッファ（{@code depth} があれば深度つきの方。初めて使うときに作る）。 */
    int fbo(GlTexture depth) {
        if (depth == null) {
            if (fbo == 0) fbo = createFbo(null);
            return fbo;
        }
        if (depthFbo == 0) {
            depthFbo = createFbo(depth);
            attachedDepthRbo = depth.rboId;
        } else if (attachedDepthRbo != depth.rboId) {
            int prev = gl.glGetInteger(GL_FRAMEBUFFER_BINDING);
            gl.glBindFramebuffer(GL_FRAMEBUFFER, depthFbo);
            gl.glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth.rboId);
            attachedDepthRbo = depth.rboId;
            gl.glBindFramebuffer(GL_FRAMEBUFFER, prev);
        }
        return depthFbo;
    }

    private int createFbo(GlTexture depth) {
        int prev = gl.glGetInteger(GL_FRAMEBUFFER_BINDING);
        int f = gl.glGenFramebuffers();
        gl.glBindFramebuffer(GL_FRAMEBUFFER, f);
        if (rboId != 0) {
            gl.glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, rboId);
        } else {
            gl.glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, id, 0);
        }
        if (depth != null) {
            gl.glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth.rboId);
        }
        if (gl.glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            gl.glBindFramebuffer(GL_FRAMEBUFFER, prev);
            gl.glDeleteFramebuffers(f);
            throw new IllegalStateException("描画先にできないテクスチャ: " + format);
        }
        gl.glBindFramebuffer(GL_FRAMEBUFFER, prev);
        return f;
    }

    void contentOk() {
        if ((format != TextureFormat.RGBA8 && format != TextureFormat.R8) || samples > 1) {
            throw new UnsupportedOperationException("内容を読み書きできない形式: " + format);
        }
    }

    /** コピー・MSAA の解決は形式を問わない画素の移動なので、内容を読み書きできない RGBA16F（Bloom の HDR）も通す。 */
    void copyableOk() {
        if (format != TextureFormat.RGBA8 && format != TextureFormat.R8 && format != TextureFormat.RGBA16F) {
            throw new UnsupportedOperationException("内容を読み書きできない形式: " + format);
        }
    }

    void checkRegion(int x, int y, int rw, int rh) {
        if (x < 0 || y < 0 || rw < 0 || rh < 0 || x + rw > uw || y + rh > uh) {
            throw new IllegalArgumentException("領域がテクスチャの外: " + x + "," + y + " " + rw + "x" + rh + " in " + uw + "x" + uh);
        }
    }

    /** 内容の画素の形（{@code R8} は赤、他は RGBA）。 */
    int pixelFormat() {
        return format == TextureFormat.R8 ? GL_RED : GL_RGBA;
    }

    @Override public int width() { return w; }
    @Override public int height() { return h; }
    @Override public int usedWidth() { return uw; }
    @Override public int usedHeight() { return uh; }

    @Override
    public void use(int w, int h) {
        GpuTexture.checkUse(this, w, h);
        uw = w;
        uh = h;
    }
    @Override public TextureFormat format() { return format; }

    @Override
    public void close() {
        if (fbo != 0) { gl.glDeleteFramebuffers(fbo); fbo = 0; }
        if (depthFbo != 0) { gl.glDeleteFramebuffers(depthFbo); depthFbo = 0; }
        if (owned) {
            if (id != 0) gl.glDeleteTextures(id);
            if (rboId != 0) gl.glDeleteRenderbuffers(rboId);
        }
    }
}
