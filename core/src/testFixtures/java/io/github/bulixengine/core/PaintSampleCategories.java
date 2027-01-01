package io.github.bulixengine.core;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 計測の道具（{@code FineProfileMain} の {@code -Dprofile.categories=true}・{@code MemoryAndLatencyGate} の {@code -Pgate.categories}）:
 * 測るスレッドのスタックの標本を、1 フレームの仕事の種類に分けて数える（BX-294。補間とスクロールの描き直しの費用を「走査・描き直す範囲・
 * ラスタ・GPU の記録・GPU の API」に分け、Chrome の形〈GPU に層を保ち行列だけを替える〉へ寄せたときに消える分を見積もるため）。
 *
 * <p>分け方: 描画器の {@code render} の中（スタックに {@code ProfilingRenderBackend.render} がある）は、最も内側のエンジンか LWJGL の
 * フレームのパッケージ・クラスで分ける（走査のうち姿勢を解くクラスは {@code paint.pose}、CPU と GPU が共に使う図形の組み立て
 * {@code core.l4_paint.shape_emission} は {@code paint.shapes}）。外は段（箱の木・レイアウト・シーン）で分ける。JDK のフレームは、その呼び手のエンジンのフレームへ
 * 入れる。標本は {@code Thread#getStackTrace} なのでセーフポイントに寄る（ループの中ではメソッドの単位でしか正しくない）。種類の単位の
 * 割合を見るためのもので、判定には使わない（時間の主張は交互 A/B だけ。計画書 §5 の運用ルール 6）。
 */
public final class PaintSampleCategories {
    /** 出す順の種類の名前。 */
    static final String[] ORDER = {
            "paint.traverse", "paint.pose", "paint.damage", "paint.shapes", "paint.raster", "paint.gpu-record", "paint.gpu-api", "paint.other",
            "box-tree", "layout", "scene", "other"};

    private final Map<String, int[]> hits = new LinkedHashMap<>();
    private int total;

    public PaintSampleCategories() {
        for (String k : ORDER) hits.put(k, new int[1]);
    }

    /** 1 つの標本（{@code st[0]} が最も内側）を数える。標本を採るスレッドだけが呼ぶ。 */
    public void add(StackTraceElement[] st) {
        if (st.length == 0) return;
        total++;
        hits.get(categoryOf(st))[0]++;
    }

    /** 種類の名前（{@link #ORDER} のどれか）。 */
    public static String categoryOf(StackTraceElement[] st) {
        boolean inPaint = false;
        for (StackTraceElement e : st) {
            if (e.getClassName().endsWith(".ProfilingRenderBackend") && e.getMethodName().equals("render")
                    || e.getClassName().endsWith(".StandaloneHost") && e.getMethodName().equals("drawFrame")) { // 描画器の準備と描画（BX-362C）
                inPaint = true;
                break;
            }
        }
        String inner = null;
        for (StackTraceElement e : st) {
            String c = e.getClassName();
            if (c.startsWith("org.lwjgl.") || (c.startsWith("io.github.bulixengine.") && !c.startsWith("io.github.bulixengine.bench.")
                    && !c.equals(PaintSampleCategories.class.getName()) && !c.endsWith(".ProfilingRenderBackend")
                    && !c.endsWith(".MemoryAndLatencyGate") && !c.endsWith(".StandaloneHost"))) {
                inner = c;
                break;
            }
        }
        if (inner == null) return inPaint ? "paint.other" : "other";
        return inPaint ? paintCategory(inner) : pipelineCategory(inner);
    }

    /** 姿勢（祖先から引き継ぐ変形・不透明度・スクロールの位置と補間の曲線）を解くクラス。Chrome の形の ⓒ で毎フレームの累積が消える所。 */
    private static final java.util.Set<String> POSE = java.util.Set.of(
            "WalkPoses", "PoseMath", "WalkAnchor", "WalkMotion", "AnimatedValues", "TransformTree", "ScrollTree", "PropertyTrees",
            "MotionFrame", "MotionCurve", "MovingLayers", "Transform2D", "Matrix2D");

    private static String paintCategory(String c) {
        String simple = c.substring(c.lastIndexOf('.') + 1);
        int dollar = simple.indexOf('$');
        if (dollar > 0) simple = simple.substring(0, dollar);
        if (POSE.contains(simple)) return "paint.pose";
        if (c.startsWith("org.lwjgl.") || c.contains(".bulixengine.gl.") || c.contains(".bulixengine.lwjgl.") || c.contains(".bulixengine.vulkan.") || c.contains(".bulixengine.platform.gpu.")) {
            return "paint.gpu-api";
        }
        if (c.contains(".core.l4_paint.gpu_renderer.") || c.contains(".core.l4_paint.renderer_ports.") || c.contains(".core.l1_base.primitives.gpu_buffers.")) return "paint.gpu-record";
        if (c.contains(".core.l4_paint.shape_emission.")) return "paint.shapes";
        if (c.contains(".core.l4_paint.software_renderer.") || c.contains(".core.l1_base.raster.") || c.contains(".core.l2_document.svg.") || c.contains(".core.l1_base.text.")) return "paint.raster";
        if (simple.contains("Damage") || simple.equals("OutsideSceneRecord")) return "paint.damage";
        if (c.contains(".core.l4_paint.")) return "paint.traverse";
        return "paint.other";
    }

    private static String pipelineCategory(String c) {
        if (c.contains(".core.l2_document.box_tree.") || c.contains(".core.l2_document.css.")) return "box-tree";
        if (c.contains(".core.l3_layout.") || c.contains(".core.l1_base.text.")) return "layout";
        if (c.contains(".core.l4_paint.")) return "scene";
        return "other";
    }

    /** 種類ごとの標本の数・割合と、1 フレームの平均 {@code meanMs} を割合で分けた値（ms）の行。 */
    public String report(double meanMs) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "CATEGORIES samples=%d frameMs=%.4f%n", total, meanMs));
        for (String k : ORDER) {
            int n = hits.get(k)[0];
            double share = total == 0 ? 0 : n / (double) total;
            sb.append(String.format(Locale.ROOT, "  CAT %-16s %6d %5.1f%% ~%.4f ms%n", k, n, 100 * share, share * meanMs));
        }
        return sb.toString();
    }

    /**
     * 標本の間の 50µs の待ち。{@code LockSupport.parkNanos} は Windows ではタイマーの粒度（約 15 ms）まで寝て標本が 300 分の 1 になるので、
     * 標本器のスレッドで回って待つ（標本器は測るスレッドと別の核を 1 つ使う）。
     */
    public static void pause50us() {
        long until = System.nanoTime() + 50_000;
        while (System.nanoTime() < until) Thread.onSpinWait();
    }

    /**
     * 別スレッドから測るスレッドのスタックを 50µs ごとに採る標本器。{@link #sampling} が真の間だけ数える（フレームの外の仕事を入れない）。
     * {@link #stop} の後に {@link #categories} を読む。
     */
    public static final class Sampler {
        private final PaintSampleCategories categories = new PaintSampleCategories();
        private final AtomicBoolean sampling = new AtomicBoolean();
        private final Thread thread;

        public Sampler(Thread target) {
            thread = new Thread(() -> {
                while (!Thread.currentThread().isInterrupted()) {
                    if (sampling.get()) categories.add(target.getStackTrace());
                    pause50us();
                }
            }, "paint-sample-categories");
            thread.setDaemon(true);
            thread.start();
        }

        public void sampling(boolean on) { sampling.set(on); }

        public PaintSampleCategories stop() {
            thread.interrupt();
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return categories;
        }
    }
}
