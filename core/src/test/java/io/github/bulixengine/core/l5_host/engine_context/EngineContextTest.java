package io.github.bulixengine.core.l5_host.engine_context;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import io.github.bulixengine.core.l5_host.engine_context.HostServices;
import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.dom.BindingHooks;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** ホストの差し込みを static からエンジン文脈へ移したこと（独立した文脈・スレッド単位の切り替え）。 */
class EngineContextTest {

    /** 今の文脈の翻訳で引いた {@code key}（翻訳が無ければ null）。 */
    private static String translate(String key) {
        var resolver = BindingHooks.current().i18nResolver();
        return resolver != null ? resolver.apply(key) : null;
    }

    @Test
    void scopedContextChangesBehaviourOnlyInsideTheScope() {
        String before = translate("a.b");
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.document(d -> d.withI18nResolver(k -> "CTX:" + k)));
        EngineContext.runWith(ctx, () -> assertEquals("CTX:a.b", translate("a.b")));
        assertEquals(before, translate("a.b"), "終わったら元の文脈へ戻る");
        assertSame(EngineContext.global(), EngineContext.current());
    }

    /** BX-129 ②: 文脈は public な可変の欄を持たない（差し込み口は不変の値で、updateHost が丸ごと差し替える）。 */
    @Test
    void contextHasNoPublicMutableFields() {
        for (java.lang.reflect.Field f : EngineContext.class.getDeclaredFields()) {
            int m = f.getModifiers();
            assertFalse(java.lang.reflect.Modifier.isPublic(m) && !java.lang.reflect.Modifier.isFinal(m), "public で可変: " + f.getName());
        }
        for (Class<?> value : List.of(HostServices.class)) {
            assertTrue(value.isRecord(), value + " は不変の値");
        }
    }

    @Test
    void updatesReplaceOneValueAndKeepTheOthers() {
        EngineContext ctx = new EngineContext();
        assertSame(HostServices.DEFAULTS, ctx.host());
        HostServices before = ctx.host();
        ctx.updateHost(h -> h.document(d -> d.withResourceTextResolver(p -> "R:" + p)));
        ctx.updateHost(h -> h.document(d -> d.withI18nResolver(k -> "T:" + k)));
        assertEquals("R:x", ctx.host().document().resourceTextResolver().apply("x"), "前の差し替えが残る");
        assertEquals("T:y", ctx.host().document().i18nResolver().apply("y"));
        assertNull(before.document().resourceTextResolver(), "元の値は変わらない（読んだ側が途中の状態を見ない）");
        assertThrows(NullPointerException.class, () -> ctx.updateHost(h -> null));
    }

    @Test
    void concurrentUpdatesAreNotLost() throws Exception {
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.document(d -> d.withI18nResolver(k -> k)));
        int threads = 4, per = 500;
        CountDownLatch go = new CountDownLatch(1);
        List<Thread> ts = new java.util.ArrayList<>();
        java.util.concurrent.atomic.AtomicInteger counter = new java.util.concurrent.atomic.AtomicInteger();
        for (int t = 0; t < threads; t++) {
            Thread th = new Thread(() -> {
                try { go.await(); } catch (InterruptedException e) { return; }
                for (int i = 0; i < per; i++) {
                    // 前の関数を包む差し替え（読み替えの間に他のスレッドの差し替えが入ると、包みが 1 段失われる）
                    ctx.updateHost(h -> { var prev = h.document().i18nResolver(); counter.incrementAndGet(); return h.document(d -> d.withI18nResolver(k -> prev.apply(k) + "+")); });
                }
            });
            ts.add(th);
            th.start();
        }
        go.countDown();
        for (Thread th : ts) th.join();
        assertEquals(threads * per, ctx.host().document().i18nResolver().apply("").length(), "差し替えが 1 つも失われない");
    }

    @Test
    void scopeIsRestoredEvenWhenBodyThrows() {
        EngineContext ctx = new EngineContext();
        assertThrows(IllegalStateException.class, () -> EngineContext.runWith(ctx, () -> { throw new IllegalStateException(); }));
        assertSame(EngineContext.global(), EngineContext.current());
    }

    @Test
    void scopesNest() throws Exception {
        EngineContext a = new EngineContext();
        EngineContext b = new EngineContext();
        EngineContext.runWith(a, () -> {
            assertSame(a, EngineContext.current());
            EngineContext.runWith(b, () -> assertSame(b, EngineContext.current()));
            assertSame(a, EngineContext.current());
        });
    }

    @Test
    void contextsAreIsolatedAcrossThreads() throws Exception {
        EngineContext a = new EngineContext();
        a.updateHost(h -> h.document(d -> d.withI18nResolver(k -> "A:" + k)));
        EngineContext b = new EngineContext();
        b.updateHost(h -> h.document(d -> d.withI18nResolver(k -> "B:" + k)));
        CountDownLatch bothIn = new CountDownLatch(2);
        AtomicReference<String> ra = new AtomicReference<>();
        AtomicReference<String> rb = new AtomicReference<>();
        Thread ta = new Thread(() -> EngineContext.runWith(a, () -> { bothIn.countDown(); await(bothIn); ra.set(translate("k")); }));
        Thread tb = new Thread(() -> EngineContext.runWith(b, () -> { bothIn.countDown(); await(bothIn); rb.set(translate("k")); }));
        ta.start(); tb.start(); ta.join(); tb.join();
        assertEquals("A:k", ra.get());
        assertEquals("B:k", rb.get());
    }

    private static void await(CountDownLatch l) {
        try { l.await(); } catch (InterruptedException e) { throw new RuntimeException(e); }
    }

    @Test
    void newContextStartsWithDefaults() {
        EngineContext c = new EngineContext();
        assertNull(c.host().document().i18nResolver());
        assertNull(c.host().document().i18nFormatter());
        assertNull(c.host().document().resourceTextResolver());
    }

    @Test
    void staticHooksAreGoneFromThePipeline() throws Exception {
        Path main = Path.of("core/src/main/java/io/github/bulixengine");
        String frame = Files.readString(RatchetSupport.source("FrameRender")) + Files.readString(RatchetSupport.source("V3Frame"));
        assertFalse(frame.contains("public static IntrinsicSizeResolver intrinsicSizeResolver"));
        assertFalse(frame.contains("static volatile"), "1 回のフレームとビューのフレームはプロセス共有の状態を持たない");
    }
}
