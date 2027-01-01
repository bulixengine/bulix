package io.github.bulixengine.benchmark.engine_comparison;

import io.github.bulixengine.benchmark.engine_comparison.BenchScenario.Input;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * 本エンジン側の表示の照合の 1 回の走り（計画書 BX-353）。時間の試行（{@link CoreTrial}）とは別に、同じ文書と同じ入力の列を窓の始めから
 * {@link BenchScenario.Check#frames} 回当て、{@link BenchScenario.Check#at} のフレームの後の矩形と升の色を {@link CheckRecord} にする。
 *
 * <p>時刻: 読み込みのフレームを時刻 0（アニメーションの始まり）とし、入力 {@code k} のフレームはビューの時計で {@code 16 × (k + 1)} ms 後に描く。
 * Chrome 側は全てのアニメーションを止め、{@code currentTime} を同じ時刻にして読む（読み込みの前からあるものは {@code 16 × (k + 1)}、入力
 * {@code k0} で始まった遷移は {@code 16 × (k − k0)}）。</p>
 */
public final class CoreCheck {
    private CoreCheck() { }

    /**
     * 場面 {@code s} の照合を走らせる。
     *
     * @param backend 描画器（呼び手が閉じる。照合の画素はこの描画器の面から読む）
     * @param pngDir  記録したフレームの PNG を書く先（null なら書かない。名前は {@code <文書のファイル名>-k<番号>-core.png}）
     */
    public static CheckRecord run(BenchScenario s, FontResolver fonts, RenderBackend backend, Path pngDir) {
        return run(s, BenchScenarios.documentText(s), fonts, backend, pngDir);
    }

    /** 文書の本文を替えて走らせる（試験で表示をわざとずらす）。 */
    static CheckRecord run(BenchScenario s, String html, FontResolver fonts, RenderBackend backend, Path pngDir) {
        BenchScenario.Check def = s.check();
        CheckRecord c = new CheckRecord();
        c.side = "core";
        c.scenario = s.id();
        BenchEnv.fill(c.env);
        c.docHash = BenchScenarios.hash(html);
        c.rects.addAll(def.rects());
        c.cellPx = BenchScenario.Check.CELL_PX;
        c.cols = CheckRecord.cols(s.width(), c.cellPx);
        c.rows = CheckRecord.cols(s.height(), c.cellPx);
        StandaloneHost host = TrialDriver.host(s, html, fonts);
        Clock.Manual clock = new Clock.Manual();
        host.clock(clock);
        long now = 1000;
        try {
            host.frame(now, backend, true); // 読み込みのフレーム（時刻 0）
            if (s.input() == Input.OPEN) {
                capture(s, host, backend, c, 0, pngDir);
                c.inputs = 0;
            } else {
                TrialDriver d = new TrialDriver(s, host);
                d.prepare();
                d.windowStart();
                for (int k = 0; k < def.frames(); k++) {
                    clock.advanceMillis(16);
                    if (d.apply(k)) c.inputs++;
                    host.frame(now += 16, backend, false);
                    d.track();
                    if (def.at().contains(k)) capture(s, host, backend, c, k, pngDir);
                }
                TrialRecord.Work w = new TrialRecord.Work();
                d.finish(w);
                c.reflected = w.reflected;
            }
            TrialRecord.Work w = new TrialRecord.Work();
            TrialDriver.view(host.document(), w);
            c.width = w.width;
            c.height = w.height;
            c.dpr = w.dpr;
        } finally {
            host.close();
        }
        return c;
    }

    private static void capture(BenchScenario s, StandaloneHost host, RenderBackend backend, CheckRecord c, int k, Path pngDir) {
        CheckRecord.Point p = new CheckRecord.Point();
        p.k = k;
        p.rects = new float[c.rects.size()][];
        for (int i = 0; i < c.rects.size(); i++) p.rects[i] = TrialDriver.rect(TrialDriver.pick(host.document(), c.rects.get(i)));
        p.cells = CheckRecord.cells(backend.pixmap(), backend.devicePixelRatio(), s.width(), s.height(), c.cellPx);
        c.points.add(p);
        if (pngDir != null) {
            try {
                backend.writePng(pngDir.resolve(pngStem(s) + "-k" + k + "-core.png"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /** 画面写しの名前の頭: 文書のファイル名から末尾の {@code .html} だけを除く（Chrome 側の chrome-check.js と同じ。対の写しが隣に並ぶ）。 */
    static String pngStem(BenchScenario s) {
        String f = BenchScenarios.docFile(s);
        return f.endsWith(".html") ? f.substring(0, f.length() - 5) : f;
    }
}
