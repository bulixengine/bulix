package io.github.bulixengine.core.paint.gpu;

/**
 * エンジンが持ち、そのエンジンの全てのビューの描画器が分け合う GPU の装置（{@link GpuBackendProvider#openDevice}。M6f-4C。前は
 * ビューごとに描画器が自分の装置を作り、閉じるときに壊していた）。描画器はこの装置を壊さず、エンジンが子のビューを閉じた後に
 * {@link #close} する。ホストが渡した装置（{@link HostDevice}）はエンジンのものでないので、この形にしない。
 */
public interface GpuDevice extends AutoCloseable {

    /** どの API の装置か。 */
    GpuApiKind api();

    /** 装置を壊す（その上の描画器を全て閉じた後に呼ぶ。2 度目からは何もしない）。 */
    @Override
    void close();
}
