package io.github.bulixengine.benchmark;

import io.github.bulixengine.core.l3_layout.LayoutTaskPool;

/**
 * 計測の入口（ゲート・ベンチ・診断の {@code main}）が、起動引数の設定をエンジンへ渡す口（BX-241）。
 *
 * <p>エンジンの本体はシステムプロパティを読まない（{@code SystemPropertyRatchetTest}）。ワーカー数の {@code -Dbulix.threads=N}
 * （ゲートの子 JVM・{@code scripts/ab-gate.ps1}・{@code -Pthreads}）を読むのはホスト（MOD）と、この口を呼ぶ計測の入口だけ。</p>
 */
public final class MeasureEntry {
    private MeasureEntry() {}

    /** 起動引数 {@code -Dbulix.threads=N} があれば、エンジンのワーカー数をその値にする（1 なら直列）。 */
    public static void applyWorkerThreads() {
        Integer threads = Integer.getInteger("bulix.threads");
        if (threads != null) LayoutTaskPool.setWorkerThreads(threads);
    }
}
