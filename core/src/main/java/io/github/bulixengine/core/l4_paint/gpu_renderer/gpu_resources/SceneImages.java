package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.core.l4_paint.renderer_ports.PanelImage;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.TexelGrid;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.core.l1_base.scene3d.material.TextureSlot;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.WorkingColor;
import io.github.bulixengine.spi.gpu.description.FilterMode;
import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 3D の材質の画像 → GPU テクスチャ（{@code Scene3DRenderer} の部品）。読むと計算の値（{@link WorkingColor}）になる形式で持ち、世界が選ぶ値が替わったら
 * 作り直す。画像は持ち場（{@link TextureSlot}）ごとに 1 枚で、初めて描く
 * ときに上げ、中身の版が替わったら替わった升目だけを上げる。板の絵（{@link PanelImage}）は窓ごとに解像度が違うので窓と板の組ごとに持ち、変わった範囲を
 * 上げる。
 */
public final class SceneImages implements AutoCloseable {
    /** 使われなくなった画像のテクスチャを手放すまでのフレーム数（捨てた画像はすぐ手放す。{@link #keepOnly}）。 */
    public static final long IDLE_FRAMES = 300;
    /** 画像を送る 1 回の画素の数の上限。 */
    private static final int BAND_PIXELS = 1 << 18;

    private static final class Entry {
        final GpuTexture texture;
        long lastUsedFrame;
        /** 画像なら、上げた版。 */
        Texture3D image;
        /** 板の絵なら、上げた絵とその番号。 */
        PanelImage art;
        long version;

        Entry(GpuTexture texture) { this.texture = texture; }

        long bytes() {
            long sum = 0;
            for (int k = 0; k < texture.mipLevels(); k++) sum += 4L * Math.max(1, texture.width() >> k) * Math.max(1, texture.height() >> k);
            return sum;
        }
    }

    /** 窓 {@code viewport} が映す、文書の節 {@code number} の板。 */
    private record PanelKey(long viewport, int number) { }

    private final OwnedTextures textures;
    private final Map<TextureSlot, Entry> images = new IdentityHashMap<>();
    private final Map<PanelKey, Entry> panels = new HashMap<>();
    /** 画像の無い材質が読む 1×1 の白（サンプラーは常に何かを指す必要がある）。 */
    private GpuTexture white;
    private long frame;
    /** 今持っている画像と板の絵のバイト（勘定用）。 */
    private long bytes;
    /** 送る画素を並べる作業用のバッファ。 */
    private ByteBuffer scratch = ByteBuffer.allocateDirect(0);
    /** 大きさか形式の変わったテクスチャ。同じフレームの先の窓の描画がまだ参照するので、次のフレームまで閉じない。 */
    private final List<GpuTexture> retired = new ArrayList<>(0);

    public SceneImages(GpuDevice device) {
        this.textures = new OwnedTextures(device);
    }

    /** 新しいフレーム: 前のフレームで手放したものと、しばらく使われていない画像を閉じる（描画の終わった古いフレームの分だけ）。 */
    public void nextFrame() {
        frame++;
        if (!retired.isEmpty()) GpuOwnership.releaseIf(retired, t -> true, t -> t, textures::release);
        if (!images.isEmpty()) GpuOwnership.releaseIf(images.values(), this::idle, this::dropped, textures::release);
        if (!panels.isEmpty()) GpuOwnership.releaseIf(panels.values(), this::idle, this::dropped, textures::release);
    }

    /** これから描くフレームに無い窓の、板の絵を手放す。捨てた画像（{@link TextureSlot#isDisposed}）は、映す写しがもう使わなければ手放す。 */
    public void keepOnly(Scene3DSnapshots shown) {
        if (!images.isEmpty()) {
            GpuOwnership.releaseIf(images.entrySet(), e -> e.getKey().isDisposed() && !shown.uses(e.getKey()), e -> dropped(e.getValue()), textures::release);
        }
        if (panels.isEmpty()) return;
        GpuOwnership.releaseIf(panels.entrySet(), e -> shown.get(e.getKey().viewport) == null, e -> dropped(e.getValue()), textures::release);
    }

    private boolean idle(Entry e) { return frame - e.lastUsedFrame > IDLE_FRAMES; }

    /** 表から外す項目の勘定を引き、閉じるテクスチャを返す。 */
    private GpuTexture dropped(Entry e) {
        bytes -= e.bytes();
        return e.texture;
    }

    /** 窓 {@code viewport} が使う、上げてある画像（null なら白）のテクスチャ。 */
    public GpuTexture texture(Texture3D image, long viewport) {
        if (image == null) return white;
        Entry e = image.panel() == null ? images.get(image.slot()) : panels.get(new PanelKey(viewport, image.panel().number()));
        e.lastUsedFrame = frame;
        return e.texture;
    }

    public GpuTexture white() { return white; }

    public void ensureWhite(GpuFrame to) {
        if (white != null) return;
        ByteBuffer one = ByteBuffer.allocateDirect(4);
        one.putInt(0, -1);
        white = textures.create(TextureDesc.rgba8(1, 1, false), t -> to.upload(t, 0, 0, 1, 1, one));
    }

    /** 読むと {@code in} の値になる（補間もその値でする）形式。中身のバイトは同じ。 */
    private static TextureFormat format(WorkingColor in) { return in == WorkingColor.DISPLAY ? TextureFormat.RGBA8 : TextureFormat.RGBA8_SRGB; }

