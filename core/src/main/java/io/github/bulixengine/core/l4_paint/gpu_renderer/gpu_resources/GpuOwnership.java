package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import java.util.Iterator;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** 描画器の部品に共通の、開いた物の閉じ方（BX-389）。 */
public final class GpuOwnership {
    private GpuOwnership() { }

    /** 1 度きりのフレームを開き、{@code commands} を積んで提出する。積む途中で失敗してもフレームは閉じる（閉じるときの失敗は添える）。 */
    public static void once(GpuDevice device, Consumer<GpuFrame> commands) {
        GpuFrame frame = device.beginFrame();
        try {
            commands.accept(frame);
        } catch (RuntimeException | Error e) {
            OwnedResources open = new OwnedResources();
            open.own(frame::end);
            open.closeAfter(e);
            throw e;
        }
        frame.end();
    }

    /**
     * 表 {@code table} から、要らなくなった項目（{@code stale}）を外し、その物（{@code thing}）を持ち主に閉じさせる（{@code release}）。先に全ての
     * 項目を外す（閉じるのに失敗しても、閉じた物を表に残さない）。1 つの失敗で残りを止めない。
     */
    public static <E, T> void releaseIf(Iterable<E> table, Predicate<? super E> stale, Function<? super E, T> thing, Consumer<? super T> release) {
        OwnedResources gone = null;
        for (Iterator<E> it = table.iterator(); it.hasNext(); ) {
            E e = it.next();
            if (!stale.test(e)) continue;
            T t = thing.apply(e); // 外した後の項目は読めない表がある（IdentityHashMap）
            it.remove();
            if (gone == null) gone = new OwnedResources();
            gone.own(() -> release.accept(t));
        }
        if (gone != null) gone.close();
    }
}
