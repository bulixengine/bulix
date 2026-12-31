package io.github.bulixengine.core.l5_host.engine_context;

import io.github.bulixengine.core.l1_base.BaseServices;
import io.github.bulixengine.core.l2_document.DocumentServices;
import io.github.bulixengine.core.l3_layout.LayoutTaskPool;
import io.github.bulixengine.core.l3_layout.LayoutWorkers;
import io.github.bulixengine.core.l4_paint.box_painting.image_placement.PaintServices;

import java.util.concurrent.Callable;
import java.util.function.UnaryOperator;

/**
 * エンジンがホストから受け取る差し込み（翻訳・JSON リスト解析・画像の固有サイズ解決・リソースの代替取得）をまとめた文脈。
 * プロセス全体の static に置かず、面ごとに持つ。
 *
 * <p>{@link #global()} がホスト（Minecraft など）の既定の文脈。複数のホストやテストを同じ JVM で独立に動かすときは
 * {@link #callWith} / {@link #runWith} で、そのスレッドの間だけ別の文脈に切り替える（他スレッドと global は変わらない）。
 * 文脈が持つのは不変の値 {@link HostServices} だけで、差し替えは {@link #updateHost}、読み取りは {@link #current()} 経由
 * （BX-129 ②。以前は public volatile の欄 14 個で、差し込み口と近道の切り替えが同じ所に並んでいた。旧経路の切り替え {@code ContextFlags} は BX-188 で消した）。
 */
public final class EngineContext {
    private static final EngineContext GLOBAL = new EngineContext();
    private static final ThreadLocal<EngineContext> SCOPED = new ThreadLocal<>();

    static {
        // 低い層は文脈の型を知らない。層ごとの入口が、このスレッドの文脈の値を引く口を自分の葉へ配る
        BaseServices.bind(() -> current().host.base());
        DocumentServices.bind(() -> current().host.document(), () -> current().host.base());
        PaintServices.bindSource(() -> current().host);
        // 並列のワーカーが、呼び出したスレッドの面の文脈の中で仕事をするようにする（global の呼び出しは包まない）
        // 作業スレッドの池は呼んだスレッドの文脈のエンジンのもの（BX-360。global はプロセスの既定の池）
        LayoutTaskPool.bindScope(new LayoutTaskPool.Scope() {
            @Override
            public java.util.function.Consumer<Runnable> capture() {
                EngineContext active = current();
                if (active == GLOBAL) return null;
                return r -> {
                    if (current() == active) r.run();
                    else runWith(active, r);
                };
            }

            @Override
            public LayoutWorkers workers() {
                return current().host.workers();
            }
        });
    }

    /** ホストの差し込み口（不変。{@link #updateHost} で丸ごと差し替える）。 */
    private volatile HostServices host = HostServices.DEFAULTS;

    /** ホストの差し込み口。 */
    public HostServices host() { return host; }

    /** 差し込み口を {@code change} の結果へ差し替える（読み替えの間に他のスレッドの差し替えを失わない）。 */
    public synchronized void updateHost(UnaryOperator<HostServices> change) { host = java.util.Objects.requireNonNull(change.apply(host)); }

    /** 既定値で始まる新しい文脈（global とは独立）。 */
    public EngineContext() {}

    /** {@code initial} を差し込み口にして始まる新しい文脈（BX-337: 面ごとの文脈。global とは独立で、後から global を変えても変わらない）。 */
    public EngineContext(HostServices initial) {
        this.host = java.util.Objects.requireNonNull(initial, "initial");
    }

    /** プロセス既定の文脈。 */
    public static EngineContext global() {
        return GLOBAL;
    }

    /** このスレッドで有効な文脈（{@link #callWith} の中ならその文脈、外なら global）。 */
    public static EngineContext current() {
        EngineContext c = SCOPED.get();
        return c != null ? c : GLOBAL;
    }

    /** {@code ctx} をこのスレッドの文脈にして実行し、終わったら元へ戻す。 */
    public static <T> T callWith(EngineContext ctx, Callable<T> body) throws Exception {
        EngineContext prev = SCOPED.get();
        SCOPED.set(ctx);
        try {
            return body.call();
        } finally {
            if (prev == null) SCOPED.remove();
            else SCOPED.set(prev);
        }
    }

    public static void runWith(EngineContext ctx, Runnable body) {
        EngineContext prev = SCOPED.get();
        SCOPED.set(ctx);
        try {
            body.run();
        } finally {
            if (prev == null) SCOPED.remove();
            else SCOPED.set(prev);
        }
    }
}
