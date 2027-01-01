package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.util.function.Consumer;

/**
 * 描画器の部品 1 つが作ったテクスチャの持ち主（BX-389）: 作ったらすぐ自分の物にし、部品の表（層の配列・画像の表）は使うために指すだけにする。
 * 途中で失敗して表に載らなかった物も、{@link #releaseAll} か {@link #close} で必ず閉じる。{@link OwnedResources} と違い、{@link #releaseAll} の後も
 * 続けて使える（描画器を閉じずに、大きさ・書体の変更や失敗したフレームの後で中身だけを捨てる）。
 */
public final class OwnedTextures implements AutoCloseable {
    private final GpuDevice device;
    private OwnedResources open = new OwnedResources();

    public OwnedTextures(GpuDevice device) {
        this.device = device;
    }

    public GpuTexture create(TextureDesc desc) {
        return own(device.createTexture(desc));
    }

    /** 作って、{@code fill} に中身を入れさせる。入れられなければ閉じて投げる（中身の決まらないテクスチャを残さない）。 */
    public GpuTexture create(TextureDesc desc, Consumer<GpuTexture> fill) {
        GpuTexture made = create(desc);
        try {
            fill.accept(made);
        } catch (RuntimeException | Error e) {
            OwnedResources undo = new OwnedResources();
            undo.own(() -> release(made));
            undo.closeAfter(e);
            throw e;
        }
        return made;
    }

    public <T extends GpuTexture> T own(T made) {
        return open.own(made);
    }

    /** 1 枚を閉じる（{@code null}・もう閉じた物なら何もしない）。 */
    public void release(GpuTexture t) {
        open.release(t);
    }

    /** 全て閉じる（1 つの失敗で残りを止めない）。続けて使える。 */
    public void releaseAll() {
        OwnedResources gone = open;
        open = new OwnedResources();
        gone.close();
    }

    /** 組み立てが {@code cause} で失敗した: 作った物を全て閉じる（閉じるときの失敗は添える）。 */
    public void closeAfter(Throwable cause) {
        open.closeAfter(cause);
    }

    @Override
    public void close() {
        open.close();
    }
}
