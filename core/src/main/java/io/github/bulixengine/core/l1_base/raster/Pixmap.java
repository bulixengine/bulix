package io.github.bulixengine.core.l1_base.raster;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;

/**
 * 事前乗算済みアルファの ARGB ピクセル面（Canvas 2D のビットマップ）。
 * 1 画素は {@code 0xAARRGGBB}（R・G・B はアルファを掛けた値）。
 */
public final class Pixmap {

    /** 1 辺の上限。これを超える確保は拒む（メモリの暴走を防ぐ）。 */
    public static final int MAX_DIMENSION = 8192;

    /** 画素の数の上限（{@code 8192 × 8192}）。 */
    public static final long MAX_PIXELS = 64L * 1024 * 1024;

    /** この大きさの面を作れるか（復号の前に、ヘッダの寸法で確かめるのに使う）。 */
    public static boolean fits(int width, int height) {
        return width >= 0 && height >= 0 && width <= MAX_DIMENSION && height <= MAX_DIMENSION && (long) width * height <= MAX_PIXELS;
    }

    private final int width;
    private final int height;
    private final int[] pixels;
    /** 中身の名前（{@link #content}。書き換わりうる面は null）。 */
    @Nullable
    private final ImageContent content;
    /** この面から作った面（{@link #derived}。作るまで null。この面の同期の中で読み書きする）。 */
    @Nullable
    private Map<Object, Pixmap> derived;
    /** {@link #derived} に持つ数の上限（動く {@code border-image-slice} は毎フレーム違う範囲を切り出す。いっぱいになれば空にする）。 */
    private static final int MAX_DERIVED = 128;

    public Pixmap(int width, int height) {
        this(width, height, null, null);
    }

    private Pixmap(int width, int height, int[] pixels, @Nullable ImageContent content) {
        if (!fits(width, height)) {
            throw new IllegalArgumentException("Bad pixmap size " + width + "x" + height);
        }
        this.width = width;
        this.height = height;
        this.pixels = pixels != null ? pixels : new int[width * height];
        this.content = content;
    }

    /**
     * 同じ画素を、名前 {@code content} の書き換えない面として見る面（画素は写さない。BX-396）。名前が等しい面は画素も等しい約束なので、GPU の
     * テクスチャをビューの間で分け合う鍵になる（復号し直して別の面になっても、名前が同じなら送り直さない）。以後この画素を書き換えない。
     */
    public Pixmap named(ImageContent content) {
        return new Pixmap(width, height, pixels, java.util.Objects.requireNonNull(content, "content"));
    }

    /** 書き換えない中身の名前（{@link #named}）。書き換わりうる面（キャンバス・動画・ホストが描く面）は null。 */
    @Nullable
    public ImageContent content() {
        return content;
    }

    /** 元の中身 {@code of} から {@code part} で作った面の名前。 */
    private record Derived(ImageContent of, Object part) implements ImageContent {
        @Override public boolean shown() { return of.shown(); }
        @Override public long drawn() { return of.drawn(); }
        @Override public boolean released() { return of.released(); }
        @Override public boolean isPart() { return true; }
    }

    /**
     * この面から {@code make} で作る面（切り出し・向きの直し。{@code part} が作り方の名前）。1 度だけ作ってこの面が持ち、この面と一緒に手放す
     * （BX-396。以前はプロセスに 1 つの表と描画器ごとの表が別々に写しを持った）。元が名前を持てば、作った面も名前を持つ。元を書き換えたら
     * （{@link #markChanged}）作り直す。どのスレッドからでもよい。
     */
    public synchronized Pixmap derived(Object part, UnaryOperator<Pixmap> make) {
        if (derived == null) derived = new HashMap<>(4);
        Pixmap hit = derived.get(part);
        if (hit == null) {
            hit = make.apply(this);
            if (content != null) hit = hit.named(new Derived(content, part));
            if (derived.size() == MAX_DERIVED) derived.clear();
            derived.put(part, hit);
        }
        return hit;
    }

    /** この面と、ここから作った面（{@link #derived}）の画素のバイト。 */
    public synchronized long bytes() {
        long n = 4L * pixels.length;
        if (derived != null) for (Pixmap p : derived.values()) n += p.bytes();
        return n;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** 事前乗算済みの画素の配列（直接書き換えてよい）。 */
    public int[] pixels() {
        return pixels;
    }

    private int version;

    /**
     * 中身を書き換えた回数の目印。画素を直接書き換える側（動画のフレームなど）が {@link #markChanged()} で進める。
     * GPU バックエンドは、この値が変わったときだけテクスチャを上げ直す。
     */
    public int version() {
        return version;
    }

    /** {@link #pixels()} を直接書き換えたことを知らせる（GPU のテクスチャを上げ直させる）。 */
    public void markChanged() {
        version++;
        if (derived != null) dropDerived();
    }

    private synchronized void dropDerived() {
        derived = null;
    }

    public int get(int x, int y) {
        return pixels[y * width + x];
    }

    public void set(int x, int y, int premultipliedArgb) {
        pixels[y * width + x] = premultipliedArgb;
    }

    public void clear() {
        Arrays.fill(pixels, 0);
    }

    public Pixmap copy() {
        Pixmap p = new Pixmap(width, height);
        System.arraycopy(pixels, 0, p.pixels, 0, pixels.length);
        return p;
    }

    /** 事前乗算を外した非乗算の ARGB（範囲外は透明）。 */
    public int getStraight(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) return 0;
        return unpremultiply(pixels[y * width + x]);
    }

    /** 非乗算の ARGB を書き込む（事前乗算して保存する）。 */
    public void setStraight(int x, int y, int argb) {
        pixels[y * width + x] = premultiply(argb);
    }

    /** 非乗算の ARGB 配列（行優先）から作る。 */
    public static Pixmap fromStraightArgb(int width, int height, int[] argb) {
        Pixmap p = new Pixmap(width, height);
        for (int i = 0; i < p.pixels.length; i++) p.pixels[i] = premultiply(argb[i]);
        return p;
    }

    /** 非乗算の ARGB 配列（行優先）へ。 */
    public int[] toStraightArgb() {
        int[] out = new int[pixels.length];
        for (int i = 0; i < out.length; i++) out[i] = unpremultiply(pixels[i]);
        return out;
    }

    public static int premultiply(int argb) {
        int a = argb >>> 24;
        if (a == 255) return argb;
        if (a == 0) return 0;
        int r = div255(((argb >> 16) & 0xFF) * a);
        int g = div255(((argb >> 8) & 0xFF) * a);
        int b = div255((argb & 0xFF) * a);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int unpremultiply(int pm) {
        int a = pm >>> 24;
        if (a == 255 || a == 0) return a == 0 ? 0 : pm;
        int r = Math.min(255, (((pm >> 16) & 0xFF) * 255 + a / 2) / a);
        int g = Math.min(255, (((pm >> 8) & 0xFF) * 255 + a / 2) / a);
        int b = Math.min(255, ((pm & 0xFF) * 255 + a / 2) / a);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int div255(int v) {
        return ((v + 128) * 257) >> 16;
    }
}
