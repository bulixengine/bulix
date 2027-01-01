package io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources;

import io.github.bulixengine.spi.gpu.description.Glsl;

/**
 * GLSL シェーダーの源を 1 か所（このパッケージ）に集めたもの（ENGINE_REARCHITECTURE_PLAN BX-127）。ここは記録の表の読み口と矩形（SDF 図形）。
 * 層の合成は {@link LayerShaderSources}、3D と Bloom は {@link Scene3DShaderSources}（BX-242 で分けた）。版の行（{@code #version}）は付けない: 実行時に
 * {@code Glsl} が API ごとの前置きを付ける。ここ以外の本体ファイルに GLSL の main 関数を書いてはならない
 * （{@code PortabilityRatchetTest} が数える）。
 */
public final class ShaderSources {
    private ShaderSources() {}

    /**
     * 記録の表（{@code GpuRecords}）の姿勢と不透明度を読む断片。表は図形ごとに解いた今のフレームの値を平坦に持つ（親・補間・スクロールの表は無い。
     * 計画書 §1.13 決定 BL）。先頭に版を付けず、利用側のシェーダーの前へ連結する。
     */
    public static final String RECORDS = """
            EF_UBO(0, PassParams) {
                vec2 uView;
                int uOrderBase;
            };
            EF_TBO_F(20, uTrF);
            EF_TBO_F(21, uEfF);
            mat3 recPose(int slot) {
                int b = slot * 8;
                return mat3(EF_REC_F(uTrF, b), EF_REC_F(uTrF, b + 1), 0.0,
                            EF_REC_F(uTrF, b + 2), EF_REC_F(uTrF, b + 3), 0.0,
                            EF_REC_F(uTrF, b + 4), EF_REC_F(uTrF, b + 5), 1.0);
            }
            float recOpacity(int e) { return EF_REC_F(uEfF, e * 4); }
            """;

    /** 矩形（SDF 図形）の頂点シェーダーの本体。{@link #RECORDS} の後ろに連結する。 */
    public static final String RECT_VERTEX = """
            EF_TBO_F(16, uPrF);
            EF_TBO_I(17, uPrI);
            EF_TBO_I(19, uOrder);
            EF_LOC(0) flat out int vSlot;
            EF_LOC(1) flat out float vScale;
            EF_LOC(2) flat out float vOpacity;
            EF_LOC(3) out vec2 vLocal;
            void main() {
                int slot = EF_REC_I(uOrder, uOrderBase + EF_INSTANCE_ID);
                int base = slot * 32;
                int opcode = EF_REC_I(uPrI, base);
                vec4 rect = vec4(EF_REC_F(uPrF, base + 4), EF_REC_F(uPrF, base + 5),
                                 EF_REC_F(uPrF, base + 6), EF_REC_F(uPrF, base + 7));
                int tr = EF_REC_I(uPrI, base + 1);
                int ef = EF_REC_I(uPrI, base + 3);
                vSlot = slot;
                vOpacity = ef >= 0 ? recOpacity(ef) : 1.0;
                vec2 corner = vec2(float(EF_VERTEX_ID & 1), float(EF_VERTEX_ID >> 1));
                // 描く範囲は形の矩形に余白を足す（斜めの縁の滑らかな画素が矩形の外へはみ出す分。従来のシェーダーと同じ）
                float margin = EF_REC_F(uPrF, base + 27);
                vLocal = (rect.xy - margin) + corner * (rect.zw + 2.0 * margin);
                mat3 m = tr >= 0 ? recPose(tr) : mat3(1.0);
                vec2 p = (m * vec3(vLocal, 1.0)).xy;
                vScale = sqrt(abs(m[0].x * m[1].y - m[0].y * m[1].x)); // 局所の 1 単位が何画素か（縁の幅を画素で保つ）
                vec2 ndc = p / uView * 2.0 - 1.0;
                gl_Position = opcode == 0 ? vec4(2.0, 2.0, 2.0, 1.0) : vec4(ndc.x, ndc.y, 0.0, 1.0);
            }
            """;

