package io.github.bulixengine.benchmark.engine_comparison;

import io.github.bulixengine.api.dom.NodeList;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.benchmark.engine_comparison.BenchScenario.Input;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

/**
 * 場面の入力を本エンジンへ当てる側（計画書 BX-331・BX-353）。時間の試行（{@link CoreTrial}）と表示の照合（{@link CoreCheck}）が同じ規則で使い、
 * Chrome 側（{@code chrome-trial.js}・{@code chrome-check.js} の {@code apply}）と同じ規則で値を当てる。
 */
final class TrialDriver {
    private final BenchScenario s;
    private final StandaloneHost host;
    private final Document doc;
    private Element target;
    private Element parent;
    private Element anchor;
    private Element inserted;
    private Element queried;
    private final double[][] centers = new double[2][];
    private double[] wheelAt;
    private float lastScroll;
    private float travel;
    private int width;
    private String lastObserved;
    private int reflected;
    /** 問い（{@link Input#QUERY}）の 2 つの呼び出しの実時間（ナノ秒。直近の 1 回）。 */
    long queryNanos;
    /** 問いの答えを捨てない（JIT が呼び出しを消さない）ための和。 */
    double sink;

    TrialDriver(BenchScenario s, StandaloneHost host) {
        this.s = s;
        this.host = host;
        this.doc = host.document();
    }

    /** 場面の倍率で始めた単体のホスト（論理のスレッドは呼び手。ページから見える {@code devicePixelRatio} が場面の倍率になる。BX-353）。 */
    static StandaloneHost host(BenchScenario s, String html, FontResolver fonts) {
        return new StandaloneHost(html, s.width(), s.height(), s.dpr(), fonts, new LogicLoop(LogicLoop.CALLER));
    }

    void prepare() {
        switch (s.input()) {
            case HOVER -> {
                for (int i = 0; i < 2; i++) centers[i] = center(pick(doc, s.targets().get(i)));
            }
            case SCROLL, WHEEL, TEXT, STYLE -> target = pick(doc, s.targets().get(0));
            case QUERY -> {
                target = pick(doc, s.targets().get(0));
                queried = pick(doc, s.targets().get(1));
            }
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
            host.device().wheelStep(BenchScenario.WHEEL_NOTCH_PX);
        }
        width = s.width();
    }

    /** 窓の始まり: スクロールした量と反映の数を暖機の後から数える（Chrome 側も rAF 0 で読む）。 */
    void windowStart() {
        if (target != null && s.scrolls()) lastScroll = (float) target.getScrollTop();
        lastObserved = observe();
        reflected = 0;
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
            case QUERY -> {
                float y = Float.parseFloat(s.valueAt(k));
                long t0 = System.nanoTime();
                target.setScrollTop(y);
                DOMRect r = queried.getBoundingClientRect();
                queryNanos = System.nanoTime() - t0;
                sink += r.getY();
            }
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
                    if (s.values().isEmpty()) {
                        inserted = doc.createElement("li");
                        inserted.setTextContent("inserted " + k);
                    } else {
                        inserted = (Element) anchor.cloneNode(true);
                        inserted.removeAttribute("id");
                    }
                    parent.insertBefore(inserted, anchor);
                } else if (inserted != null) {
                    parent.removeChild(inserted);
                    inserted = null;
                }
            }
            case RESIZE -> {
                width = s.width() - (k & 1);
                host.resize(width, s.height(), s.dpr());
            }
            default -> throw new IllegalStateException(s.input().name());
        }
        return true;
    }

    /** フレームの後: スクロールした量と反映された入力を数える（Chrome 側も毎フレームの始めに同じ読み方をする）。 */
    void track() {
        if (target != null && s.scrolls()) {
            float y = (float) target.getScrollTop();
            travel += Math.abs(y - lastScroll);
            lastScroll = y;
        }
        String now = observe();
        if (!now.equals(lastObserved)) reflected++;
        lastObserved = now;
    }

    /** 入力の結果の要約（{@link TrialRecord.Work#reflected} の比べ方。Chrome 側の {@code observe} と同じ）。 */
    private String observe() {
        return switch (s.input()) {
            case HOVER -> pick(doc, s.targets().get(0)).matches(":hover") + "/" + pick(doc, s.targets().get(1)).matches(":hover");
            case SCROLL, WHEEL, QUERY -> String.valueOf(Math.round(target.getScrollTop()));
            case TEXT -> target.getFirstChild().getTextContent();
            case STYLE -> String.valueOf(target.getAttribute("style"));
            case CHILD -> String.valueOf(parent.getChildElementCount());
            case RESIZE -> String.valueOf(doc.getDefaultView().getInnerWidth());
            default -> "";
        };
    }

    void finish(TrialRecord.Work w) {
        if (s.scrolls()) {
            w.scrollFinal = (float) target.getScrollTop();
            w.scrollTravel = travel;
        }
        w.reflected = s.input() == Input.IDLE ? -1 : reflected;
        w.endState = switch (s.input()) {
            case HOVER -> "hover=" + pick(doc, s.targets().get(1)).matches(":hover");
            case CHILD -> "children=" + parent.getChildElementCount();
            case RESIZE -> "width=" + width;
            case STYLE -> "style=" + target.getAttribute("style");
            case TEXT -> "text=" + target.getFirstChild().getTextContent();
            default -> "";
        };
        w.probe = rect(pick(doc, s.probe()));
        view(doc, w);
    }

    /** ページから見える寸法と倍率（{@code innerWidth}・{@code innerHeight}・{@code devicePixelRatio}。BX-353）。 */
    static void view(Document doc, TrialRecord.Work w) {
        Window window = doc.getDefaultView();
        w.width = window.getInnerWidth();
        w.height = window.getInnerHeight();
        w.dpr = (float) window.getDevicePixelRatio();
    }

    /** {@code sel} か {@code sel@n}（{@code querySelectorAll(sel)[n]}）、空なら文書の要素。見つからなければ例外。 */
    static Element pick(Document doc, String spec) {
        if (spec.isEmpty()) return doc.getDocumentElement();
        int at = spec.lastIndexOf('@');
        Element e;
        if (at > 0) {
            NodeList list = doc.querySelectorAll(spec.substring(0, at));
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
        return new double[]{b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0};
    }

    static float[] rect(Element e) {
        DOMRect b = e.getBoundingClientRect();
        return new float[]{(float) b.getX(), (float) b.getY(), (float) b.getWidth(), (float) b.getHeight()};
    }
}
