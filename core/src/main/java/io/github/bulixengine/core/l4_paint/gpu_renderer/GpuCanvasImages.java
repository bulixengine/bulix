package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.core.l1_base.raster.ImageContent;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuImages;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuLayerPool;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuOwnership;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.OwnedTextures;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 画布（{@link GpuCanvas}）が貼る画像のテクスチャ（BX-396 で画布から切り出した）。名前のある画素（{@link Pixmap#content}。復号した画像・ホストの画像）は
 * エンジンの置き場（{@link GpuImages}）の 1 枚を開いて読み、書き換わる画素（動画・GIF の今の枚・ホストが描く面）はこの描画器だけのテクスチャを持つ。
 *
 * <p>手放すのはフレームの頭だけで、溜めた図形が貼る画像を途中で閉じない。使うビューが無くなった中身はすぐ、今描いていない中身は置き場が上限を
 * 超えたら古い順に、自分だけのテクスチャは {@link #OWN_KEEP_BYTES} を超えた分とずっと描いていない分を手放す。描画スレッドだけが触る。</p>
 */
final class GpuCanvasImages {
    /** 今は描いていない、この描画器だけのテクスチャを持っておくバイトの上限。 */
    static final long OWN_KEEP_BYTES = 32L << 20;
    /** この描画器だけのテクスチャを手放し、画像の一部を描いていないと数えるまでの、貼っていないフレーム数。 */
    static final int OWN_IDLE_FRAMES = 120;

    /** 画素 1 つ分（鍵は中身の名前か、名前の無い画素の面そのもの）。 */
    static final class Entry {
        final Object key;
        final GpuTexture texture;
        /** 送った画素の版（{@link Pixmap#version}）。 */
        int version;
        /** 送った画素の全てが不透明か。 */
        boolean opaque;
        long lastUse;

        Entry(Object key, GpuTexture texture, int version, boolean opaque) {
            this.key = key;
            this.texture = texture;
            this.version = version;
            this.opaque = opaque;
        }

        long bytes() { return 4L * texture.width() * texture.height(); }

        /** 名前のある中身（この描画器だけのテクスチャなら null）。 */
        ImageContent content() { return key instanceof ImageContent c ? c : null; }
    }

    private final GpuRenderBackend gpu;
    /** この描画器だけのテクスチャの持ち主。 */
    private final OwnedTextures own;
    /** 名前のある中身の置き場（{@code GpuShared#images}）。 */
    private final GpuImages shared;
    private final Map<Object, Entry> images = new HashMap<>();
    private long ownBytes;
    private long frame;
    /** 最後に並べた画素（{@link #rgba}）の全てが不透明か。 */
    private boolean opaque;

    GpuCanvasImages(GpuRenderBackend gpu) {
        this.gpu = gpu;
        this.own = new OwnedTextures(gpu.device);
        this.shared = gpu.shared.images();
    }

    /** この描画器だけのテクスチャのバイト（分け合う分は置き場が 1 度だけ数える）。 */
    long ownBytes() { return ownBytes + (gpu.shared.own() ? shared.bytes() : 0L); }

    /** フレームの頭: もう要らないテクスチャを手放す。 */
    void beginFrame() {
        frame++;
        if (images.isEmpty()) return;
        release(e -> e.content() != null ? e.content().released() : frame - e.lastUse > OWN_IDLE_FRAMES);
        if (ownBytes > OWN_KEEP_BYTES) releaseOldest(false);
        if (shared.over()) releaseOldest(true);
    }

    /** 低メモリの知らせ: 今描いていないテクスチャを全て手放す。 */
    void trim() {
        release(this::idle);
    }

    /**
     * 今は描いていないか。分け合う中身は、範囲だけの描き直しで塗らなかった画像も描いていると数える（{@link ImageContent#shown}）。画像の一部
     * （9-slice の区画）は、元の画像が描かれていても、ずっと貼っていなければ描いていないと数える。
     */
    private boolean idle(Entry e) {
        ImageContent c = e.content();
        if (c == null) return frame - e.lastUse > GpuLayerPool.IDLE_ROUNDS;
        return !c.shown() || c.isPart() && frame - e.lastUse > OWN_IDLE_FRAMES;
    }

    private void release(Predicate<Entry> stale) {
        GpuOwnership.releaseIf(images.values(), stale, e -> e, this::close);
    }

    /** 今描いていない分け合う中身（{@code named}）か自分だけのテクスチャを、描いたのが古い順に、上限に収まるまで手放す。 */
    private void releaseOldest(boolean named) {
        record Idle(Entry entry, long drawn) {}
        List<Idle> idle = new ArrayList<>();
        for (Entry e : images.values()) {
            if ((e.content() != null) == named && idle(e)) idle.add(new Idle(e, named ? e.content().drawn() : e.lastUse));
        }
        idle.sort(Comparator.comparingLong(Idle::drawn));
        for (Idle i : idle) {
            if (named ? !shared.over() : ownBytes <= OWN_KEEP_BYTES) break;
            images.remove(i.entry().key);
            close(i.entry());
        }
    }

    private void close(Entry e) {
        if (e.content() != null) {
            shared.close(gpu.device, e.content(), e.texture);
            return;
        }
        ownBytes -= e.bytes();
        own.release(e.texture);
    }

    /** 分け合う中身を、閉じずに手放す（{@link GpuImages#forget}）。 */
    void forget() {
        for (Entry e : images.values()) if (e.content() != null) shared.forget(gpu.device, e.content(), e.texture);
        images.clear();
    }

    /** 全て手放す（フレームを描き終えられなかった・閉じる）。1 つの失敗で残りを止めない。 */
    void releaseAll() {
        OwnedResources gone = new OwnedResources();
        for (Entry e : images.values()) if (e.content() != null) gone.own(() -> shared.close(gpu.device, e.content(), e.texture));
        gone.own(own::releaseAll);
        images.clear();
        ownBytes = 0;
        gone.close();
    }

    /** 画素 {@code image} のテクスチャと、不透明か（まだ無い・書き換わったなら送る。前の画素を貼る図形が溜まっていれば、先に吐く）。次に呼ぶまで有効。 */
    Entry of(Pixmap image) {
        ImageContent content = image.content();
        Entry e = images.get(content != null ? content : image);
        if (e == null) {
            gpu.endPass();
            TextureDesc desc = TextureDesc.rgba8Linear(image.width(), image.height(), false);
            if (content != null) {
                GpuImages.Opened opened = shared.open(gpu.device, content, desc, () -> {
                    ByteBuffer rgba = rgba(image);
                    return new GpuImages.Pixels(rgba, opaque);
                });
                e = new Entry(content, opened.texture(), 0, opened.opaque());
            } else {
                GpuTexture made = own.create(desc, t -> upload(t, image));
                e = new Entry(image, made, image.version(), opaque);
                ownBytes += e.bytes();
            }
            images.put(e.key, e);
        } else if (e.version != image.version()) {
            if (gpu.rects.uses(e.texture)) gpu.flushAll(); // 溜めた図形が前の画素を貼る
            gpu.endPass();
            upload(e.texture, image);
            e.version = image.version();
            e.opaque = opaque;
        }
        e.lastUse = frame;
        return e;
    }

    private void upload(GpuTexture to, Pixmap pm) {
        gpu.activeFrame.upload(to, 0, 0, pm.width(), pm.height(), rgba(pm));
    }

    /** 事前乗算の ARGB の画素を RGBA8 の並びへ（描画器の作業用のバッファを使い回す）。通りがけに、全て不透明かを {@link #opaque} に残す。 */
    private ByteBuffer rgba(Pixmap pm) {
        int[] src = pm.pixels();
        int bytes = pm.width() * pm.height() * 4;
        ByteBuffer buf = gpu.pixels.upload(bytes);
        IntBuffer ib = buf.asIntBuffer();
        int all = -1;
        for (int p : src) {
            all &= p;
            ib.put(Integer.rotateLeft(p, 8));
        }
        opaque = all >>> 24 == 0xFF;
        return buf.limit(bytes).position(0);
    }
}
