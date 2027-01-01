package io.github.bulixengine.api.testing;

import io.github.bulixengine.api.View;
import java.util.List;

/**
 * 1 つ以上の面を同じ台本・同じ時刻の列で同時に流し、標本の時刻ごとに写しを渡す（{@link UiDiff}・{@link UiBaseline} が使う）。
 * 標本の間は {@link Sampling#frameMs} おきにフレームを出し、入力は {@code atMs} 以後の最初のフレームの直後（標本なら写しを採った後）に渡す。
 */
final class UiReplay {
    private UiReplay() {}

    /** 標本 1 つ分: 時刻・面ごとの写し・それより前に渡した最後の入力（無ければ null）・その時刻の面（画面を書き出すなら、この呼び出しの中で）。 */
    interface Visitor {
        void sample(double t, UiSnapshot[] snapshots, String lastInput, View[] surfaces);
    }

    static void drive(View[] surfaces, InputScript script, Sampling sampling, boolean keepPixels, Visitor visitor) {
        List<InputScript.Step> steps = script.steps();
        int next = 0;
        String lastInput = null;
        for (int i = 0; i < sampling.count(); i++) {
            double t = sampling.at(i), from = i == 0 ? 0 : sampling.at(i - 1);
            for (int k = 1; ; k++) {
                double f = from + k * sampling.frameMs();
                boolean sample = i == 0 || f >= t; // 標本の時刻（刻みが割り切れなくても標本の時刻で必ず 1 枚出す）
                double now = sample ? t : f;
                for (View s : surfaces) s.frame(now, sample);
                if (sample) {
                    UiSnapshot[] snaps = new UiSnapshot[surfaces.length];
                    for (int s = 0; s < surfaces.length; s++) snaps[s] = UiSnapshot.capture(surfaces[s], keepPixels);
                    visitor.sample(t, snaps, lastInput, surfaces);
                }
                while (next < steps.size() && steps.get(next).atMs() <= now) {
                    InputScript.Step step = steps.get(next++);
                    for (View s : surfaces) step.action().accept(s);
                    lastInput = Sampling.text(step.atMs()) + " ms " + step.label();
                }
                if (sample) break;
            }
        }
    }

    /** 台本の指紋（基準のファイルと今の台本が同じかを見る。操作の中身は比べられないので、時刻と名前の列）。 */
    static String fingerprint(InputScript script) {
        StringBuilder sb = new StringBuilder();
        for (InputScript.Step s : script.steps()) sb.append(sb.isEmpty() ? "" : " | ").append(Sampling.text(s.atMs())).append(" ms ").append(s.label());
        return sb.toString();
    }
}
