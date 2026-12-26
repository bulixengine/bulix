package io.github.bulixengine.core.paint.gpu;

import io.github.bulixengine.core.paint.port.PanelImage;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.scene3d.Texture3D;
import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 3D の材質のベースカラー画像 → GPU テクスチャ（{@link Scene3DRenderer} の部品）。画像は不変なので初めて描くときに 1 回だけ上げる。板の絵
 * （{@link PanelImage}）は窓ごとに解像度が違うので窓と板の組ごとに持ち、変わった範囲を上げる。
 */
final class SceneImages implements AutoCloseable {
    /** 使われなくなった画像のテクスチャを手放すまでのフレーム数（捨てた画像はすぐ手放す。{@link #keepOnly}）。 */
    static final long IDLE_FRAMES = 300;

    private static final class Entry {
        final GpuTexture texture;
        long lastUsedFrame;
        /** 板の絵なら、上げた絵とその番号。 */
        PanelImage art;
        long version;

        Entry(GpuTexture texture) { this.texture = texture; }

        long bytes() { return 4L * texture.width() * texture.height(); }
    }

    /** 窓 {@code viewport} が映す、文書の節 {@code number} の板。 */
    private record PanelKey(long viewport, int number) { }

    private final OwnedTextures textures;
    private final Map<Texture3D, Entry> images = new IdentityHashMap<>();
    private final Map<PanelKey, Entry> panels = new HashMap<>();
    /** 画像の無い材質が読む 1×1 の白（サンプラーは常に何かを指す必要がある）。 */
    private GpuTexture white;
    private long frame;
    /** 今持っている画像と板の絵のバイト（勘定用）。 */
    private long bytes;
    private ByteBuffer panelBytes = ByteBuffer.allocateDirect(0);
    /** 大きさの変わった板のテクスチャ。同じフレームの先の窓の描画がまだ参照するので、次のフレームまで閉じない。 */
    private final List<GpuTexture> retired = new ArrayList<>(0);

    SceneImages(GpuDevice device) {
        this.textures = new OwnedTextures(device);
    }

    /** 新しいフレーム: 前のフレームで手放したものと、しばらく使われていない画像を閉じる（描画の終わった古いフレームの分だけ）。 */
    void nextFrame() {
        frame++;
        if (!retired.isEmpty()) GpuOwnership.releaseIf(retired, t -> true, t -> t, textures::release);
        if (!images.isEmpty()) GpuOwnership.releaseIf(images.values(), this::idle, this::dropped, textures::release);
        if (!panels.isEmpty()) GpuOwnership.releaseIf(panels.values(), this::idle, this::dropped, textures::release);
    }

    /** これから描くフレームに無い窓の、板の絵を手放す。捨てた画像（{@link Texture3D#isDisposed}）は、映す写しがもう使わなければ手放す。 */
    void keepOnly(Scene3DSnapshots shown) {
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
    GpuTexture texture(Texture3D image, long viewport) {
        if (image == null) return white;
        Entry e = image.panel() == null ? images.get(image) : panels.get(new PanelKey(viewport, image.panel().number()));
        e.lastUsedFrame = frame;
        return e.texture;
    }

    GpuTexture white() { return white; }

    void ensureWhite(GpuFrame to) {
        if (white != null) return;
        ByteBuffer one = ByteBuffer.allocateDirect(4);
        one.putInt(0, -1);
        white = textures.create(TextureDesc.rgba8(1, 1, false), t -> to.upload(t, 0, 0, 1, 1, one));
    }

    /** 画像がまだ GPU に無ければ上げる（先頭の行が上・端は張り付き。sRGB の形式なので、読むと線形になってから補間される）。 */
    void ensureImage(GpuFrame to, Texture3D img) {
        Entry e = images.get(img);
        if (e == null) {
            int w = img.width(), h = img.height();
            ByteBuffer data = ByteBuffer.allocateDirect(w * h * 4);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = img.argb(x, y);
                    data.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
                }
            }
            data.flip();
            e = new Entry(textures.create(new TextureDesc(w, h, TextureFormat.RGBA8_SRGB, false, 1,
                    img.isNearest() ? FilterMode.NEAREST : FilterMode.LINEAR), t -> to.upload(t, 0, 0, w, h, data)));
            images.put(img, e);
            bytes += e.bytes();
        }
        e.lastUsedFrame = frame;
    }

    /** 窓 {@code viewport} の板 {@code number} の絵が前に上げたものと違えば上げる（続きの番号なら変わった範囲だけ）。 */
    void ensurePanel(GpuFrame to, long viewport, int number, PanelImage art) {
        PanelKey key = new PanelKey(viewport, number);
        Entry e = panels.get(key);
        Pixmap pm = art.pixels();
        boolean same = e != null && e.art == art;
        if (!same || e.version != art.version()) {
            boolean part = same && e.version == art.version() - 1;
            int x0 = part ? art.x0() : 0, y0 = part ? art.y0() : 0, x1 = part ? art.x1() : pm.width(), y1 = part ? art.y1() : pm.height();
            if (e == null || e.texture.width() != pm.width() || e.texture.height() != pm.height()) {
                Entry next = new Entry(textures.create(new TextureDesc(pm.width(), pm.height(), TextureFormat.RGBA8_SRGB, false, 1, FilterMode.LINEAR)));
                if (e != null) retired.add(dropped(e));
                panels.put(key, e = next);
                bytes += e.bytes();
            }
            if (x1 > x0 && y1 > y0) to.upload(e.texture, x0, y0, x1 - x0, y1 - y0, encode(pm, x0, y0, x1, y1));
            e.art = art;
            e.version = art.version();
        }
        e.lastUsedFrame = frame;
    }

    /** 事前乗算の画素の範囲を、sRGB のテクスチャの並びへ（作業用のバッファを使い回す）。 */
    private ByteBuffer encode(Pixmap pm, int x0, int y0, int x1, int y1) {
        int need = (x1 - x0) * (y1 - y0) * 4;
        if (panelBytes.capacity() < need) panelBytes = ByteBuffer.allocateDirect(need).order(ByteOrder.BIG_ENDIAN);
        panelBytes.clear();
        int[] px = pm.pixels();
        for (int y = y0; y < y1; y++) {
            for (int x = x0, i = y * pm.width() + x0; x < x1; x++, i++) panelBytes.putInt(Integer.rotateLeft(Texture3D.linearPremultiplied(px[i]), 8));
        }
        return panelBytes.flip();
    }

    /** 今持っている材質の画像と板の絵のバイト。 */
    long bytes() { return bytes; }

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