    /** 矩形（SDF 図形）のフラグメントシェーダー。 */
    public static final String RECT_FRAGMENT = """
            EF_UBO(0, PassParams) {
                vec2 uView;
                int uOrderBase;
            };
            EF_TBO_F(16, uPrF);
            EF_TBO_I(17, uPrI);
            EF_TBO_F(18, uPrH);
            EF_TBO_F(22, uClF);
            EF_TBO_F(23, uClH);
            EF_TEX2D(1, uAtlas);
            EF_TEX2D(2, uImg0);
            EF_TEX2D(3, uImg1);
            EF_TEX2D(4, uImg2);
            EF_TEX2D(5, uImg3);
            EF_TEX2D(6, uImg4);
            EF_TEX2D(7, uImg5);
            EF_TEX2D(8, uImg6);
            EF_TEX2D(9, uImg7);
            EF_LOC(0) flat in int vSlot;
            EF_LOC(1) flat in float vScale;
            EF_LOC(2) flat in float vOpacity;
            EF_LOC(3) in vec2 vLocal;
            EF_LOC(0) out vec4 o;

            vec4 half4(int i) {
                int b = vSlot * 64 + i;
                return vec4(EF_REC_F(uPrH, b), EF_REC_F(uPrH, b + 1), EF_REC_F(uPrH, b + 2), EF_REC_F(uPrH, b + 3));
            }
            vec4 color(int k) {
                int c = EF_REC_I(uPrI, vSlot * 32 + 22 + k);
                return vec4(float((c >> 16) & 255), float((c >> 8) & 255), float(c & 255), float((c >> 24) & 255)) / 255.0;
            }
            // 従来のバックエンドのシェーダーと同じ角丸矩形の符号付き距離（楕円の角を含む）
            float sdRR(vec2 p, vec4 r, vec4 rx, vec4 ry) {
                vec2 c = (r.xy + r.zw) * 0.5;
                vec2 h = (r.zw - r.xy) * 0.5;
                bool right = p.x > c.x;
                bool bottom = p.y > c.y;
                int k = bottom ? (right ? 2 : 3) : (right ? 1 : 0);
                float rkx = rx[k];
                float rky = ry[k];
                if (rkx <= 0.0 || rky <= 0.0) {
                    vec2 d = abs(p - c) - h;
                    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
                }
                rkx = min(rkx, h.x);
                rky = min(rky, h.y);
                vec2 rk = vec2(rkx, rky);
                vec2 q = abs(p - c) - (h - rk);
                if (q.x > 0.0 && q.y > 0.0) {
                    float len = length(q / rk);
                    float grad = length(q / (rk * rk));
                    return grad <= 0.0 ? 0.0 : (len - 1.0) * len / grad;
                }
                return max(q.x - rkx, q.y - rky);
            }
            float cover(float sd, float scale) {
                return clamp(0.5 - sd * scale, 0.0, 1.0);
            }
            // 枠線の辺の継ぎ目: 一番近い辺の色 near と次に近い辺の色 far を、継ぎ目からの距離 dist で混ぜる（事前乗算で。CPU の
            // SoftShapes.joinPremul と同じ式）。0.5 / scale 以上離れれば near そのもの
            vec4 joinMix(vec4 near, vec4 far, float dist, float scale) {
                float t = 0.5 + dist * scale;
                if (t >= 1.0) return near;
                vec4 m = mix(vec4(far.rgb * far.a, far.a), vec4(near.rgb * near.a, near.a), t);
                return m.a > 0.0 ? vec4(m.rgb / m.a, m.a) : vec4(0.0);
            }
            // 相補誤差関数（Abramowitz-Stegun 7.1.26。CPU の SoftShapes.erfc と同じ）
            float erfcf(float x) {
                float z = abs(x);
                float t = 1.0 / (1.0 + 0.3275911 * z);
                float poly = ((((1.061405429 * t - 1.453152027) * t + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t;
                float r = poly * exp(-z * z);
                return x >= 0.0 ? r : 2.0 - r;
            }
            // 角丸矩形を 2 次元でガウスぼかしした濃さ（BX-322 ③。CPU の SoftShapes.blurredRoundRect と同じ式）: 矩形は横と縦の誤差関数の積、
            // 角の楕円の外の欠けは縁の積分を ±3.5σ の窓の中だけ 8 点のガウス・ルジャンドルで引く
            float cdfK(float t, float k) { return 0.5 * erfcf(-t * k); }
            float tOfX(float x, float x0, float kx) {
                float c = 1.0 - (x - x0) / kx;
                return c >= 1.0 ? 0.0 : (c <= 0.0 ? 1.5707964 : acos(c));
            }
            float tOfY(float y, float cy, float ky) {
                float sn = (cy - y) / ky;
                return sn <= 0.0 ? 0.0 : (sn >= 1.0 ? 1.5707964 : asin(sn));
            }
            float notchNode(float t, vec2 p, float x0, float cy, vec2 kk, float k) {
                float sn = sin(t), cs = cos(t);
                float u = (p.y - cy + kk.y * sn) * k;
                return exp(-u * u) * k * 0.56418958 * cdfK(p.x - x0 - kk.x + kk.x * cs, k) * kk.y * cs;
            }
            float notch(vec2 p, vec2 o, vec2 kk, float sigma, float k) {
                float r = 3.5 * sigma, cy = o.y + kk.y;
                if (p.x > o.x + kk.x + r || p.x < o.x - r || p.y > cy + r || p.y < o.y - r) return 0.0;
                float tA = tOfX(p.x - r, o.x, kk.x), tB = tOfX(p.x + r, o.x, kk.x);
                float a = cdfK(p.x - o.x, k) * (cdfK(p.y - o.y, k) - cdfK(p.y - cy, k)) - (cdfK(p.y - cy + kk.y * sin(tA), k) - cdfK(p.y - cy, k));
                float lo = max(tA, tOfY(p.y + r, cy, kk.y)), hi = min(tB, tOfY(p.y - r, cy, kk.y));
                if (!(hi > lo)) return a;
                float m = (hi + lo) * 0.5, h = (hi - lo) * 0.5, acc = 0.0;
                vec4 gx = vec4(0.18343464, 0.52553241, 0.79666648, 0.96028986), gw = vec4(0.36268378, 0.31370665, 0.22238103, 0.10122854);
                for (int i = 0; i < 4; i++) {
                    float d = h * gx[i];
                    acc += gw[i] * (notchNode(m - d, p, o.x, cy, kk, k) + notchNode(m + d, p, o.x, cy, kk, k));
                }
                return a - acc * h;
            }
            float blurredRR(vec2 p, vec4 r, vec4 rx, vec4 ry, float sigma) {
                if (!(r.z > r.x) || !(r.w > r.y)) return 0.0;
                if (sigma <= 0.0) return sdRR(p, r, rx, ry) <= 0.0 ? 1.0 : 0.0;
                float k = 0.70710678 / sigma;
                float a = (cdfK(p.x - r.x, k) - cdfK(p.x - r.z, k)) * (cdfK(p.y - r.y, k) - cdfK(p.y - r.w, k));
                vec2 hh = (r.zw - r.xy) * 0.5;
                for (int c = 0; c < 4; c++) {
                    vec2 kk = min(vec2(rx[c], ry[c]), hh);
                    if (kk.x <= 0.0 || kk.y <= 0.0) continue;
                    bool left = c == 0 || c == 3, top = c < 2;
                    a -= notch(vec2(left ? p.x : -p.x, top ? p.y : -p.y), vec2(left ? r.x : -r.z, top ? r.y : -r.w), kk, sigma, k);
                }
                return clamp(a, 0.0, 1.0);
            }
            // 続きスロット（直後のスロット）のデータ
            float extF(int i) { return EF_REC_F(uPrF, (vSlot + 1) * 32 + i); }
            vec4 extF4(int i) { return vec4(extF(i), extF(i + 1), extF(i + 2), extF(i + 3)); }
            // 多段のグラデーション（op 5）の局所の位置 gp の色（事前乗算）。頭 14（形の値・種類・g3・繰り返し・停止点の数・敷き詰めの格子 6 つ）と、
            // 停止点ごとに 6 つ（位置・ヒント・RGBA）。CPU の GradientRamp#colorAt と同じ式
            vec4 gradAt(vec2 gp) {
                vec4 gA = extF4(0);
                float g3 = extF(4);
                vec2 rep = vec2(extF(5), extF(6));
                int n = int(extF(7) + 0.5);
                int kind = int(floor(gA.w + 0.5));
                float u;
                if (kind == 1) {
                    u = gp.x * gA.x + gp.y * gA.y + gA.z;
                } else if (kind == 2) {
                    u = length(vec2((gp.x - gA.x) * gA.z, (gp.y - gA.y) * g3));
                } else {
                    float v = atan(gp.x - gA.x, -(gp.y - gA.y)) * 0.15915494 - gA.z;
                    u = v - floor(v);
                }
                if (rep.y > 0.0) {
                    float d = u - rep.x;
                    u = rep.x + (d - rep.y * floor(d / rep.y));
                }
                // 塗る区間は位置が u 以下の最後の停止点（0〜n−2）から始まる区間（同じ位置の停止点は後ろ。ShaderGradient#segmentAt）
                int lo = 0, hi = n - 2;
                while (lo < hi) {
                    int mid = (lo + hi + 1) / 2;
                    if (extF(14 + 6 * mid) <= u) lo = mid; else hi = mid - 1;
                }
                float p0 = extF(14 + 6 * lo), p1 = extF(20 + 6 * lo);
                float t = p1 > p0 ? clamp((u - p0) / (p1 - p0), 0.0, 1.0) : (u >= p1 ? 1.0 : 0.0);
                float e = extF(15 + 6 * lo);
                if (e != 1.0) t = pow(t, e);
                vec4 gc0 = extF4(16 + 6 * lo), gc1 = extF4(22 + 6 * lo);
                return vec4(mix(gc0.rgb * gc0.a, gc1.rgb * gc1.a, t), mix(gc0.a, gc1.a, t));
            }
            // 畳んだ位置の色（どちらかの軸が NaN の印 ok = false なら透明）
            vec4 gradSample(float x, bool okX, float y, bool okY) {
                return okX && okY ? gradAt(vec2(x, y)) : vec4(0.0);
            }
            // 敷き詰めの 1 軸（Tiling#fold と GradientRamp#colorAtPoint と同じ式）: v を原点 o・間隔 step で畳み、タイル（大きさ size）の
            // 中の位置 a（okA = false は隙間）と、境から半画素の内なら境の向こうの標本 b（okB = false は隙間）とその重み wb を返す
            void tileAxis(float v, float o, float step, float size, float scale, out float a, out bool okA, out float b, out bool okB, out float wb) {
                a = v; okA = true; b = v; okB = true; wb = 0.0;
                if (step <= 0.0) return;
                float d = v - o;
                d -= step * floor(d / step);
                if (d >= step) d -= step;
                if (d < 0.0) d += step;
                float hw = 0.5 / scale; // 半画素（GLSL の half は予約語）
                bool gaps = size < step;
                okA = d < size;
                a = o + d;
                // 境は近い方（タイル・隙間が 1 画素より狭くても、周期の境の両側で同じ側を選ぶ）
                if (d < size) {
                    if (d <= size - d) { if (d < hw) { wb = 0.5 - d * scale; b = o + size; okB = !gaps; } }
                    else if (size - d < hw) { wb = 0.5 - (size - d) * scale; b = o; okB = !gaps; }
                } else if (d - size <= step - d) { if (d - size < hw) { wb = 0.5 - (d - size) * scale; b = o + size; } }
                else if (step - d < hw) { wb = 0.5 - (step - d) * scale; b = o; }
            }
            // この図形が貼る画像（1 回の描く命令は 8 枚まで貼れる。番号は図形ごとの値なので、枝の中で引いても隣の画素と同じ枝を通る）
            vec4 imgTexel(vec2 st) {
                switch (int(extF(11) + 0.5)) {
                    case 0: return texture(uImg0, st);
                    case 1: return texture(uImg1, st);
                    case 2: return texture(uImg2, st);
                    case 3: return texture(uImg3, st);
                    case 4: return texture(uImg4, st);
                    case 5: return texture(uImg5, st);
                    case 6: return texture(uImg6, st);
                    default: return texture(uImg7, st);
                }
            }
            // 画像（op 7）の局所の位置 p の標本（事前乗算）。置き場の端から画面の半画素（縮めた画像では画像の半画素）の外は透明。縮小は taps × taps 点の平均（CPU の ImageOp と同じ並び）
            vec4 imgAt(vec2 p) {
                vec4 pl = extF4(4), sz = extF4(8);
                vec2 uv = (p - pl.xy) * pl.zw;
                vec2 imgSize = sz.xy;
                vec2 stp = vec2(extF(12), extF(13)), rim = min(vec2(0.5), 0.498 * stp);
                if (uv.x < -rim.x || uv.y < -rim.y || uv.x > imgSize.x + rim.x || uv.y > imgSize.y + rim.y) return vec4(0.0);
                int taps = int(sz.z + 0.5);
                // 最も近い画素（image-rendering）: 画素の中心を引けば、線形の標本でも混ざらない。境に載った点は手前（ImageOp#nearestShift）
                if (taps == 0) uv = floor(uv - min(vec2(1.0 / 256.0), stp / 16.0)) + 0.5;
                if (taps <= 1) return imgTexel(uv / imgSize);
                vec4 tx = vec4(0.0);
                for (int j = 0; j < taps; j++) {
                    for (int i = 0; i < taps; i++) {
                        vec2 off = (vec2(float(i), float(j)) + 0.5) / float(taps) - 0.5;
                        tx += imgTexel((uv + off * stp) / imgSize);
                    }
                }
                return tx / float(taps * taps);
            }
            // 最も近い画素を取る画像の継ぎ目（tileAxis の後）: 両側を混ぜずに片方を取る。境にちょうど載る画素は手前のタイル（TileFold#nearest と同じ）
            void nearestTile(inout float a, bool okA, float b, bool okB, inout float wb) {
                if (!okA || !okB) return;
                if (b > a && wb >= 0.5 - 1.0 / 256.0) a = b;
                wb = 0.0;
            }
            // 畳んだ位置の画像の標本（どちらかの軸が隙間なら透明）
            vec4 imgSample(float x, bool okX, float y, bool okY) {
                return okX && okY ? imgAt(vec2(x, y)) : vec4(0.0);
            }
            // クリップ: 従来のシェーダーと同じく、デバイス画素を持ち主の空間へ逆写像して角丸矩形の被覆率を掛ける
            float clipCoverage() {
                int n = EF_REC_I(uPrI, vSlot * 32 + 2);
                if (n <= 0) return 1.0;
                vec2 dev = gl_FragCoord.xy;
                float cov = 1.0;
                for (int i = 0; i < 4 && i < n; i++) {
                    int w = EF_REC_I(uPrI, vSlot * 32 + 30 + (i >> 1));
                    int id = (i & 1) == 0 ? (w & 65535) : ((w >> 16) & 65535); // 16 ビット ×4（リトルエンディアン）
                    int cb = id * 16;
                    vec4 A = vec4(EF_REC_F(uClF, cb), EF_REC_F(uClF, cb + 1), EF_REC_F(uClF, cb + 2), EF_REC_F(uClF, cb + 3));
                    vec3 T = vec3(EF_REC_F(uClF, cb + 4), EF_REC_F(uClF, cb + 5), EF_REC_F(uClF, cb + 6));
                    vec4 R = vec4(EF_REC_F(uClF, cb + 8), EF_REC_F(uClF, cb + 9), EF_REC_F(uClF, cb + 10), EF_REC_F(uClF, cb + 11));
                    int hb = id * 32 + 24;
                    vec4 rx = vec4(EF_REC_F(uClH, hb), EF_REC_F(uClH, hb + 1), EF_REC_F(uClH, hb + 2), EF_REC_F(uClH, hb + 3));
                    vec4 ry = vec4(EF_REC_F(uClH, hb + 4), EF_REC_F(uClH, hb + 5), EF_REC_F(uClH, hb + 6), EF_REC_F(uClH, hb + 7));
                    vec2 lp = vec2(A.x * dev.x + A.z * dev.y + T.x, A.y * dev.x + A.w * dev.y + T.y);
                    cov *= cover(sdRR(lp, R, rx, ry), T.z);
                    if (cov <= 0.0) return 0.0;
                }
                return cov;
            }
            float quarterArc(float rx, float ry) {
                if (rx <= 0.0 || ry <= 0.0) return 0.0;
                return 0.25 * 3.14159265 * (3.0 * (rx + ry) - sqrt((3.0 * rx + ry) * (rx + 3.0 * ry)));
            }
            // 枠線の中心線上の最も近い位置（箱の中心が原点）。破線・点線の位相に使う
            float pathParam(vec2 p, vec2 b, vec4 rx, vec4 ry) {
                float lt = 2.0 * b.x - rx[0] - rx[1];
                float lr = 2.0 * b.y - ry[1] - ry[2];
                float lb = 2.0 * b.x - rx[2] - rx[3];
                float ll = 2.0 * b.y - ry[3] - ry[0];
                float aTR = quarterArc(rx[1], ry[1]), aBR = quarterArc(rx[2], ry[2]);
                float aBL = quarterArc(rx[3], ry[3]), aTL = quarterArc(rx[0], ry[0]);
                float sTR = lt, sR = sTR + aTR, sBR = sR + lr, sB = sBR + aBR, sBL = sB + lb, sL = sBL + aBL, sTL = sL + ll;
                float hp = 1.57079633;
                float px = p.x, py = p.y;
                if (py < 0.0) {
                    if (px >= 0.0) {
                        float cx = b.x - rx[1], cy = -(b.y - ry[1]);
                        if (px > cx && py < cy) return sTR + atan((px - cx) / max(rx[1], 1e-4), (cy - py) / max(ry[1], 1e-4)) / hp * aTR;
                        if (px <= cx) return px + b.x - rx[0];
                        return sR + (py + b.y - ry[1]);
                    }
                    float cx = -(b.x - rx[0]), cy = -(b.y - ry[0]);
                    if (px < cx && py < cy) return sTL + atan((cy - py) / max(ry[0], 1e-4), (cx - px) / max(rx[0], 1e-4)) / hp * aTL;
                    if (px >= cx) return px + b.x - rx[0];
                    return sL + (b.y - ry[3] - py);
                }
                if (px >= 0.0) {
                    float cx = b.x - rx[2], cy = b.y - ry[2];
                    if (px > cx && py > cy) return sBR + atan((py - cy) / max(ry[2], 1e-4), (px - cx) / max(rx[2], 1e-4)) / hp * aBR;
                    if (py <= cy) return sR + (py + b.y - ry[1]);
                    return sB + (b.x - rx[2] - px);
                }
                float cx = -(b.x - rx[3]), cy = b.y - ry[3];
                if (px < cx && py > cy) return sBL + atan((cx - px) / max(rx[3], 1e-4), (py - cy) / max(ry[3], 1e-4)) / hp * aBL;
                if (px >= cx) return sB + (b.x - rx[2] - px);
                return sL + (b.y - ry[3] - py);
            }
            float atlasFetch(ivec2 p) {
                return texelFetch(uAtlas, p, 0).r;
            }
            float glyphCov(ivec2 c, vec4 gl) {
                if (c.x < 0 || c.y < 0 || c.x >= int(gl.z) || c.y >= int(gl.w)) return 0.0;
                return atlasFetch(ivec2(gl.xy) + c);
            }
            void main() {
                int base = vSlot * 32;
                int op = EF_REC_I(uPrI, base);
                vec4 xywh = vec4(EF_REC_F(uPrF, base + 4), EF_REC_F(uPrF, base + 5),
                                 EF_REC_F(uPrF, base + 6), EF_REC_F(uPrF, base + 7));
                vec4 rect = vec4(xywh.xy, xywh.xy + xywh.zw);
                vec4 rx = half4(16), ry = half4(20);
                vec4 col = color(0);
                float a;
                if (op == 6) {
                    // 字形（デバイス画素の格子に揃えた文字）: アトラスの被覆率をそのまま引く
                    int w0 = EF_REC_I(uPrI, base + 28), w1 = EF_REC_I(uPrI, base + 29);
                    vec4 gl = vec4(float(w0 & 65535), float((w0 >> 16) & 65535), float(w1 & 65535), float((w1 >> 16) & 65535));
                    ivec2 gp = ivec2(floor(vLocal - rect.xy));
                    if (gp.x < 0 || gp.y < 0 || gp.x >= int(gl.z) || gp.y >= int(gl.w)) discard;
                    a = atlasFetch(ivec2(gl.xy) + gp);
                } else if (op == 10) {
                    // 文字の縁取り: SDF の字形（128 = 輪郭）から、輪郭を中心にした帯を描く
                    vec4 gl = extF4(0);
                    ivec2 gp = ivec2(floor(vLocal - rect.xy));
                    if (gp.x < 0 || gp.y < 0 || gp.x >= int(gl.z) || gp.y >= int(gl.w)) discard;
                    float sv = atlasFetch(ivec2(gl.xy) + gp) * 255.0;
                    float sd = (sv - 128.0) * (8.0 / 128.0);
                    a = clamp(extF(4) - abs(sd) + 0.5, 0.0, 1.0);
                } else if (op == 9) {
                    // 回転などの姿勢の下の字形: アトラスを双一次補間で引く
                    vec4 gl = extF4(0), gi = extF4(4), g2 = extF4(8);
                    float gcx = (vLocal.x - gi.x) * gi.z - g2.x - 0.5, gcy = (vLocal.y - gi.y) * gi.z + g2.y - 0.5;
                    ivec2 c0 = ivec2(floor(vec2(gcx, gcy)));
                    vec2 fr = vec2(gcx, gcy) - vec2(c0);
                    float v00 = glyphCov(c0, gl), v10 = glyphCov(c0 + ivec2(1, 0), gl);
                    float v01 = glyphCov(c0 + ivec2(0, 1), gl), v11 = glyphCov(c0 + ivec2(1, 1), gl);
                    a = (v00 * (1.0 - fr.x) + v10 * fr.x) * (1.0 - fr.y) + (v01 * (1.0 - fr.x) + v11 * fr.x) * fr.y;
                } else if (op == 7) {
                    // 画像（事前乗算のテクスチャ）: 角丸の形の被覆率 × 画像の標本。敷き詰め（BX-323B ②）は位置を最初のタイルへ畳み、継ぎ目・隙間の
                    // 境から半画素の内は両側を被覆率で混ぜる（op 5 と同じ tileAxis。並べない軸は畳まない）
                    a = cover(sdRR(vLocal, extF4(0), extF4(16), extF4(20)), vScale);
                    if (a <= 0.0) discard;
                    vec4 tI = extF4(24);
                    vec2 tZ = vec2(extF(28), extF(29));
                    float ixa, ixb, iwx, iya, iyb, iwy;
                    bool ioxa, ioxb, ioya, ioyb;
                    tileAxis(vLocal.x, tI.x, tI.z, tZ.x, vScale, ixa, ioxa, ixb, ioxb, iwx);
                    tileAxis(vLocal.y, tI.y, tI.w, tZ.y, vScale, iya, ioya, iyb, ioyb, iwy);
                    if (extF(10) < 0.5) {
                        nearestTile(ixa, ioxa, ixb, ioxb, iwx);
                        nearestTile(iya, ioya, iyb, ioyb, iwy);
                    }
                    vec4 tx = imgSample(ixa, ioxa, iya, ioya);
                    if (iwx > 0.0) tx = mix(tx, imgSample(ixb, ioxb, iya, ioya), iwx);
                    if (iwy > 0.0) {
                        vec4 low = imgSample(ixa, ioxa, iyb, ioyb);
                        if (iwx > 0.0) low = mix(low, imgSample(ixb, ioxb, iyb, ioyb), iwx);
                        tx = mix(tx, low, iwy);
                    }
                    if (tx.a <= 0.0) discard;
                    col = vec4(tx.rgb / tx.a, tx.a);
                } else if (op == 8) {
                    // 円の枠: 外半径と内半径の輪。辺の色は対角線で分ける（CPU 版と同じ）
                    vec4 cr = extF4(0);
                    float dist = length(vLocal - cr.xy);
                    a = cover(dist - cr.z, vScale) * (cr.w > 0.0 ? 1.0 - cover(dist - cr.w, vScale) : 1.0);
                    if (a <= 0.0) discard;
                    vec2 dd = vLocal - cr.xy;
                    bool vert = abs(dd.y) >= abs(dd.x);
                    int cs = vert ? (dd.y < 0.0 ? 0 : 2) : (dd.x > 0.0 ? 1 : 3), co = vert ? (dd.x > 0.0 ? 1 : 3) : (dd.y < 0.0 ? 0 : 2);
                    col = joinMix(color(cs), color(co), abs(abs(dd.y) - abs(dd.x)) * 0.70710678, vScale);
                } else if (op == 3) {
                    // 外側の影: 影の形を σ でぼかし（σ = 0 はぼかさず、辺を被覆率で滑らかにする）、穴（箱そのもの）があれば抜く
                    a = extF(8) <= 0.0 ? cover(sdRR(vLocal, extF4(0), extF4(10), extF4(14)), vScale) : blurredRR(vLocal, extF4(0), extF4(10), extF4(14), extF(8));
                    if (a <= 0.0) discard;
                    if ((EF_REC_I(uPrI, (vSlot + 1) * 32 + 9) & 1) != 0) a *= 1.0 - cover(sdRR(vLocal, extF4(4), extF4(18), extF4(22)), vScale);
                } else if (op == 4) {
                    // 内側の影: 箱の中で、穴の外側をぼかして塗る
                    a = cover(sdRR(vLocal, rect, rx, ry), vScale);
                    if (a <= 0.0) discard;
                    a *= 1.0 - blurredRR(vLocal, extF4(4), extF4(18), extF4(22), extF(8));
                } else {
                    a = cover(sdRR(vLocal, rect, rx, ry), vScale);
                }
                if (a <= 0.0) discard;
                if (op == 5) {
                    // 多段のグラデーション（BX-323B ②。gradAt）。敷き詰めは位置を最初のタイルへ畳み、継ぎ目・隙間の境から半画素の内は両側の色を
                    // 被覆率で混ぜる（軸ごとに 2 標本。tileAxis）
                    vec4 tG = extF4(8);
                    vec2 tS = vec2(extF(12), extF(13));
                    float xa, xb, wxb, ya, yb, wyb;
                    bool oxa, oxb, oya, oyb;
                    tileAxis(vLocal.x, tG.x, tG.z, tS.x, vScale, xa, oxa, xb, oxb, wxb);
                    tileAxis(vLocal.y, tG.y, tG.w, tS.y, vScale, ya, oya, yb, oyb, wyb);
                    vec4 pm = gradSample(xa, oxa, ya, oya);
                    if (wxb > 0.0) pm = mix(pm, gradSample(xb, oxb, ya, oya), wxb);
                    if (wyb > 0.0) {
                        vec4 low = gradSample(xa, oxa, yb, oyb);
                        if (wxb > 0.0) low = mix(low, gradSample(xb, oxb, yb, oyb), wxb);
                        pm = mix(pm, low, wyb);
                    }
                    if (pm.a <= 0.0) discard;
                    col = vec4(pm.rgb / pm.a, pm.a);
                }
                if (op == 2) {
                    vec4 inner = vec4(EF_REC_F(uPrF, base + 12), EF_REC_F(uPrF, base + 13),
                                      EF_REC_F(uPrF, base + 14), EF_REC_F(uPrF, base + 15));
                    int strokeFlags = EF_REC_I(uPrI, base + 26);
                    bool innerEmpty = (strokeFlags & 1) != 0;
                    vec4 widths = half4(40);
                    float innerCov = innerEmpty ? 0.0 : cover(sdRR(vLocal, inner, half4(32), half4(36)), vScale);
                    a *= 1.0 - innerCov;
                    if (a <= 0.0) discard;
                    // 一番近い辺（幅で割った距離が最小）の色。幅 0 の辺は飛ばす。継ぎ目の両側 0.5 画素は次に近い辺の色と混ぜる
                    float d[4] = float[4](vLocal.y - rect.y, rect.z - vLocal.x, rect.w - vLocal.y, vLocal.x - rect.x);
                    int side = -1, next = -1;
                    float best = 3.4e38, second = 3.4e38;
                    for (int s = 0; s < 4; s++) {
                        if (widths[s] <= 0.0) continue;
                        float v = d[s] / widths[s];
                        if (v < best) { second = best; next = side; best = v; side = s; } else if (v < second) { second = v; next = s; }
                    }
                    if (side < 0) discard;
                    col = color(side);
                    if (next >= 0) {
                        float wa = widths[side], wb = widths[next];
                        float g = ((side ^ next) & 1) != 0 ? length(vec2(1.0 / wa, 1.0 / wb)) : 1.0 / wa + 1.0 / wb;
                        col = joinMix(col, color(next), (second - best) / g, vScale);
                    }
                    if ((strokeFlags & 2) != 0) {
                        // 破線・点線: 中心線に沿った位相で on/off（丸なら点）
                        vec4 t44 = extF4(0), t47 = extF4(12);
                        float sp = pathParam(vLocal - t44.zw, t44.xy, extF4(4), extF4(8));
                        float period = t47.x;
                        float phase = sp - period * floor(sp / period);
                        float along = abs(phase - period * 0.5);
                        float on;
                        if (t47.z > 0.5) {
                            float perp = abs(sdRR(vLocal, rect, rx, ry) + t47.w * 0.5);
                            on = clamp(t47.y * 0.5 - length(vec2(along, perp)) + 0.5, 0.0, 1.0);
                        } else {
                            on = clamp(t47.y * 0.5 - along + 0.5, 0.0, 1.0);
                        }
                        a *= on;
                        if (a <= 0.0) discard;
                    }
                }
                a *= vOpacity * col.a;
                if (a <= 0.0) discard;
                a *= clipCoverage();
                if (a <= 0.0) discard;
                o = vec4(col.rgb * a, a);
            }
            """;
}
