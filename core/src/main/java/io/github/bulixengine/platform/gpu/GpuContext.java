package io.github.bulixengine.platform.gpu;

import io.github.bulixengine.platform.GpuApi;
import org.jetbrains.annotations.ApiStatus;

/**
 * エンジンが持ち、そのエンジンの全てのビューの描画器が分け合う GPU の文脈（{@link GpuBackendProvider#openContext}。M6f-4C で
 * エンジンの持ち物にし、M6f-7A で装置の契約にした）。描画器はこれを壊さず、エンジンが子のビューを閉じた後に {@link #close} する。
 * ホストが渡した装置（{@link io.github.bulixengine.platform.HostGpu}）はエンジンのものでないので、この形にしない。
 */
@ApiStatus.AvailableSince("2.0")
public interface GpuContext extends AutoCloseable {

    /** どの API の文脈か（{@link GpuApi#GL} か {@link GpuApi#VULKAN}）。 */
    GpuApi api();

    /** 文脈を壊す（その上の面を全て閉じた後に呼ぶ。2 度目からは何もしない）。 */
    @Override
    void close();
}
