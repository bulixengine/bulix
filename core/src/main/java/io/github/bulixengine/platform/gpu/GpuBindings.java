package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

import java.nio.ByteBuffer;

/**
 * パイプラインと、それが読む資源。{@code records} はレコード列、{@code uniforms} はパスごとの定数ブロック（無ければ null）。
 *
 * <p><b>配列と比べ方</b>: 描く命令ごとに作る値なので配列とバッファを写さずに持ち、{@link #equals} は中身でなく参照の同一性で比べる。
 * 装置は {@link GpuPass#bind} の呼び出しの間だけ読み、渡した側は呼び出しが戻るまで書き換えない。</p>
 */
@ApiStatus.AvailableSince("2.0")
public record GpuBindings(GpuBuffer[] records, GpuTexture[] textures, ByteBuffer uniforms) {
    public static final GpuBindings NONE = new GpuBindings(new GpuBuffer[0], new GpuTexture[0], null);
}
