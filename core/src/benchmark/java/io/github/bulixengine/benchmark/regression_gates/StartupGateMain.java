package io.github.bulixengine.benchmark.regression_gates;

import io.github.bulixengine.benchmark.regression_gates.start_up.StartupComparison;
import io.github.bulixengine.benchmark.regression_gates.start_up.StartupLimits;
import io.github.bulixengine.benchmark.regression_gates.start_up.StartupProbe;

import java.nio.file.Path;

/**
 * 起動の検査: 新しい JVM の起動から初回フレームまでと、続く {@value StartupProbe#FRAMES} フレームの合計が、基準の版より遅くなっていないか。
 *
 * <p>{@code costGate} と {@code memoryAndLatencyGate} は温まった後か、量だけを見るので、起動が遅くなっても気づけない（rc.12 で約 40 ms 増えたのを
 * 見つけられなかった）。ここでは暖機をせず、ワーカーの数・OS の書体・ソフトウェア描画という利用者と同じ既定の条件で {@link StartupProbe} を動かす。</p>
 *
 * <p>時間の絶対値は機械と時間帯で変わるので、公開済みの基準の版の JAR と今の JAR を 1 組ずつ交互に起動し、比だけを見る（決め方は
 * {@link StartupVerdict}）。基準の版は毎回の公開で進めず、表 {@code start-up.txt} に固定する。進めると、少しずつの悪化が積もっても見えない。
 * 今の版が速くなったら、上限の比を下げるか、基準の版を進める。</p>
 *
 * <pre>
 * ./gradlew :core:startupGate                                   判定（赤なら終了コード 1）
 * ./gradlew :core:startupGate -Pstartup.base=2.0.0-rc.12        別の公開版と比べる（同じ上限の比で判定する）
 * </pre>
 */
public final class StartupGateMain {
    private StartupGateMain() { }

    public static void main(String[] args) throws Exception {
        String version = System.getProperty("startup.baseVersion");
        Path base = Path.of(System.getProperty("startup.baseJar")), now = Path.of(System.getProperty("startup.nowJar"));
        StartupLimits limits = StartupLimits.read();
        limits.requireSameJar(version, base);
        StartupComparison comparison = new StartupComparison(version, base, now);
        for (var doc : limits.rows().entrySet()) comparison.compare(doc.getKey(), doc.getValue());
        if (!comparison.report()) System.exit(1);
    }
}
