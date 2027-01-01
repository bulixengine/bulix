package io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources;

import io.github.bulixengine.spi.gpu.description.Glsl;

/**
 * 層の合成の GLSL の源（CPU 層・外部テクスチャを写す {@code TEX} と、色の行列・ぼかし・影・マスク・不透明度の {@code FX}）。
 * {@link ShaderSources} から分けた（BX-242）。版の行は付けない（{@code Glsl} が API ごとの前置きを付ける）。
 */
final class LayerShaderSources {
    private LayerShaderSources() {}

    /** CPU 層・外部テクスチャを写す頂点シェーダー。 */
    public static final String TEX_VERT = """
            #ifndef EF_HAS_PASS_PARAMS
            EF_UBO(0, PassParams) {
                vec4 uDev;
                vec2 uView;
                float uOpacity;
            };
            #endif
            void main() {
                vec2 c = vec2(float(EF_VERTEX_ID & 1), float(EF_VERTEX_ID >> 1));
                vec2 d = mix(uDev.xy, uDev.zw, c);
                gl_Position = vec4(d.x / uView.x * 2.0 - 1.0, d.y / uView.y * 2.0 - 1.0, 0.0, 1.0);
            }
            """;

    /** {@code FX} パス用の頂点シェーダー（{@link #FX_FRAG} と同一の {@code PassParams} ブロックを先頭に持つ）。 */
    static String fxVertex() {
        return """
                #define EF_HAS_PASS_PARAMS
                EF_UBO(0, PassParams) {
                    vec4 uDev;
                    vec2 uView;
                    vec2 uDir;
                    vec4 uRow0;
                    vec4 uRow1;
                    vec4 uRow2;
                    vec4 uShadowColor;
                    vec4 uInvM;
                    vec4 uBD[3];
                    vec4 uClipD[96];
                    vec2 uTexel;
                    vec2 uUvScale;
                    vec2 uUvMax;
                    vec2 uOffset;
                    vec2 uInvT;
                    int uMode;
                    float uOpacity;
                    int uHasMatrix;
                    float uSigma;
                    int uTaps;
                    float uStep;
                    int uK;
                    int uMaskMode;
                    int uBlend;
                    float uShapeScale;
                    int uClipKind;
                    int uEvenOdd;
                    int uClipN;
                    int uHasB;
                };
                """ + TEX_VERT;
    }

    /** 事前乗算の画素を 1 対 1 で写すフラグメントシェーダー（拡縮・補間なし）。 */
    public static final String TEX_FRAG = """
            EF_UBO(0, PassParams) {
                vec4 uDev;
                vec2 uView;
                float uOpacity;
            };
            EF_TEX2D(1, uTex);
            EF_LOC(0) out vec4 fragColor;
            void main() {
                fragColor = texelFetch(uTex, ivec2(floor(gl_FragCoord.xy)), 0) * uOpacity;
            }
            """;

    private static final String COPY_PARAMS = """
            EF_UBO(0, PassParams) {
                vec4 uQuad;
                vec4 uPose;
                vec4 uPlace;
                vec4 uShape;
                vec2 uView;
                vec2 uSize;
            };
            """;

    /** 画像 1 枚を貼るだけの頂点シェーダー（{@code COPY}。四隅の位置と拡大率の式は {@link ShaderSources#RECT_VERTEX} と同じ）。 */
    public static final String COPY_VERT = COPY_PARAMS + """
            EF_LOC(0) out vec2 vLocal;
            EF_LOC(1) flat out float vScale;
            void main() {
                vec2 corner = vec2(float(EF_VERTEX_ID & 1), float(EF_VERTEX_ID >> 1));
                vLocal = uQuad.xy + corner * uQuad.zw;
                mat3 m = mat3(uPose.x, 0.0, 0.0, 0.0, uPose.y, 0.0, uPose.zw, 1.0);
                vScale = sqrt(abs(m[0].x * m[1].y - m[0].y * m[1].x));
                vec2 ndc = (m * vec3(vLocal, 1.0)).xy / uView * 2.0 - 1.0;
                gl_Position = vec4(ndc.x, ndc.y, 0.0, 1.0);
            }
            """;

