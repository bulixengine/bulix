package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

import java.util.Objects;

/**
 * 1 つのノードの 1 つの成分のキーの列（{@code times} は秒で昇順、{@code values} は時刻ごとに {@link MotionPath#size} 個。{@link MotionCurve#CUBIC}
 * は 3 倍）。不変で、渡した配列は写す。ノードは名前 {@code node} で引く（空文字なら動かす木の根）。
 */
public final class MotionTrack {
    private final String node;
    private final MotionPath path;
    private final MotionCurve curve;
    private final float[] times, values;

    public MotionTrack(String node, MotionPath path, float[] times, float[] values, MotionCurve curve) {
        this.node = Objects.requireNonNull(node, "node");
        this.path = path;
        this.curve = curve;
        this.times = times.clone();
        this.values = values.clone();
        if (times.length == 0 || values.length != (long) times.length * path.size * (curve == MotionCurve.CUBIC ? 3 : 1)) {
            throw new IllegalArgumentException(node + "." + path + ": " + times.length + " times, " + values.length + " values");
        }
        for (int i = 0; i < times.length; i++) {
            if (!(times[i] >= 0f && times[i] < Float.POSITIVE_INFINITY) || i > 0 && times[i] < times[i - 1]) {
                throw new IllegalArgumentException(node + "." + path + ": times must be ascending and not negative");
            }
        }
        for (float v : values) if (!Float.isFinite(v)) throw new IllegalArgumentException(node + "." + path + " has a value that is not finite");
    }

    public String node() { return node; }

    public MotionPath path() { return path; }

    /** 最後のキーの時刻（秒）。 */
    public float end() { return times[times.length - 1]; }

    /** 時刻 {@code t} の値を {@code out} へ（最初のキーの前と最後のキーの後は、端の値）。 */
    public void sample(float t, float[] out) {
        int n = path.size, last = times.length - 1;
        if (!(t > times[0])) { key(0, out); return; }
        if (t >= times[last]) { key(last, out); return; }
        int lo = 0, hi = last; // times[lo] <= t < times[hi]
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= t) lo = mid;
            else hi = mid;
        }
        if (curve == MotionCurve.STEP) { key(lo, out); return; }
        float span = times[hi] - times[lo], u = (t - times[lo]) / span;
        if (curve == MotionCurve.LINEAR) {
            key(lo, out);
            mix(path, out, values, hi * n, u);
            return;
        }
        float u2 = u * u, u3 = u2 * u;
        float h0 = 2f * u3 - 3f * u2 + 1f, h1 = (u3 - 2f * u2 + u) * span, h2 = -2f * u3 + 3f * u2, h3 = (u3 - u2) * span;
        int a = lo * 3 * n, b = hi * 3 * n;
        for (int k = 0; k < n; k++) out[k] = h0 * values[a + n + k] + h1 * values[a + 2 * n + k] + h2 * values[b + n + k] + h3 * values[b + k];
        if (path == MotionPath.ROTATION) normalize(out);
    }

    private void key(int i, float[] out) {
        int n = path.size;
        System.arraycopy(values, curve == MotionCurve.CUBIC ? (i * 3 + 1) * n : i * n, out, 0, n);
    }

    /** {@code a} を、{@code from} の {@code at} からの値へ {@code u}（0〜1）だけ寄せる（向きは球面の上の最短の弧）。 */
    public static void mix(MotionPath path, float[] a, float[] from, int at, float u) {
        if (path != MotionPath.ROTATION) {
            for (int k = 0; k < path.size; k++) a[k] += (from[at + k] - a[k]) * u;
            return;
        }
        float dot = 0f;
        for (int k = 0; k < 4; k++) dot += a[k] * from[at + k];
        float sign = dot < 0f ? -1f : 1f, wa = 1f - u, wb = u;
        dot = Math.min(1f, Math.abs(dot));
        if (dot < 0.9995f) {
            double angle = Math.acos(dot), s = Math.sin(angle);
            wa = (float) (Math.sin((1.0 - u) * angle) / s);
            wb = (float) (Math.sin(u * angle) / s);
        }
        for (int k = 0; k < 4; k++) a[k] = a[k] * wa + from[at + k] * wb * sign;
        normalize(a);
    }

    private static void normalize(float[] q) {
        float len = (float) Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        if (len < 1e-12f) {
            q[0] = q[1] = q[2] = 0f;
            q[3] = 1f;
            return;
        }
        for (int k = 0; k < 4; k++) q[k] /= len;
    }
}
