package com.nishiyu.enderframelib.bench;

import com.nishiyu.enderframelib.api.dom.DOMCollections;
import com.nishiyu.enderframelib.api.dom.DOMRect;
import com.nishiyu.enderframelib.api.dom.Document;
import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.api.dom.Node;
import com.nishiyu.enderframelib.bench.BenchScenario.Input;
import com.nishiyu.enderframelib.bench.TrialRecord.Kinds;
import com.nishiyu.enderframelib.bench.TrialRecord.Names;
import com.nishiyu.enderframelib.bench.TrialRecord.Segment;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.diag.PipelineStage;
import com.nishiyu.enderframelib.core.diag.StageProfiler;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.ProfilingRenderBackend;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.function.Supplier;

/**
 * 本エンジン側の 1 回の試行（計画書 M6g-0）: {@link BenchScenario} の入力の列を {@link StandaloneHost} に当て、窓の各フレームの時間・段・
 * 確保量・GC を {@link TrialRecord} にする。区間は Chrome 側と同じ定義（{@link Kinds}）で、窓なしで取れない提示の完了は {@code missing} に書く。
 *
 * <p>時刻はビューの時計（1 フレーム 16 ms）で進め、時間の計測だけが実時間を読む（ベンチの道具なので {@code System.nanoTime} を使う）。
 * ビューの時計（{@link Clock.Manual}）もフレームの時刻と一緒に 16 ms ずつ進める（M8-14）: 実時計のままだと、実時間で詰めて回すフレームの間に
 * リサイズの間引き（直前のレイアウトの 2 倍の時間が過ぎるまで次を待つ）が掛かり、幅の往復が打ち消し合って殆どのフレームが大きさを変えなかった
 * （Chrome は毎フレーム組み直す。60 Hz の窓では 16 ms 空くので間引かれない）。</p>
 */
public final class CoreTrial {
    private CoreTrial() { }

    /** 60 Hz の 1 フレームの予算（ミリ秒）。 */
    static final double FRAME_BUDGET_MS = 1000.0 / 60;
    /** 窓なしの本エンジンが提示の完了を取れない理由。 */
    static final String NO_PRESENT = "窓なしの計測のため画面への提示の完了を取れない（描く命令を出し終えるまでを toSubmit に記録）";

    /**
     * 場面 {@code s} を走らせる。
     *
     * @param backend   描画器を作る口（{@link Input#OPEN} 以外は 1 回だけ呼ぶ）。呼び手が閉じる
     * @param gpuTimed  描画器が GPU の時間を {@link PipelineStage#GPU} へ記録するか（GL のタイマークエリ）
     */
    public static TrialRecord run(BenchScenario s, FontResolver fonts, String fontResolved, RenderBackend backend, boolean gpuTimed,
                                  int rep, int order) {
        String html = BenchScenarios.documentText(s);
        TrialRecord r = new TrialRecord();
        r.side = "core";
        r.scenario = s.id();
        r.rep = rep;
        r.order = order;
        BenchEnv.fill(r.env);
        TrialRecord.Work w = r.work;
        w.docHash = BenchScenarios.hash(html);
        w.width = s.width();
        w.height = s.height();
        w.dpr = s.dpr();
        w.font = BenchScenarios.FONT;
        w.fontResolved = fontResolved;
        w.input = s.input().name();
        w.backend = s.backend().name().toLowerCase();
        w.warmup = s.coreWarmup();
        w.frames = s.frames();
        RenderBackend profiled = new ProfilingRenderBackend(backend);
        BenchProbes probes = new BenchProbes();
        if (s.input() == Input.OPEN) runOpen(s, html, fonts, profiled, r, probes);
        else runSteady(s, html, fonts, profiled, gpuTimed, r, probes);
        r.missing.put(Names.TO_PRESENT, NO_PRESENT);
        if (s.input() == Input.HOVER || s.input() == Input.WHEEL) r.missing.put(Names.INPUT_TO_PRESENT, NO_PRESENT);
        if (!r.segments.containsKey(Names.GPU)) r.missing.put(Names.GPU, s.backend() == BenchScenario.Backend.CPU ? "CPU 描画のため GPU の区間が無い" : "GPU のタイマークエリを使えない");
        return r;
    }