    /** 画像がまだ GPU に無い・形式が違うなら全て、前に上げた版と違えば替わった升目を上げる（先頭の行が上・端は張り付き）。 */
    public void ensureImage(GpuFrame to, Texture3D img, WorkingColor in) {
        Entry e = images.get(img.slot());
        if (e != null && e.texture.format() != format(in)) {
            retired.add(dropped(images.remove(img.slot())));
            e = null;
        }
        if (e == null) {
            e = new Entry(textures.create(new TextureDesc(img.width(), img.height(), format(in), false, 1,
                    img.isNearest() ? FilterMode.NEAREST : FilterMode.LINEAR, img.levels()), t -> {
                for (int k = 0; k < img.levels(); k++) send(to, t, k, img.level(k), 0, 0, img.level(k).width(), img.level(k).height());
            }));
            images.put(img.slot(), e);
            bytes += e.bytes();
        } else if (e.image != img) {
            for (int k = 0; k < img.levels(); k++) sendChanged(to, e.texture, k, e.image.level(k), img.level(k));
        }
        e.image = img;
        e.lastUsedFrame = frame;
    }

    /** {@code before} から替わった升目を送る: 升目の行ごとに替わった所を囲む範囲を取り、同じ範囲の続く行は 1 回にまとめる。 */
    private void sendChanged(GpuFrame to, GpuTexture dst, int level, TexelGrid before, TexelGrid now) {
        if (now == before) return;
        int size = TexelGrid.tileSize(), top = 0, left = 0, right = 0;
        for (int ty = 0, rows = now.tilesY(); ty <= rows; ty++) {
            int from = 0, end = 0;
            for (int tx = 0; ty < rows && tx < now.tilesX(); tx++) {
                if (now.sameTile(before, tx, ty)) continue;
                if (end == 0) from = tx;
                end = tx + 1;
            }
            if (from == left && end == right) continue;
            if (right > left) send(to, dst, level, now, left * size, top * size, Math.min(right * size, now.width()), Math.min(ty * size, now.height()));
            top = ty;
            left = from;
            right = end;
        }
    }

    /** {@code from} の範囲を送る（作業用のバッファを大きくしたままにしないよう、帯に分ける）。 */
    private void send(GpuFrame to, GpuTexture dst, int level, TexelGrid from, int x0, int y0, int x1, int y1) {
        for (int top = y0, band = Math.max(1, BAND_PIXELS / (x1 - x0)); top < y1; top += band) {
            int end = Math.min(y1, top + band);
            ByteBuffer out = scratch((x1 - x0) * (end - top) * 4);
            for (int y = top; y < end; y++) for (int x = x0; x < x1; x++) out.putInt(Integer.rotateLeft(from.argb(x, y), 8));
            to.upload(dst, level, x0, top, x1 - x0, end - top, out.flip());
        }
    }

    private ByteBuffer scratch(int bytes) {
        if (scratch.capacity() < bytes) scratch = ByteBuffer.allocateDirect(bytes).order(ByteOrder.BIG_ENDIAN);
        return scratch.clear();
    }

    /** 窓 {@code viewport} の板 {@code number} の絵が前に上げたものと違えば上げる（続きの番号なら変わった範囲だけ）。 */
    public void ensurePanel(GpuFrame to, long viewport, int number, PanelImage art, WorkingColor in) {
        PanelKey key = new PanelKey(viewport, number);
        Entry e = panels.get(key);
        Pixmap pm = art.pixels();
        boolean fits = e != null && e.texture.width() == pm.width() && e.texture.height() == pm.height() && e.texture.format() == format(in);
        boolean same = fits && e.art == art;
        if (!same || e.version != art.version()) {
            boolean part = same && e.version == art.version() - 1;
            int x0 = part ? art.x0() : 0, y0 = part ? art.y0() : 0, x1 = part ? art.x1() : pm.width(), y1 = part ? art.y1() : pm.height();
            if (!fits) {
                Entry next = new Entry(textures.create(new TextureDesc(pm.width(), pm.height(), format(in), false, 1, FilterMode.LINEAR)));
                if (e != null) retired.add(dropped(e));
                panels.put(key, e = next);
                bytes += e.bytes();
            }
            if (x1 > x0 && y1 > y0) to.upload(e.texture, x0, y0, x1 - x0, y1 - y0, encode(pm, x0, y0, x1, y1, in));
            e.art = art;
            e.version = art.version();
        }
        e.lastUsedFrame = frame;
    }

    /** 事前乗算の画素の範囲を、テクスチャの並びへ。 */
    private ByteBuffer encode(Pixmap pm, int x0, int y0, int x1, int y1, WorkingColor in) {
        ByteBuffer out = scratch((x1 - x0) * (y1 - y0) * 4);
        int[] px = pm.pixels();
        for (int y = y0; y < y1; y++) {
            for (int x = x0, i = y * pm.width() + x0; x < x1; x++, i++) out.putInt(Integer.rotateLeft(Texture3D.premultipliedTexel(px[i], in), 8));
        }
        return out.flip();
    }

    /** 今持っている材質の画像と板の絵のバイト。 */
    public long bytes() { return bytes; }

    @Override
    public void close() {
        images.clear();
        panels.clear();
        retired.clear();
        bytes = 0;
        white = null;
        textures.close();
    }
}
