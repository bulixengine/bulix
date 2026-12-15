package com.nishiyu.enderframelib.core.css;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code clip-path} の {@code path()} と {@code polygon()} の辺の列（M9-3B ②）。SVG のパスデータ（M L H V C S Q T A Z とその小文字）を輪ごとの
 * 折れ線に平らにし、シェーダーの uniform に収まる辺の列にする。経路は箱の大きさに依らないので、算出値 {@link ClipPath} を作るときに 1 度だけ
 * 解く（以前は描画の {@code ClipShape} が層を組むたびにパスデータの文字を読み直した）。
 */
public final class PathEdges {
    private PathEdges() {}

    /** シェーダーの uniform 配列の大きさ。これを越える辺は、許容誤差を広げて間引く。 */
    public static final int MAX_EDGES = 96;

    /**
     * SVG のパスデータ {@code data} を、原点の箱に相対の辺の列（{@code [ax, ay, bx, by, ...]}。最大 {@link #MAX_EDGES} 本）にする。許容誤差 0.25px から
     * 始め、辺が多すぎれば倍々にして収める。読めない・辺の無いデータは null。経路は箱の大きさに依らないので、算出値を作るときに 1 度だけ解く。
     */
    public static float[] ofPathData(String data) {
        for (float tolerance = 0.25f; tolerance < 64f; tolerance *= 2f) {
            List<List<float[]>> loops = SvgPath.flatten(data, tolerance);
            if (loops == null) return null;
            int count = 0;
            for (List<float[]> loop : loops) count += loop.size() >= 2 ? loop.size() : 0;
            if (count == 0) return null;
            if (count <= MAX_EDGES) return edges(loops, MAX_EDGES);
        }
        return null;
    }