    private static void runSteady(BenchScenario s, String html, FontResolver fonts, RenderBackend backend, boolean gpuTimed,
                                  TrialRecord r, BenchProbes probes) {
        StandaloneHost host = new StandaloneHost(html, s.width(), s.height(), fonts);
        Clock.Manual clock = new Clock.Manual();
        host.clock(clock);
        long[] now = {1000};
        host.frame(now[0], backend, true);
        Driver d = new Driver(s, host);
        d.prepare();
        clock.advanceMillis(16);
        host.frame(now[0] += 16, backend, true);
        int n = s.frames();
        double[] toSubmit = new double[n], styleLayout = new double[n], draw = new double[n], styled = new double[n], laid = new double[n];
        int updated = 0, skipped = 0, inputs = 0;
        for (int k = -s.coreWarmup(); k < n; k++) {
            if (k == 0) {
                StageProfiler.reset();
                StageProfiler.enable(true);
                probes.start();
                d.windowStart();
            }
            long sl0 = k >= 0 ? StageProfiler.totalNanos(PipelineStage.BOX_TREE) + StageProfiler.totalNanos(PipelineStage.LAYOUT) : 0;
            long dr0 = k >= 0 ? StageProfiler.totalNanos(PipelineStage.PAINT) : 0;
            long st0 = host.ui().restyledNodes(), lb0 = host.ui().laidOutBoxes();
            clock.advanceMillis(16);
            long t0 = System.nanoTime();
            boolean applied = d.apply(k);
            boolean drew = host.frame(now[0] += 16, backend, false);
            long t1 = System.nanoTime();
            if (k < 0) continue;
            if (applied) inputs++;
            d.track();
            if (drew) {
                toSubmit[updated] = (t1 - t0) / 1e6;
                styleLayout[updated] = (StageProfiler.totalNanos(PipelineStage.BOX_TREE) + StageProfiler.totalNanos(PipelineStage.LAYOUT) - sl0) / 1e6;
                draw[updated] = (StageProfiler.totalNanos(PipelineStage.PAINT) - dr0) / 1e6;
                styled[updated] = host.ui().restyledNodes() - st0;
                laid[updated] = host.ui().laidOutBoxes() - lb0;
                updated++;
            } else if (applied) {
                skipped++;
            }
        }
        probes.stop(n, r);
        StageProfiler.enable(false);
        if (gpuTimed) {
            for (StageProfiler.StageStats st : StageProfiler.snapshot()) {
                if (st.stage() != PipelineStage.GPU || st.count() == 0) continue;
                Segment g = Segment.meanOnly(Kinds.GPU, st.meanMs(), (int) st.count());
                g.p50 = st.p50Ms();
                g.p95 = st.p95Ms();
                r.segments.put(Names.GPU, g);
            }
        }
        if (s.input() == Input.WHEEL) { // 描き終えるまで進める（計測しない）。終わりの位置を読む
            for (int i = 0; i < BenchScenario.WHEEL_SETTLE_FRAMES && host.needsFrame(); i++) {
                clock.advanceMillis(16);
                host.frame(now[0] += 16, backend, false);
            }
        }
        r.segments.put(Names.TO_SUBMIT, Segment.of(Kinds.TO_SUBMIT, toSubmit, updated));
        r.segments.put(Names.STYLE_LAYOUT, Segment.of(Kinds.STYLE_LAYOUT, styleLayout, updated));
        r.segments.put(Names.DRAW, Segment.of(Kinds.DRAW, draw, updated));
        r.segments.put(Names.CPU, Segment.meanOnly(Kinds.CPU, probes.cpuMsPerFrame(n), n));
        r.missed = 0;
        for (int i = 0; i < updated; i++) if (toSubmit[i] > FRAME_BUDGET_MS) r.missed++;
        r.missedRule = "toSubmit > 16.67 ms（窓なしのため提示の落ちではなく、60 Hz の 1 フレームの予算を超えた数）";
        TrialRecord.Work w = r.work;
        w.styleNodes = Segment.of("", styled, updated).p50;
        w.layoutBoxes = Segment.of("", laid, updated).p50;
        w.inputs = inputs;
        w.updated = updated;
        w.skipped = skipped;
        d.finish(w);
        host.close();
    }

    /** 開く: 最初の 1 回をコールド、暖機の後の窓をそれぞれ 1 標本にする。 */
    private static void runOpen(BenchScenario s, String html, FontResolver fonts, RenderBackend backend, TrialRecord r, BenchProbes probes) {
        long[] now = {1000};
        Supplier<Double> once = () -> {
            long t0 = System.nanoTime();
            StandaloneHost h = new StandaloneHost(html, s.width(), s.height(), fonts);
            h.frame(now[0] += 16, backend, true);
            double ms = (System.nanoTime() - t0) / 1e6;
            h.close();
            return ms;
        };
        double cold = once.get();
        r.segments.put(Names.COLD_OPEN, Segment.of(Kinds.OPEN, new double[]{cold}, 1));
        for (int i = 0; i < s.coreWarmup(); i++) once.get();
        int n = s.frames();
        double[] ms = new double[n];
        probes.start();
        for (int i = 0; i < n; i++) ms[i] = once.get();
        probes.stop(n, r);
        r.segments.put(Names.OPEN, Segment.of(Kinds.OPEN, ms, n));
        r.segments.put(Names.CPU, Segment.meanOnly(Kinds.CPU, probes.cpuMsPerFrame(n), n));
        r.work.inputs = n;
        r.work.updated = n;
        r.missedRule = "開く場面は数えない";
        StandaloneHost probe = new StandaloneHost(html, s.width(), s.height(), fonts);
        probe.frame(now[0] += 16, backend, true);
        r.work.probe = rect(pick(probe.document(), s.probe()));
        probe.close();
    }

