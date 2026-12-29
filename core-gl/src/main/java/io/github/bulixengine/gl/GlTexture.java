package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import java.nio.ByteBuffer;

/**
 * {@link GlDevice} のテクスチャと描画先（計画書 §3.8 M6c ③ で {@link GlDevice} から分けた）: GL のテクスチャか、MSAA・深度の
 * レンダーバッファと、描画先にするときのフレームバッファ（色だけと、深度つき）を持つ。GL の名前は {@link #names} が持ち、装置がその持ち主に
 * なる: このテクスチャを閉じても、装置を閉じても、同じ 1 つの一覧を 1 度だけ閉じる（M6a-14）。
 */
final class GlTexture implements GpuTexture {
    private final GlApi gl;
    private final OwnedResources device;
    private final OwnedResources names = new OwnedResources();
    /** GL のテクスチャ（レンダーバッファなら 0）と、レンダーバッファ（テクスチャなら 0）。 */
    final int id, rboId;
    final int w, h, samples, levels;
    final TextureFormat format;
    /** 分け合う画像を読む物なら、その画像（書き換えない。M9-7）。 */
    private GlImage image;
    /** 使う範囲（M9-2H。{@link GpuTexture#use}。下端の原点の側に置く: GL の行 0 から {@code uh} 行）。 */
    int uw, uh;
    private int fbo;
    private int depthFbo;
    /** 深度つきのフレームバッファに今付いている深度（番号は消した後に使い回されるので、番号でなく物で見分ける）。 */
    private GlTexture attachedDepth;

    /** ホストのテクスチャ {@code id} を包む（閉じても {@code id} は消さない）。 */
    GlTexture(GlApi gl, OwnedResources device, int id, int w, int h) {
        this.gl = gl;
        this.device = device;
        this.id = id;
        this.rboId = 0;
        this.w = this.uw = w;
        this.h = this.uh = h;
        this.format = TextureFormat.RGBA8;
        this.samples = 1;
        this.levels = 1;
        device.own(names);
    }

    /** 分け合う画像 {@code image} を読む物（閉じると使い終えたと知らせる）。 */
    GlTexture(GlApi gl, OwnedResources device, GlImage image) {
        this.gl = gl;
        this.device = device;
        this.id = image.id;
        this.rboId = 0;
        this.w = this.uw = image.w;
        this.h = this.uh = image.h;
        this.format = image.format;
        this.samples = 1;
        this.levels = 1;
        this.image = image;
        names.own(() -> image.release(gl));
        device.own(names);
    }

    /** {@code desc} のテクスチャを作る（{@code samples} は装置の上限に丸めた数）。 */
    GlTexture(GlApi gl, OwnedResources device, TextureDesc desc, int samples) {
        this.gl = gl;
        this.device = device;
        this.w = this.uw = desc.width();
        this.h = this.uh = desc.height();
        this.format = desc.format();
        this.samples = samples;
        this.levels = desc.mipLevels();
        boolean depth = format == TextureFormat.DEPTH24;
        try {
            this.rboId = depth || samples > 1 ? renderbuffer(depth ? GL_DEPTH_COMPONENT24 : internalFormat()) : 0;
            this.id = rboId == 0 ? texture(desc.filter() == FilterMode.LINEAR) : 0;
            device.own(names);
        } catch (RuntimeException | Error e) {
            names.closeAfter(e);
            throw e;
        }
    }

    private int internalFormat() {
        return switch (format) {
            case RGBA8 -> GL_RGBA8;
            case RGBA8_SRGB -> GL_SRGB8_ALPHA8;
            case R8 -> GL_R8;
            case RGBA16F -> GL_RGBA16F;
            default -> throw new UnsupportedOperationException(format.name());
        };
    }

