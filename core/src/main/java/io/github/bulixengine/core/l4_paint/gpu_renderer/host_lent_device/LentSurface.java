package io.github.bulixengine.core.l4_paint.gpu_renderer.host_lent_device;

import io.github.bulixengine.platform.gpu.HostTurn;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.platform.gpu.GpuTexture;

import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * ホストの場所を借りて描く面（BX-398。{@link io.github.bulixengine.platform.gpu.HostGpu}）。ホストの文脈・装置の上に作った面 {@link #real} を包み、GPU に触る
 * 仕事を全てホストの番（{@link HostPlace}）の中で動かす。描く命令は装置 {@link LentDevice} が溜め、フレームの終わりに 1 度の番でまとめて流す。
 *
 * <p>溜めるのは、描画器が走査の途中でホストのコード（描き手・書体・画像の出所）を呼ぶため: 呼ばれたホストは自分の文脈で自由に描いてよく、エンジンの
 * 命令と混ざらない（GL の状態も、ホストが置いたままのものが見える）。描画器はこのことを知らず、自前の装置と同じ 1 つの経路で描く。</p>
 */
public final class LentSurface implements GpuSurface {
    private final HostPlace place;
    private final GpuSurface real;
    private final LentDevice device;
    /** {@link #enter} の入れ子の深さ。中で閉じた物は溜めて、外側の {@link #exit} が 1 度の番で消す。 */
    private int depth;
    private OwnedResources gone = new OwnedResources();
    private boolean timed;

    /** {@code opener} が番の中で作る面を、番 {@code turn} の中だけで使う面にする。 */
    public static LentSurface open(HostTurn turn, Supplier<? extends GpuSurface> opener) {
        HostPlace place = new HostPlace(turn);
        LentSurface[] made = new LentSurface[1];
        place.now(() -> {
            OwnedResources mine = new OwnedResources();
            try {
                made[0] = new LentSurface(place, mine.own(opener.get()));
            } catch (RuntimeException | Error e) {
                mine.closeAfter(e);
                throw e;
            }
        });
        return made[0];
    }

    private LentSurface(HostPlace place, GpuSurface real) {
        this.place = place;
        this.real = real;
        LentDevice[] made = new LentDevice[1];
        within(() -> made[0] = new LentDevice(this, real.device()));
        this.device = made[0];
    }

    /** 作業用の層を分け合ってよい場所（番と装置の組）: これが等しい面の命令は 1 本の列に並び、装置どうしでテクスチャを分け合える。 */
    private record LayerPlace(HostTurn turn, Object group) {}

    public Object layerPlace() { return new LayerPlace(place.turn(), device.shareGroup()); }

    private void within(Runnable work) {
        real.enter();
        try {
            work.run();
        } finally {
            real.exit();
        }
    }

    /** {@code work} をホストの番の中で、その場で行う。 */
    void now(Runnable work) {
        place.now(() -> within(work));
    }

    /** 溜めた命令を流す仕事 {@code work} をその場で行い（計測中なら GPU の時間を測る）、その前に手放した物を同じ番で消す。 */
    void play(Runnable work) {
        now(() -> {
            if (timed) real.beginTiming();
            try {
                work.run();
            } finally {
                if (timed) real.endTiming();
            }
            takeGone().close();
        });
    }

    /** 溜めてある、消す物。 */
    private OwnedResources takeGone() {
        OwnedResources all = gone;
        gone = new OwnedResources();
        return all;
    }

    /** 物を消す仕事 {@code close} をホストの番へ渡す（終わりを待たない。{@link #enter} の中なら外側の {@link #exit} でまとめて渡す）。 */
    void release(Runnable close) {
        if (depth > 0) gone.own(close::run);
        else place.later(() -> closeWithin(close::run));
    }

    /** {@code close} を、この面で描いている途中でも、溜めた命令を待たずに番へ渡す（ほかの描画器が使う。溜めた命令が使わない物だけ）。 */
    void releaseNow(Runnable close) { place.later(() -> closeWithin(close::run)); }

    /** 番の中で {@code all} を閉じる。ホストの文脈へ入れなければ 1 つも閉じずに残し、次の番（遅くとも {@link #close}）に閉じる。 */
    private void closeWithin(AutoCloseable all) {
        try {
            real.enter();
        } catch (RuntimeException | Error e) {
            gone.own(all);
            throw e;
        }
        OwnedResources one = new OwnedResources();
        one.own(real::exit);
        one.own(all);
        one.close();
    }

    @Override public GpuDevice device() { return device; }

    @Override public void enter() { depth++; }

    @Override
    public void exit() {
        if (depth == 0 || --depth > 0 || gone.size() == 0) return;
        OwnedResources all = takeGone();
        place.later(() -> closeWithin(all));
    }

    @Override
    public boolean enableGpuTiming() {
        boolean[] on = new boolean[1];
        now(() -> on[0] = real.enableGpuTiming());
        return on[0];
    }

    @Override public double lastGpuMillis() { return real.lastGpuMillis(); }

    @Override public void onGpuTime(LongConsumer nanos) { real.onGpuTime(nanos); }

    /**
     * 測るのは流す間だけ（走査の途中でホストが出した命令は数えない）。途中で読み戻して 2 度に分けて流したフレームは、分けて
     * 知らせる。変わらないフレームは番を求めないので、測った値は次に描くフレームで届く。 */
    @Override public void beginTiming() { timed = true; }

    @Override public void endTiming() { timed = false; }

    @Override
    public void waitForHost(long fence) {
        if (!device.recordWait(fence)) now(() -> real.waitForHost(fence));
    }

    /** 溜めた命令が流れる番の中で呼ぶ（{@link LentFrame}）。 */
    void waitInTurn(long fence) { real.waitForHost(fence); }

    @Override public void finish() { now(real::finish); }

    @Override
    public void present(GpuTexture colorTarget, int width, int height) {
        throw new IllegalStateException("ホストの場所を借りる面には、表示する窓が無い");
    }

    @Override
    public void close() {
        place.later(() -> {
            OwnedResources rest = new OwnedResources();
            rest.own(real);
            OwnedResources left = takeGone(); // 前の番で閉じられなかった物
            if (left.size() > 0) rest.own(() -> closeWithin(left));
            rest.close();
        });
    }
}