    /** 場面の入力を当てる側（Chrome 側の {@code chrome-trial.js} の {@code apply} と同じ規則）。 */
    private static final class Driver {
        private final BenchScenario s;
        private final StandaloneHost host;
        private final Document doc;
        private Element target;
        private Element parent;
        private Element anchor;
        private Element inserted;
        private final double[][] centers = new double[2][];
        private double[] wheelAt;
        private float lastScroll;
        private float travel;
        private int width;

        Driver(BenchScenario s, StandaloneHost host) {
            this.s = s;
            this.host = host;
            this.doc = host.document();
        }

        void prepare() {
            switch (s.input()) {
                case HOVER -> {
                    for (int i = 0; i < 2; i++) centers[i] = center(pick(doc, s.targets().get(i)));
                }
                case SCROLL, WHEEL, TEXT, STYLE -> target = pick(doc, s.targets().get(0));
                case CHILD -> {
                    parent = pick(doc, s.targets().get(0));
                    anchor = pick(doc, s.targets().get(1));
                }
                default -> { }
            }
            if (s.input() == Input.WHEEL) {
                double[] c = center(target);
                host.mouseMove(c[0], c[1]);
                wheelAt = c;
                host.input().scrolling().wheelStep(BenchScenario.WHEEL_NOTCH_PX);
            }
            width = s.width();
        }

        /** 窓の始まり: スクロールした量を暖機の後の位置から数える（Chrome 側も rAF 0 で読む）。 */
        void windowStart() {
            if (target != null && (s.input() == Input.SCROLL || s.input() == Input.WHEEL)) lastScroll = target.getScrollTop();
        }

        /** 窓の {@code k} 番目の入力を当てる。当てたか。 */
        boolean apply(int k) {
            switch (s.input()) {
                case IDLE -> { return false; }
                case HOVER -> {
                    double[] c = centers[k & 1];
                    host.mouseMove(c[0], c[1]);
                }
                case SCROLL -> target.setScrollTop(Float.parseFloat(s.valueAt(k)));
                case WHEEL -> {
                    int notches = s.notchesAt(k);
                    if (notches == 0) return false;
                    // Chrome（CDP のホイール）と同じく減速せずに動かす（{@link BenchScenario#WHEEL_NOTCH_PX}）。上へ回すと正
                    host.input().scrolling().wheel(wheelAt[0], wheelAt[1], 0, -notches);
                }
                case TEXT -> target.getFirstChild().setTextContent(s.valueAt(k));
                case STYLE -> target.setAttribute("style", s.valueAt(k));
                case CHILD -> {
                    if ((k & 1) == 0) {
                        inserted = doc.createElement("li");
                        inserted.setTextContent("inserted " + k);
                        parent.insertBefore(inserted, anchor);
                    } else if (inserted != null) {
                        parent.removeChild(inserted);
                        inserted = null;
                    }
                }
                case RESIZE -> {
                    width = s.width() - (k & 1);
                    host.resize(width, s.height());
                }
                default -> throw new IllegalStateException(s.input().name());
            }
            return true;
        }

        /** フレームの後: スクロールした量を積む（Chrome 側も毎フレームの始めに同じ読み方をする）。 */
        void track() {
            if (target == null || (s.input() != Input.SCROLL && s.input() != Input.WHEEL)) return;
            float y = target.getScrollTop();
            travel += Math.abs(y - lastScroll);
            lastScroll = y;
        }

        void finish(TrialRecord.Work w) {
            if (s.input() == Input.SCROLL || s.input() == Input.WHEEL) {
                w.scrollFinal = target.getScrollTop();
                w.scrollTravel = travel;
            }
            w.endState = switch (s.input()) {
                case HOVER -> "hover=" + pick(doc, s.targets().get(1)).matches(":hover");
                case CHILD -> "children=" + parent.getChildElementCount();
                case RESIZE -> "width=" + width;
                case STYLE -> "style=" + target.getAttribute("style");
                case TEXT -> "text=" + target.getFirstChild().getTextContent();
                default -> "";
            };
            w.probe = rect(pick(doc, s.probe()));
        }
    }

    /** {@code sel} か {@code sel@n}（{@code querySelectorAll(sel)[n]}）、空なら文書の要素。見つからなければ例外。 */
    static Element pick(Document doc, String spec) {
        if (spec.isEmpty()) return doc.getDocumentElement();
        int at = spec.lastIndexOf('@');
        Element e;
        if (at > 0) {
            DOMCollections.NodeList list = doc.querySelectorAll(spec.substring(0, at));
            Node n = list.item(Integer.parseInt(spec.substring(at + 1)));
            e = n instanceof Element el ? el : null;
        } else {
            e = doc.querySelector(spec);
        }
        if (e == null) throw new IllegalStateException("対象が無い: " + spec);
        return e;
    }

    private static double[] center(Element e) {
        DOMRect b = e.getBoundingClientRect();
        return new double[]{b.x() + b.width() / 2.0, b.y() + b.height() / 2.0};
    }

    static float[] rect(Element e) {
        DOMRect b = e.getBoundingClientRect();
        return new float[]{b.x(), b.y(), b.width(), b.height()};
    }
}