    private int texture(boolean linear) {
        int internal = internalFormat();
        int prev = gl.glGetInteger(GL_TEXTURE_BINDING_2D);
        int source = gl.glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING); // 中身なしで作るのに、ホストが結んだバッファの中身を読ませない（M9-8）
        int tex = GlNames.texture(gl, names);
        try {
            if (source != 0) gl.glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            gl.glBindTexture(GL_TEXTURE_2D, tex);
            for (int k = 0; k < levels; k++) {
                gl.glTexImage2D(GL_TEXTURE_2D, k, internal, Math.max(1, w >> k), Math.max(1, h >> k), 0, pixelFormat(),
                        format == TextureFormat.RGBA16F ? GL_HALF_FLOAT : GL_UNSIGNED_BYTE, (ByteBuffer) null);
            }
            int filter = linear ? GL_LINEAR : GL_NEAREST;
            if (levels > 1) gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, levels - 1);
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, levels == 1 ? filter : linear ? GL_LINEAR_MIPMAP_LINEAR : GL_NEAREST_MIPMAP_LINEAR);
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        } finally {
            OwnedResources undo = new OwnedResources();
            undo.own(() -> gl.glBindTexture(GL_TEXTURE_2D, prev));
            if (source != 0) undo.own(() -> gl.glBindBuffer(GL_PIXEL_UNPACK_BUFFER, source));
            undo.close();
        }
        return tex;
    }

    private int renderbuffer(int internal) {
        int prev = gl.glGetInteger(GL_RENDERBUFFER_BINDING);
        int rbo = GlNames.renderbuffer(gl, names);
        try {
            gl.glBindRenderbuffer(GL_RENDERBUFFER, rbo);
            if (samples > 1) gl.glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, internal, w, h);
            else gl.glRenderbufferStorage(GL_RENDERBUFFER, internal, w, h);
        } finally {
            gl.glBindRenderbuffer(GL_RENDERBUFFER, prev);
        }
        return rbo;
    }

    /**
     * 描画先のフレームバッファ（{@code depth} があれば深度つきの方。初めて使うときに作る）。フレームの間だけ呼ぶ: 作る・深度を付け替えるときは
     * {@code GL_DRAW_FRAMEBUFFER} の結び付けを変え、元へはフレームの終わりが戻す（{@code GL_READ_FRAMEBUFFER} は変えない: 写しの元を先に結んである）。
     */
    int fbo(GlTexture depth) {
        if (depth == null) {
            if (fbo == 0) fbo = createFbo(null);
            return fbo;
        }
        if (depthFbo == 0) {
            depthFbo = createFbo(depth);
        } else if (attachedDepth != depth) {
            attachedDepth = null; // 途中で失敗したら、次は付け直す
            gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, depthFbo);
            gl.glFramebufferRenderbuffer(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth.rboId);
        }
        attachedDepth = depth;
        return depthFbo;
    }

    private int createFbo(GlTexture depth) {
        OwnedResources made = new OwnedResources();
        try {
            int f = GlNames.framebuffer(gl, made);
            gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, f);
            if (rboId != 0) {
                gl.glFramebufferRenderbuffer(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, rboId);
            } else {
                gl.glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, id, 0);
            }
            if (depth != null) {
                gl.glFramebufferRenderbuffer(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth.rboId);
            }
            if (gl.glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
                throw new IllegalStateException("描画先にできないテクスチャ: " + format);
            }
            names.own(made);
            return f;
        } catch (RuntimeException | Error e) {
            made.closeAfter(e);
            throw e;
        }
    }

    /** 描画先・送り先にするテクスチャか確かめる（分け合う画像は読むだけ）。 */
    GlTexture writable() {
        if (image != null) throw new IllegalArgumentException("書き換えない画像へは描けない");
        return this;
    }

    /** 分け合う画像（{@link GlDevice#createImage}。そうでなければ投げる）。 */
    GlImage image() {
        if (image == null) throw new IllegalArgumentException("createImage で作った画像でない");
        return image;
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
    @Override public int mipLevels() { return levels; }

    @Override
    public void close() {
        device.release(names);
    }
}
