package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l1_base.raster.ImageContent;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.TextureDesc;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 書き換えない画像の GPU のテクスチャの置き場（BX-396。計画書 §2.3・§2.4）。エンジンが 1 つ持ち、同じ装置の組（{@link GpuDevice#shareGroup}）の上の
 * 描画器は、同じ中身（{@link ImageContent}）を 1 度だけ送って 1 枚だけ持つ。描画器はそれぞれ、自分の装置で読む物（{@link GpuDevice#shareTexture}）を
 * 開いて閉じる。GPU の画像が壊れるのは、最後の描画器が閉じて、それぞれの装置が読み終えた後。
 *
 * <p>何枚を持つかは数でなくバイトで決める: 今描いていない分は、合計が上限（{@link #KEEP_BYTES} と予算の残りの小さいほう）を超えたら描画器が古い順に
 * 閉じる（{@code GpuCanvas}）。今描いている分は、上限を超えても閉じない（閉じると描くたびに送り直す）。スレッドセーフ。</p>
 */
public final class GpuImages implements AutoCloseable {
    /** 今は描いていないテクスチャを持っておくバイトの上限（予算が小さければその残り）。 */
    public static final long KEEP_BYTES = 256L << 20;

    /**
     * 装置の組と中身。文脈や呼ぶスレッドは足さない（BX-398）: テクスチャは組の中で分け合え、分け合えない物（VAO・FBO）は装置が持つ。ホストの場所を借りる
     * ビューの組は、GL ならホストの渡した口（{@code HostTurn}。1 つの口は 1 つの文脈を指す）、Vulkan なら装置とキュー、ホストの渡した装置ならその答える組。
     */
    private record Key(Object group, ImageContent content) {}

    /** GPU の画像 1 枚と、それを読む物（描画器ごとに 1 つ）。 */
    private record Shared(long bytes, boolean opaque, List<GpuTexture> open) {}

    /** GPU へ送る画素（RGBA8 の並び）と、全ての画素が不透明か。 */
    public record Pixels(ByteBuffer rgba, boolean opaque) {}

    /** 開いたテクスチャと、全ての画素が不透明か（隠れる図形を描かずに済むかを、描く側が決める。BX-405F）。 */
    public record Opened(GpuTexture texture, boolean opaque) {}

    private final ResourceAccount account;
    private final long keep;
    private final Map<Key, Shared> images = new HashMap<>();
    private long held, uploads;

    private GpuImages(ResourceAccount account, long keep) {
        this.account = account;
        this.keep = keep;
    }

    /** エンジンの置き場（使用量は予算 {@code pool} に数える）。 */
    public static GpuImages of(ResourcePool pool) {
        return of(pool, KEEP_BYTES);
    }

    /** 描いていない分の上限を渡す置き場（試験）。 */
    public static GpuImages of(ResourcePool pool, long keep) {
        return new GpuImages(pool.openShared("textures"), keep);
    }

    /** 中身 {@code content} を {@code device} で読むテクスチャを開く（まだ GPU に無ければ {@code pixels} を送る。フレームの間に、パスの外で）。 */
    public synchronized Opened open(GpuDevice device, ImageContent content, TextureDesc desc, Supplier<Pixels> pixels) {
        Key key = new Key(device.shareGroup(), content);
        Shared s = images.get(key);
        if (s != null) {
            GpuTexture t = device.shareTexture(s.open().get(0));
            s.open().add(t);
            return new Opened(t, s.opaque());
        }
        Pixels sent = pixels.get();
        GpuTexture t = device.createImage(desc, sent.rgba());
        uploads++;
        s = new Shared(4L * desc.width() * desc.height(), sent.opaque(), new ArrayList<>(1));
        s.open().add(t);
        images.put(key, s);
        hold(s.bytes());
        account.count(1, 0);
        return new Opened(t, s.opaque());
    }

    /** {@link #open} で開いたテクスチャを閉じる。 */
    public synchronized void close(GpuDevice device, ImageContent content, GpuTexture texture) {
        forget(device, content, texture);
        texture.close();
    }

    /** 閉じずに一覧から外す（装置の文脈へもう入れない: 物は文脈と一緒に消えるので、ほかの描画器はこれを読んで開かない）。 */
    public synchronized void forget(GpuDevice device, ImageContent content, GpuTexture texture) {
        Key key = new Key(device.shareGroup(), content);
        Shared s = images.get(key);
        if (s != null && s.open().remove(texture) && s.open().isEmpty()) {
            images.remove(key);
            hold(-s.bytes());
        }
    }

    private void hold(long more) {
        held += more;
        account.hold(ResourceAccount.GPU_IMAGES, held);
    }

    /** 上限を超えて持っているか（描画器は、今描いていない分を閉じる）。 */
    public synchronized boolean over() {
        return held > Math.min(keep, account.headroom(ResourceAccount.GPU_IMAGES));
    }

    /** 今持っているバイト。 */
    public synchronized long bytes() {
        return held;
    }

    /** GPU へ送った回数（試験）。 */
    public synchronized long uploads() {
        return uploads;
    }

    /** 勘定を閉じる（描画器は先に全て閉じてある）。 */
    @Override
    public synchronized void close() {
        images.clear();
        held = 0;
        account.close();
    }
}
