package io.github.bulixengine.gl;

import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * GPU が前のフレームを読み終えるのを待って失敗したフレームの後も、次のフレームを始められる。以前は待つ前に「フレームが開いた」印を立て、
 * 1 度の時間切れの後は全てのフレームが「フレームが開いたまま」で落ちた。待ちの失敗（{@code GL_WAIT_FAILED}）は済んだものとして扱っていた。
 * GL の答えを差し替えた偽の口で回すので、GL の無い環境でも走る。
 */
class GlFenceTimeoutTest {
    private static final int ALREADY_SIGNALED = 0x911A, TIMEOUT_EXPIRED = 0x911B, WAIT_FAILED = 0x911D;

    /** 次の {@code glClientWaitSync} の答え。 */
    private int waitResult = ALREADY_SIGNALED;
    private final AtomicInteger ids = new AtomicInteger();
    private final AtomicInteger deletedSyncs = new AtomicInteger();

    /** 永続マップの使える GL の偽物（待ちの答えだけを {@link #waitResult} で替える）。 */
    private GlApi gl() {
        return (GlApi) Proxy.newProxyInstance(GlApi.class.getClassLoader(), new Class<?>[]{GlApi.class}, (proxy, m, args) -> {
            switch (m.getName()) {
                case "version": return true;
                case "glMapBufferRange": return ByteBuffer.allocateDirect((int) (long) (Long) args[2]).order(ByteOrder.nativeOrder());
                case "glFenceSync": return (long) ids.incrementAndGet();
                case "glClientWaitSync": return waitResult;
                case "glDeleteSync": deletedSyncs.incrementAndGet(); return null;
                default:
            }
            Class<?> r = m.getReturnType();
            if (r == int.class) return m.getName().startsWith("glGen") ? ids.incrementAndGet() : 0;
            if (r == long.class) return 0L;
            if (r == boolean.class) return false;
            return null;
        });
    }

    /** フェンスの環（3 面）を一回りして、次のフレームが必ず待つ装置。 */
    private GlDevice ringFilled() {
        GlDevice d = new GlDevice(gl(), true, 3);
        d.createBuffer(new BufferDesc(64, BufferUsage.RECORD));
        for (int i = 0; i < 3; i++) d.beginFrame().end();
        return d;
    }

    @Test
    void aFrameAfterATimeoutStartsOnceTheGpuCatchesUp() {
        GlDevice d = ringFilled();
        waitResult = TIMEOUT_EXPIRED;
        String first = assertThrows(IllegalStateException.class, d::beginFrame).getMessage();
        assertEquals(first, assertThrows(IllegalStateException.class, d::beginFrame).getMessage(), "まだ追いつかない間は同じ理由で断る");
        assertEquals(0, deletedSyncs.get(), "待ち終えていないフェンスは残す");
        waitResult = ALREADY_SIGNALED;
        for (int i = 0; i < 4; i++) d.beginFrame().end();
    }

    @Test
    void aFailedWaitIsReportedAndTheNextFrameStarts() {
        GlDevice d = ringFilled();
        waitResult = WAIT_FAILED;
        assertThrows(IllegalStateException.class, d::beginFrame);
        assertEquals(1, deletedSyncs.get(), "使えないフェンスは捨てる（同じフェンスで失敗し続けない）");
        waitResult = ALREADY_SIGNALED;
        for (int i = 0; i < 4; i++) d.beginFrame().end();
    }
}
