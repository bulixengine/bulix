package io.github.bulixengine.core.l4_paint.image_resources;

import io.github.bulixengine.core.l1_base.raster.image_decoding.DecodedBitmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l1_base.raster.image_decoding.GifAnimation;
import io.github.bulixengine.core.l1_base.raster.ImageContent;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jetbrains.annotations.Nullable;

/**
 * 画像の中身 1 つ（BX-396。計画書 §2.3）: 描ける形の画素を 1 つだけ持ち、同じ中身を使うビューが分け合う。持ち主は {@link ImageStore}。
 *
 * <p>鍵は、ファイルの中身なら長さと SHA-256 と復号器、ホストの復号済みの画素なら配列の参照と幅（{@code SurfaceImage} の約束: 中身を変えたら
 * 新しい配列で渡す）。{@code src} は鍵にしない（同じ中身を別の名前で引いても 1 つ、同じ名前の中身が変われば別の物）。画素を手放しても、この実体は
 * 使うビューがある間は残り、復号し直した画素の名前（{@link Pixmap#content}）も同じなので、GPU へは送り直さない。</p>
 */
final class SharedImage implements ImageContent {

    /**
     * 復号した結果。
     *
     * @param image 事前乗算の画素と、ファイルの向き（EXIF）
     * @param gif   GIF なら全フレーム（GIF でない・読めなければ null）
     */
    record Decoded(ImageProvider.Image image, @Nullable GifAnimation gif) {
        long bytes() {
            return image.pixmap().bytes() + (gif == null ? 0 : gif.bytes());
        }
    }

    /** 画素を作る仕事（読めない中身なら null）。 */
    interface Decoding {
        @Nullable
        Decoded run(SharedImage of) throws IOException;
    }

    /**
     * ファイルの中身の鍵: SHA-256 の 4 語と、要約値だけに頼らないための実際の長さ、復号器。
     *
     * <p>将来の鍵（機能の候補「画像を表示の大きさで復号する」）: 表示の大きさへ縮めながら復号するなら、同じ中身でも画素が違うので、復号した大きさを足す（中身 {@link ImageContent} で引く GPU の
     * テクスチャにも同じ区別が要る）。</p>
     */
    private record FileKey(long a, long b, long c, long d, int length, ImageDecoder decoder) {}

    /**
     * ホストの画素の鍵。配列は参照の同一性で比べる（{@link HostArray}）。高さは、配列の長さが必ず幅 × 高さなので（{@code SurfaceImage} が照合する）
     * 持たない（BX-399E）。
     */
    private record PixelsKey(HostArray argb, int width) {}

    /**
     * ホストの配列の参照。写し終えた配列をエンジンは読まないので、弱く持つ: ホストが使い終えて手放した配列を、エンジンが覚え続けない（BX-404）。回収された
     * 配列の参照は、自分とだけ等しい。
     */
    static final class HostArray {
        private final WeakReference<Object> array;
        private final int hash;

        HostArray(Object array) {
            this.array = new WeakReference<>(array);
            this.hash = System.identityHashCode(array);
        }

        /** {@code o} がこの配列そのものか。 */
        boolean is(Object o) {
            return array.refersTo(o);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            Object mine = o instanceof HostArray ? array.get() : null;
            return mine != null && ((HostArray) o).is(mine);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    final Object key;
    /** 使っているもの（{@link ImageStore} の同期の中で書く）。 */
    final List<ImageStore.User> users = new CopyOnWriteArrayList<>();
    /** 今持っている画素（まだ・手放した・読めないなら null）。 */
    @Nullable
    volatile Decoded decoded;
    /** 引き直せない（取得した）ファイルの中身。画素を手放した後に復号し直すために持つ。 */
    @Nullable
    volatile byte[] encoded;
    /** {@link ImageStore} が数えたバイト（その同期の中で読み書きする）。 */
    long counted;

    SharedImage(Object key) {
        this.key = key;
    }

    @Override
    public boolean shown() {
        for (ImageStore.User u : users) if (u.shown()) return true;
        return false;
    }

    @Override
    public long drawn() {
        long last = 0;
        for (ImageStore.User u : users) last = Math.max(last, u.drawn());
        return last;
    }

    @Override
    public boolean released() {
        return users.isEmpty();
    }

    /** ファイルの中身 {@code data} の鍵。 */
    static Object key(byte[] data, ImageDecoder decoder) {
        try {
            ByteBuffer h = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(data));
            return new FileKey(h.getLong(), h.getLong(), h.getLong(), h.getLong(), data.length, decoder);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // 全ての Java の実装が持つ（MessageDigest の仕様）
        }
    }

    /** ホストの復号済みの画素（幅 {@code width}）の鍵。 */
    static Object key(int[] argb, int width) {
        return new PixelsKey(new HostArray(argb), width);
    }

    /**
     * 中身 {@code c}（null 可）が、もう {@code argb}（非事前乗算）と同じ画素を持つか。引くたびに新しい配列を作るホストで、同じ絵を写し直しては
     * 描き直し続けることが無いようにする。
     */
    static boolean shows(@Nullable SharedImage c, int[] argb, int width, int height) {
        Decoded d = c == null ? null : c.decoded;
        if (d == null) return false;
        Pixmap pm = d.image().pixmap();
        if (pm.width() != width || pm.height() != height) return false;
        int[] px = pm.pixels();
        for (int i = 0; i < px.length; i++) if (px[i] != Pixmap.premultiply(argb[i])) return false;
        return true;
    }

    /** ファイルの中身を復号する。向き（EXIF）を持つ画像は、向きを直した画素もここで作っておく（描画のスレッドで直さない）。 */
    @Nullable
    Decoded decode(byte[] data, ImageDecoder decoder) throws IOException {
        GifAnimation gif = GifAnimation.looksLikeGif(data) ? GifAnimation.decode(data, decoder) : null;
        DecodedBitmap bmp = decoder.decode(data);
        if (bmp == null) return null;
        int orientation = ExifOrientation.of(data);
        Pixmap pixels = Pixmap.fromStraightArgb(bmp.width(), bmp.height(), bmp.argb()).named(this);
        ExifOrientation.upright(pixels, orientation);
        return new Decoded(new ImageProvider.Image(pixels, bmp.width(), bmp.height(), orientation), gif);
    }

    /** ホストの復号済みの画素（非事前乗算）を、描ける形（事前乗算）に写す。 */
    Decoded premultiply(int[] argb, int width, int height) {
        return new Decoded(new ImageProvider.Image(Pixmap.fromStraightArgb(width, height, argb).named(this), width, height), null);
    }
}
