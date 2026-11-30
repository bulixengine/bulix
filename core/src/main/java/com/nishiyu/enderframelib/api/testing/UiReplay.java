package com.nishiyu.enderframelib.api.testing;

import com.nishiyu.enderframelib.api.WebViewSurface;
import java.util.List;

/**
 * 1 つ以上の面を同じ台本・同じ時刻の列で同時に流し、標本の時刻ごとに写しを渡す（{@link UiDiff}・{@link UiBaseline} が使う）。
 * 標本の間は {@link Sampling#frameMs} おきにフレームを出し、入力は {@code atMs} 以後の最初のフレームの直後（標本なら写しを採った後）に渡す。
 */
final class UiReplay {
    private UiReplay() {}

    /** 標本 1 つ分: 時刻・面ごとの写し・それより前に渡した最後の入力（無ければ null）・その時刻の面（画面を書き出すなら、この呼び出しの中で）。 */
    interface Visitor {
        void sample(long t, UiSnapshot[] snapshots, String lastInput, WebViewSurface[] surfaces);
    }

    static void drive(WebViewSurface[] surfaces, InputScript script, Sampling sampling, boolean keepPixels, Visitor visitor) {
        List<InputScript.Step> steps = script.steps();
        int next = 0;
        String lastInput = null;
        for (long t = 0; t <= sampling.endMs(); t += sampling.stepMs()) {
            for (long f = t == 0 ? 0 : t - sampling.stepMs() + sampling.frameMs(); ; f += sampling.frameMs()) {
                boolean sample = f >= t; // 標本の時刻（刻みが割り切れなくても標本の時刻で必ず 1 枚出す）
                long now = sample ? t : f;
                for (WebViewSurface s : surfaces) s.frame(now, sample);
                if (sample) {
                    UiSnapshot[] snaps = new UiSnapshot[surfaces.length];
                    for (int i = 0; i < surfaces.length; i++) snaps[i] = UiSnapshot.capture(surfaces[i], keepPixels);
                    visitor.sample(t, snaps, lastInput, surfaces);
                }
                while (next < steps.size() && steps.get(next).atMs() <= now) {
                    InputScript.Step step = steps.get(next++);
                    for (WebViewSurface s : surfaces) step.action().accept(s);
                    lastInput = step.atMs() + " ms " + step.label();
                }
                if (sample) break;
            }
        }
    }

    /** 台本の指紋（基準のファイルと今の台本が同じかを見る。操作の中身は比べられないので、時刻と名前の列）。 */
    static String fingerprint(InputScript script) {
        StringBuilder sb = new StringBuilder();
        for (InputScript.Step s : script.steps()) sb.append(sb.isEmpty() ? "" : " | ").append(s.atMs()).append(" ms ").append(s.label());
        return sb.toString();
    }
}
