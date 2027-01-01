package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.spi.gpu.description.FilterMode;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.nio.ByteBuffer;

/**
 * GL のテクスチャの実体 1 枚（BX-396・BX-403）。文脈を分け合う装置が、中身の決まった画像と描画先を、それぞれの {@link GlTexture} で一緒に使う。使う物を
 * 数え、最後の 1 つを閉じた装置が、自分の文脈で消す（作った装置は先に閉じていてよい）。数の読み書きはどのスレッドからでもよい。
 */
final class GlImage {
    final int id, w, h, levels;
    final TextureFormat format;
    /** 書き換えない画像か・ほかの装置と分け合えるか（画像と描画先）。 */
    final boolean fixed, sharable;
    /** 画像の中身を送り終えた印（描画先は 0）。ほかの文脈は、最初に読む前に GPU の側で待つ。 */
    private final long filled;
    private int users = 1;

    private GlImage(int id, TextureDesc desc, boolean fixed, long filled) {
        this.id = id;
        this.w = desc.width();
        this.h = desc.height();
        this.levels = desc.mipLevels();
        this.format = desc.format();
        this.fixed = fixed;
        this.sharable = fixed || desc.renderTarget();
        this.filled = filled;
    }

    /** 今の文脈で、中身の無いテクスチャを作る（1 画素 1 サンプルの色。結び付けは元へ戻す: フレームの外でも呼ぶ）。 */
    static GlImage create(GlApi gl, TextureDesc desc) {
        TextureFormat format = desc.format();
        int internal = internalFormat(format);
        int prev = gl.glGetInteger(GL_TEXTURE_BINDING_2D);
        int source = gl.glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING); // 中身なしで作るのに、ホストが結んだバッファの中身を読ませない（BX-398）
        OwnedResources made = new OwnedResources();
        try {
            int id = GlNames.texture(gl, made);
            try {
                if (source != 0) gl.glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
                gl.glBindTexture(GL_TEXTURE_2D, id);
                int levels = desc.mipLevels();
                for (int k = 0; k < levels; k++) {
                    gl.glTexImage2D(GL_TEXTURE_2D, k, internal, Math.max(1, desc.width() >> k), Math.max(1, desc.height() >> k), 0, pixelFormat(format),
                            format == TextureFormat.RGBA16F ? GL_HALF_FLOAT : GL_UNSIGNED_BYTE, (ByteBuffer) null);
                }
                boolean linear = desc.filter() == FilterMode.LINEAR;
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
            return new GlImage(id, desc, false, 0L);
        } catch (RuntimeException | Error e) {
            made.closeAfter(e);
            throw e;
        }
    }

    static int internalFormat(TextureFormat format) {
        return switch (format) {
            case RGBA8 -> GL_RGBA8;
            case RGBA8_SRGB -> GL_SRGB8_ALPHA8;
            case R8 -> GL_R8;
            case RGBA16F -> GL_RGBA16F;
            default -> throw new UnsupportedOperationException(format.name());
        };
    }

    /** 内容の画素の形（{@code R8} は赤、他は RGBA）。 */
    static int pixelFormat(TextureFormat format) {
        return format == TextureFormat.R8 ? GL_RED : GL_RGBA;
    }

    /** 今の文脈で作り、中身 {@code pixels} を送る（直接のバッファ。フレームの間だけ: 結び付けはフレームの終わりが戻す）。 */
    static GlImage create(GlApi gl, TextureDesc desc, ByteBuffer pixels) {
        OwnedResources made = new OwnedResources();
        try {
            int id = GlNames.texture(gl, made);
            gl.glBindTexture(GL_TEXTURE_2D, id);
            gl.glTexImage2D(GL_TEXTURE_2D, 0, desc.format() == TextureFormat.RGBA8_SRGB ? GL_SRGB8_ALPHA8 : GL_RGBA8, desc.width(), desc.height(), 0,
                    GL_RGBA, GL_UNSIGNED_BYTE, pixels);
            int filter = desc.filter() == FilterMode.LINEAR ? GL_LINEAR : GL_NEAREST;
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            long filled = gl.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            if (filled == 0L) {
                gl.glFinish(); // 印を置けなければ、その場で送り終える
            } else {
                made.own(() -> gl.glDeleteSync(filled));
                gl.glFlush(); // ほかの文脈が待てるように、印を送り出す
            }
            return new GlImage(id, desc, true, filled);
        } catch (RuntimeException | Error e) {
            made.closeAfter(e);
            throw e;
        }
    }

    /** 今の文脈（{@code gl}）でも使う: 画像なら送り終えるのを GPU の側で待たせ、使う物を 1 つ増やす。 */
    synchronized void share(GlApi gl) {
        if (users == 0) throw new IllegalStateException("閉じたテクスチャ");
        if (filled != 0L) gl.glWaitSync(filled, 0, GL_TIMEOUT_IGNORED);
        users++;
    }

    /** 使い終えた。最後の 1 つなら、今の文脈（{@code gl}）で消す。 */
    synchronized void release(GlApi gl) {
        if (--users > 0) return;
        OwnedResources gone = new OwnedResources();
        gone.own(() -> gl.glDeleteTextures(id));
        if (filled != 0L) gone.own(() -> gl.glDeleteSync(filled));
        gone.close();
    }
}
