package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import java.nio.ByteBuffer;

/**
 * 中身の決まった GL のテクスチャ 1 枚（M9-7）。文脈を分け合う装置が、それぞれの {@link GlTexture} で一緒に読む。使う物を数え、最後の 1 つを閉じた
 * 装置が、自分の文脈で消す（作った装置は先に閉じていてよい）。数の読み書きはどのスレッドからでもよい。
 */
final class GlImage {
    final int id, w, h;
    final TextureFormat format;
    /** 中身を送り終えた印。ほかの文脈は、最初に読む前に GPU の側で待つ。 */
    private final long filled;
    private int users = 1;

    private GlImage(int id, int w, int h, TextureFormat format, long filled) {
        this.id = id;
        this.w = w;
        this.h = h;
        this.format = format;
        this.filled = filled;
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
            return new GlImage(id, desc.width(), desc.height(), desc.format(), filled);
        } catch (RuntimeException | Error e) {
            made.closeAfter(e);
            throw e;
        }
    }

    /** 今の文脈（{@code gl}）でも読む: 送り終えるのを GPU の側で待たせ、使う物を 1 つ増やす。 */
    synchronized void share(GlApi gl) {
        if (users == 0) throw new IllegalStateException("閉じた画像");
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