    /** 閉じた輪の列を、辺の列にする（点の並びの最後から最初へも辺を張る）。上限を越えたら間引く。 */
    public static float[] edges(List<List<float[]>> loops, int maxEdges) {
        int count = 0;
        for (List<float[]> loop : loops) count += loop.size();
        List<List<float[]>> use = loops;
        if (count > maxEdges) {
            use = new ArrayList<>();
            double keep = (double) maxEdges / count;
            for (List<float[]> loop : loops) {
                int n = Math.max(3, (int) Math.floor(loop.size() * keep));
                List<float[]> thinned = new ArrayList<>(n);
                for (int i = 0; i < n; i++) thinned.add(loop.get(Math.min(loop.size() - 1, (int) ((long) i * loop.size() / n))));
                use.add(thinned);
            }
        }
        List<Float> out = new ArrayList<>();
        for (List<float[]> loop : use) {
            for (int i = 0; i < loop.size(); i++) {
                float[] a = loop.get(i), b = loop.get((i + 1) % loop.size());
                out.add(a[0]);
                out.add(a[1]);
                out.add(b[0]);
                out.add(b[1]);
            }
        }
        float[] arr = new float[out.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = out.get(i);
        return arr;
    }

    private static final class SvgPath {
        private final String d;
        private int pos;

        private SvgPath(String d) {
            this.d = d;
        }

        /** 輪（点の並び）の列。読めないデータは null。開いた部分パスは塗りでは閉じるので、そのまま輪として返す。 */
        static List<List<float[]>> flatten(String data, float tolerance) {
            try {
                return new SvgPath(data).run(tolerance);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        private List<List<float[]>> run(float tol) {
            List<List<float[]>> loops = new ArrayList<>();
            List<float[]> cur = null;
            float x = 0, y = 0, sx = 0, sy = 0, lastCx = 0, lastCy = 0;
            char cmd = 0, prev = 0;
            while (true) {
                skipSeparators();
                if (pos >= d.length()) break;
                char c = d.charAt(pos);
                if (Character.isLetter(c)) {
                    cmd = c;
                    pos++;
                    if (cmd == 'Z' || cmd == 'z') {
                        if (cur != null) {
                            x = sx;
                            y = sy;
                            cur = null;
                        }
                        prev = cmd;
                        continue;
                    }
                } else if (cmd == 0) {
                    throw new IllegalArgumentException("コマンドが無い");
                } else if (cmd == 'M') {
                    cmd = 'L';
                } else if (cmd == 'm') {
                    cmd = 'l';
                }
                boolean rel = Character.isLowerCase(cmd);
                switch (Character.toUpperCase(cmd)) {
                    case 'M' -> {
                        float nx = num() + (rel ? x : 0), ny = num() + (rel ? y : 0);
                        cur = new ArrayList<>();
                        loops.add(cur);
                        cur.add(new float[]{nx, ny});
                        x = sx = nx;
                        y = sy = ny;
                    }
                    case 'L', 'H', 'V' -> {
                        float nx = x, ny = y;
                        char u = Character.toUpperCase(cmd);
                        if (u == 'L') {
                            nx = num() + (rel ? x : 0);
                            ny = num() + (rel ? y : 0);
                        } else if (u == 'H') {
                            nx = num() + (rel ? x : 0);
                        } else {
                            ny = num() + (rel ? y : 0);
                        }
                        cur = ensure(loops, cur, x, y);
                        cur.add(new float[]{nx, ny});
                        x = nx;
                        y = ny;
                    }
                    case 'C', 'S' -> {
                        float x1, y1;
                        if (Character.toUpperCase(cmd) == 'C') {
                            x1 = num() + (rel ? x : 0);
                            y1 = num() + (rel ? y : 0);
                        } else {
                            boolean wasCubic = Character.toUpperCase(prev) == 'C' || Character.toUpperCase(prev) == 'S';
                            x1 = wasCubic ? 2 * x - lastCx : x;
                            y1 = wasCubic ? 2 * y - lastCy : y;
                        }
                        float x2 = num() + (rel ? x : 0), y2 = num() + (rel ? y : 0);
                        float nx = num() + (rel ? x : 0), ny = num() + (rel ? y : 0);
                        cur = ensure(loops, cur, x, y);
                        cubic(cur, x, y, x1, y1, x2, y2, nx, ny, tol);
                        lastCx = x2;
                        lastCy = y2;
                        x = nx;
                        y = ny;
                    }
                    case 'Q', 'T' -> {
                        float x1, y1;
                        if (Character.toUpperCase(cmd) == 'Q') {
                            x1 = num() + (rel ? x : 0);
                            y1 = num() + (rel ? y : 0);
                        } else {
                            boolean wasQuad = Character.toUpperCase(prev) == 'Q' || Character.toUpperCase(prev) == 'T';
                            x1 = wasQuad ? 2 * x - lastCx : x;
                            y1 = wasQuad ? 2 * y - lastCy : y;
                        }
                        float nx = num() + (rel ? x : 0), ny = num() + (rel ? y : 0);
                        cur = ensure(loops, cur, x, y);
                        cubic(cur, x, y, x + 2f / 3f * (x1 - x), y + 2f / 3f * (y1 - y), nx + 2f / 3f * (x1 - nx), ny + 2f / 3f * (y1 - ny), nx, ny, tol);
                        lastCx = x1;
                        lastCy = y1;
                        x = nx;
                        y = ny;
                    }
                    case 'A' -> {
                        float rx = num(), ry = num(), rot = num();
                        boolean large = flag(), sweep = flag();
                        float nx = num() + (rel ? x : 0), ny = num() + (rel ? y : 0);
                        cur = ensure(loops, cur, x, y);
                        arc(cur, x, y, rx, ry, rot, large, sweep, nx, ny, tol);
                        x = nx;
                        y = ny;
                    }
                    default -> throw new IllegalArgumentException("知らないコマンド: " + cmd);
                }
                prev = cmd;
            }
            loops.removeIf(l -> l.size() < 2);
            return loops;
        }

        /** コマンドの前に M が無いパス（Z の後の続きなど）でも、現在点から輪を始める。 */
        private static List<float[]> ensure(List<List<float[]>> loops, List<float[]> cur, float x, float y) {
            if (cur != null) return cur;
            List<float[]> loop = new ArrayList<>();
            loop.add(new float[]{x, y});
            loops.add(loop);
            return loop;
        }

        private static void cubic(List<float[]> out, float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, float tol) {
            double dd = Math.max(Math.hypot(x0 - 2 * x1 + x2, y0 - 2 * y1 + y2), Math.hypot(x1 - 2 * x2 + x3, y1 - 2 * y2 + y3));
            int n = (int) Math.max(1, Math.min(48, Math.ceil(Math.sqrt(3.0 * dd / (4.0 * tol)))));
            for (int i = 1; i <= n; i++) {
                double t = (double) i / n, u = 1 - t;
                out.add(new float[]{
                        (float) (u * u * u * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3),
                        (float) (u * u * u * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3)});
            }
        }

        /** 終点つきの弧（SVG 1.1 付録 F.6）を中心表現にして、折れ線にする。 */
        private static void arc(List<float[]> out, float x0, float y0, float rx, float ry, float rotDeg, boolean large, boolean sweep,
                                float x1, float y1, float tol) {
            if (x0 == x1 && y0 == y1) return;
            rx = Math.abs(rx);
            ry = Math.abs(ry);
            if (rx == 0 || ry == 0) {
                out.add(new float[]{x1, y1});
                return;
            }
            double phi = Math.toRadians(rotDeg), cos = Math.cos(phi), sin = Math.sin(phi);
            double dx = (x0 - x1) / 2.0, dy = (y0 - y1) / 2.0;
            double x1p = cos * dx + sin * dy, y1p = -sin * dx + cos * dy;
            double lambda = x1p * x1p / ((double) rx * rx) + y1p * y1p / ((double) ry * ry);
            if (lambda > 1) {
                double s = Math.sqrt(lambda);
                rx *= s;
                ry *= s;
            }
            double num = (double) rx * rx * ry * ry - (double) rx * rx * y1p * y1p - (double) ry * ry * x1p * x1p;
            double den = (double) rx * rx * y1p * y1p + (double) ry * ry * x1p * x1p;
            double coef = (large == sweep ? -1 : 1) * Math.sqrt(Math.max(0, num / den));
            double cxp = coef * rx * y1p / ry, cyp = -coef * ry * x1p / rx;
            double cx = cos * cxp - sin * cyp + (x0 + x1) / 2.0, cy = sin * cxp + cos * cyp + (y0 + y1) / 2.0;
            double theta1 = Math.atan2((y1p - cyp) / ry, (x1p - cxp) / rx);
            double theta2 = Math.atan2((-y1p - cyp) / ry, (-x1p - cxp) / rx);
            double delta = theta2 - theta1;
            if (!sweep && delta > 0) delta -= 2 * Math.PI;
            else if (sweep && delta < 0) delta += 2 * Math.PI;
            double r = Math.max(rx, ry);
            double step = r <= tol ? Math.PI / 2 : 2 * Math.acos(Math.max(0.0, 1 - tol / r));
            int n = (int) Math.max(1, Math.min(96, Math.ceil(Math.abs(delta) / Math.max(step, 0.02))));
            for (int i = 1; i <= n; i++) {
                double a = theta1 + delta * i / n;
                double ex = rx * Math.cos(a), ey = ry * Math.sin(a);
                out.add(new float[]{(float) (cos * ex - sin * ey + cx), (float) (sin * ex + cos * ey + cy)});
            }
        }

        private void skipSeparators() {
            while (pos < d.length() && (Character.isWhitespace(d.charAt(pos)) || d.charAt(pos) == ',')) pos++;
        }

        private boolean flag() {
            skipSeparators();
            if (pos >= d.length()) throw new IllegalArgumentException("フラグが足りない");
            char c = d.charAt(pos++);
            if (c != '0' && c != '1') throw new IllegalArgumentException("フラグでない");
            return c == '1';
        }

        private float num() {
            skipSeparators();
            int start = pos;
            if (pos < d.length() && (d.charAt(pos) == '+' || d.charAt(pos) == '-')) pos++;
            boolean digits = false, dot = false;
            while (pos < d.length()) {
                char c = d.charAt(pos);
                if (c >= '0' && c <= '9') {
                    digits = true;
                    pos++;
                } else if (c == '.' && !dot) {
                    dot = true;
                    pos++;
                } else {
                    break;
                }
            }
            if (digits && pos < d.length() && (d.charAt(pos) == 'e' || d.charAt(pos) == 'E')) {
                int save = pos++;
                if (pos < d.length() && (d.charAt(pos) == '+' || d.charAt(pos) == '-')) pos++;
                int expStart = pos;
                while (pos < d.length() && Character.isDigit(d.charAt(pos))) pos++;
                if (expStart == pos) pos = save;
            }
            if (!digits) throw new IllegalArgumentException("数でない");
            return Float.parseFloat(d.substring(start, pos));
        }
    }
}