    /**
     * 画像 1 枚を貼るだけのフラグメントシェーダー。読む位置と縁の被覆率の式は {@link ShaderSources#RECT_FRAGMENT} の {@code imgAt}・{@code sdRR}・{@code cover}
     * と同じ（変えるときは両方を直す）。被覆率はどの画素でも 1 だが、倍率が端数の頁の縁では計算の丸めで 0.9999 台になり、掛けないと縁の画素が 1 段違う。
     */
    public static final String COPY_FRAG = COPY_PARAMS + """
            EF_TEX2D(1, uTex);
            EF_LOC(0) in vec2 vLocal;
            EF_LOC(1) flat in float vScale;
            EF_LOC(0) out vec4 fragColor;
            void main() {
                vec2 uv = (vLocal - uPlace.xy) * uPlace.zw;
                vec2 d = abs(vLocal - (uShape.xy + uShape.zw) * 0.5) - (uShape.zw - uShape.xy) * 0.5;
                float sd = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
                fragColor = texture(uTex, uv / uSize) * clamp(0.5 - sd * vScale, 0.0, 1.0);
            }
            """;

    /** 層の合成（色の行列・ぼかし・影・マスク・不透明度）のフラグメントシェーダー。 */
    public static final String FX_FRAG = """
            EF_UBO(0, PassParams) {
                vec4 uDev;
                vec2 uView;
                vec2 uDir;
                vec4 uRow0;
                vec4 uRow1;
                vec4 uRow2;
                vec4 uShadowColor;
                vec4 uInvM;
                vec4 uBD[3];
                vec4 uClipD[96];
                vec2 uTexel;
                vec2 uUvScale;
                vec2 uUvMax;
                vec2 uOffset;
                vec2 uInvT;
                int uMode;
                float uOpacity;
                int uHasMatrix;
                float uSigma;
                int uTaps;
                float uStep;
                int uK;
                int uMaskMode;
                int uBlend;
                float uShapeScale;
                int uClipKind;
                int uEvenOdd;
                int uClipN;
                int uHasB;
            };
            EF_TEX2D(1, uSrc);
            EF_TEX2D(2, uAux);
            EF_TEX2D(3, uBackdrop);
            EF_LOC(0) out vec4 fragColor;

            float sdEllipse(vec2 p, vec2 r) {
                r = max(r, vec2(0.001));
                vec2 q = abs(p) / r;
                float k0 = length(q);
                float k1 = length(p / (r * r));
                if (k1 < 1e-9) return -min(r.x, r.y);
                return k0 * (k0 - 1.0) / k1;
            }
            float sdInset(vec4 d0, vec4 d1, vec4 d2, vec2 p) {
                vec2 c = vec2(d0.x + d0.z, d0.y + d0.w) * 0.5;
                vec2 b = max(vec2(0.001), vec2(d0.z - d0.x, d0.w - d0.y) * 0.5);
                p -= c;
                int corner = p.x > 0.0 ? (p.y > 0.0 ? 2 : 1) : (p.y > 0.0 ? 3 : 0);
                vec2 rr = vec2(min(d1[corner], b.x), min(d2[corner], b.y));
                vec2 a = abs(p) - b;
                if (rr.x <= 0.0 || rr.y <= 0.0) return length(max(a, 0.0)) + min(max(a.x, a.y), 0.0);
                vec2 q = a + rr;
                if (q.x > 0.0 && q.y > 0.0) {
                    float k0 = length(q / rr);
                    float k1 = length(q / (rr * rr));
                    return k0 * (k0 - 1.0) / max(k1, 1e-6);
                }
                return max(q.x - rr.x, q.y - rr.y);
            }
            float sdSegment(vec2 p, vec2 a, vec2 b) {
                vec2 d = b - a;
                float len2 = dot(d, d);
                float t = len2 <= 0.0 ? 0.0 : clamp(dot(p - a, d) / len2, 0.0, 1.0);
                return length(p - (a + t * d));
            }
            float sdClip(vec2 p) {
                if (uClipKind == 1) return sdInset(uClipD[0], uClipD[1], uClipD[2], p);
                if (uClipKind == 2) return length(p - uClipD[0].xy) - uClipD[0].z;
                if (uClipKind == 3) return sdEllipse(p - uClipD[0].xy, uClipD[0].zw);
                float mn = 3.4e38;
                int winding = 0, crossings = 0;
                for (int i = 0; i < uClipN; i++) {
                    vec2 a = uClipD[i].xy, b = uClipD[i].zw;
                    mn = min(mn, sdSegment(p, a, b));
                    if ((a.y <= p.y) != (b.y <= p.y)) {
                        float t = (p.y - a.y) / (b.y - a.y);
                        if (p.x < a.x + t * (b.x - a.x)) {
                            crossings++;
                            winding += b.y > a.y ? 1 : -1;
                        }
                    }
                }
                bool inside = uEvenOdd == 1 ? (crossings & 1) == 1 : winding != 0;
                return inside ? -mn : mn;
            }
            vec2 boxPos() {
                vec2 dev = gl_FragCoord.xy;
                return vec2(uInvM.x * dev.x + uInvM.z * dev.y + uInvT.x, uInvM.y * dev.x + uInvM.w * dev.y + uInvT.y);
            }
            float clipCoverage() {
                if (uClipKind == 0) return 1.0;
                return clamp(0.5 - sdClip(boxPos()) * uShapeScale, 0.0, 1.0);
            }

            float lum(vec3 c) { return dot(c, vec3(0.3, 0.59, 0.11)); }
            vec3 clipColor(vec3 c) {
                float l = lum(c);
                float n = min(min(c.r, c.g), c.b);
                float x = max(max(c.r, c.g), c.b);
                if (n < 0.0) c = l + (c - l) * l / (l - n);
                if (x > 1.0) c = l + (c - l) * (1.0 - l) / (x - l);
                return c;
            }
            vec3 setLum(vec3 c, float l) { return clipColor(c + (l - lum(c))); }
            float sat(vec3 c) { return max(max(c.r, c.g), c.b) - min(min(c.r, c.g), c.b); }
            vec3 setSat(vec3 c, float s) {
                float mx = max(max(c.r, c.g), c.b);
                float mn = min(min(c.r, c.g), c.b);
                if (mx <= mn) return vec3(0.0);
                return (c - mn) * s / (mx - mn);
            }
            float hardLight(float cb, float cs) {
                return cs <= 0.5 ? cb * 2.0 * cs : cb + (2.0 * cs - 1.0) - cb * (2.0 * cs - 1.0);
            }
            float blendCh(int mode, float cb, float cs) {
                if (mode == 1) return cb * cs;
                if (mode == 2) return cb + cs - cb * cs;
                if (mode == 3) return hardLight(cs, cb);
                if (mode == 4) return min(cb, cs);
                if (mode == 5) return max(cb, cs);
                if (mode == 6) return cb <= 0.0 ? 0.0 : (cs >= 1.0 ? 1.0 : min(1.0, cb / (1.0 - cs)));
                if (mode == 7) return cb >= 1.0 ? 1.0 : (cs <= 0.0 ? 0.0 : 1.0 - min(1.0, (1.0 - cb) / cs));
                if (mode == 8) return hardLight(cb, cs);
                if (mode == 9) {
                    if (cs <= 0.5) return cb - (1.0 - 2.0 * cs) * cb * (1.0 - cb);
                    float d = cb <= 0.25 ? ((16.0 * cb - 12.0) * cb + 4.0) * cb : sqrt(cb);
                    return cb + (2.0 * cs - 1.0) * (d - cb);
                }
                if (mode == 10) return abs(cb - cs);
                if (mode == 11) return cb + cs - 2.0 * cb * cs;
                return cs;
            }
            vec3 blendRgb(int mode, vec3 cb, vec3 cs) {
                if (mode == 12) return setLum(setSat(cs, sat(cb)), lum(cb));
                if (mode == 13) return setLum(setSat(cb, sat(cs)), lum(cb));
                if (mode == 14) return setLum(cs, lum(cb));
                if (mode == 15) return setLum(cb, lum(cs));
                return vec3(blendCh(mode, cb.r, cs.r), blendCh(mode, cb.g, cs.g), blendCh(mode, cb.b, cs.b));
            }

            vec4 applyMatrix(vec4 pm) {
                if (uHasMatrix == 0) return pm;
                float a = pm.a;
                if (a <= 0.0) return vec4(0.0);
                vec3 c = pm.rgb / a;
                c = clamp(vec3(dot(uRow0.rgb, c) + uRow0.a, dot(uRow1.rgb, c) + uRow1.a, dot(uRow2.rgb, c) + uRow2.a), 0.0, 1.0);
                return vec4(c * a, a);
            }

            void main() {
                // 読む層の座標（BX-313H）: 層は使う範囲（uView）を API の原点の側に置き、物理寸法は使う範囲以上。uUvScale は使う範囲の割合を
                // 物理寸法の割合へ写し、uUvMax は使う範囲の最後の画素の中心（範囲の外の余白を引かない。端は端の画素を引く）
                vec2 uv = gl_FragCoord.xy / uView;
                vec2 st = min(uv * uUvScale, uUvMax);
                if (uMode == 2) {
                    vec2 c0 = st;
                    vec4 sum = texture(uSrc, c0);
                    float wsum = 1.0;
                    for (int i = 1; i <= uTaps; i++) {
                        float d = float(i) * uStep;
                        float w = exp(-0.5 * d * d / (uSigma * uSigma));
                        vec2 o = uDir * uTexel * d;
                        sum += (texture(uSrc, clamp(c0 + o, vec2(0.0), uUvMax)) + texture(uSrc, clamp(c0 - o, vec2(0.0), uUvMax))) * w;
                        wsum += 2.0 * w;
                    }
                    fragColor = sum / wsum;
                    return;
                }
                if (uMode == 7) {
                    // 縮小: 描画先の 1 画素 = 元の uK x uK 画素の平均（2 x 2 の中心を双一次で引くので、標本は (uK/2)^2 個）。縮めた格子は
                    // 両側に uOffset 升の縁を持ち（BX-313G）、縁の升は元の端の画素を引く（格子の外は端の画素の規則を縮めた格子でも守る）
                    vec2 base = (floor(gl_FragCoord.xy) - uOffset) * float(uK) * uTexel;
                    int n = uK / 2;
                    vec4 acc = vec4(0.0);
                    for (int j = 0; j < n; j++) {
                        for (int i = 0; i < n; i++) {
                            acc += texture(uSrc, clamp(base + (vec2(float(i), float(j)) * 2.0 + 1.0) * uTexel, 0.5 * uTexel, uUvMax));
                        }
                    }
                    fragColor = acc / float(n * n);
                    return;
                }
                if (uMode == 8) {
                    // 拡大: 縮小した絵（原点の側の一部）を双一次で引き伸ばす。画面の画素の中心は縮めた格子の (x + ½)/uK − ½ + 縁（uOffset は
                    // 縁を引く層の割合にしたもの）
                    fragColor = texture(uSrc, min(uv * uUvScale + uOffset, uUvMax));
                    return;
                }
                if (uMode == 3) {
                    vec4 base = texture(uSrc, st);
                    float sa = texture(uAux, clamp(st - uOffset, vec2(0.0), uUvMax)).a * uShadowColor.a;
                    vec4 shadow = vec4(uShadowColor.rgb * sa, sa);
                    fragColor = base + shadow * (1.0 - base.a);
                    return;
                }
                if (uMode == 9) {
                    // 根のグループ（透明の上に描いた絵）の下へ UA の塗りの色（uShadowColor。事前乗算）を敷く（BX-322 ②）
                    vec4 g = texture(uSrc, st);
                    fragColor = g + uShadowColor * (1.0 - g.a);
                    return;
                }
                if (uMode == 5) {
                    // clip-path の図形（uMaskMode > 0 なら祖先の切り抜きの覆い率の層 uAux のアルファも）で切る
                    fragColor = texture(uSrc, st) * clipCoverage() * (uMaskMode > 0 ? texture(uAux, st).a : 1.0);
                    return;
                }
                if (uMode == 6) {
                    // backdrop-filter: 元の背景（uBackdrop）と加工した背景（uSrc）を、形 x クリップ x 祖先の切り抜き（uMaskMode > 0 なら覆い率の層
                    // uAux のアルファ）x 不透明度で混ぜる
                    float k = clamp(0.5 - sdInset(uBD[0], uBD[1], uBD[2], boxPos()) * uShapeScale, 0.0, 1.0);
                    k *= clipCoverage() * uOpacity * (uMaskMode > 0 ? texture(uAux, st).a : 1.0);
                    fragColor = mix(texture(uBackdrop, st), texture(uSrc, st), k);
                    return;
                }
                vec4 src = applyMatrix(texture(uSrc, st));
                if (uMaskMode > 0) {
                    vec4 m = texture(uAux, st);
                    src *= uMaskMode == 1 ? m.a : dot(m.rgb, vec3(0.2126, 0.7152, 0.0722));
                }
                src *= uOpacity;
                if (uMode == 4) {
                    // mix-blend-mode: 背景（uBackdrop）と混ぜた結果をそのまま書く
                    vec4 bd = texture(uBackdrop, st);
                    float as = src.a, ab = bd.a;
                    if (as <= 0.0) { fragColor = bd; return; }
                    vec3 cb = ab > 0.0 ? bd.rgb / ab : vec3(0.0);
                    vec3 cs = src.rgb / as;
                    if (uBlend == 16) {
                        fragColor = vec4(min(vec3(1.0), src.rgb + bd.rgb), min(1.0, as + ab));
                        return;
                    }
                    vec3 b = blendRgb(uBlend, cb, cs);
                    vec3 co = as * (1.0 - ab) * cs + as * ab * b + (1.0 - as) * ab * cb;
                    fragColor = vec4(co, as + ab * (1.0 - as));
                    return;
                }
                fragColor = src;
            }
            """;
}
