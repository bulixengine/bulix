package io.github.bulixengine.core.kernel.gpu.shader;

import io.github.bulixengine.platform.gpu.Glsl;

/**
 * 3D（モード A）と仕上げのパス（ブルーム・トーンマップ）の GLSL の源。{@link ShaderSources} から分けた（M5-9）。版の行は付けない（{@link Glsl} が API ごとの前置きを付ける）。
 */
final class Scene3DShaderSources {
    private Scene3DShaderSources() {}

    /** 表示の値 → 線形の光の量（{@code LinearColor.fromSrgb} と同じ式）。 */
    private static final String LINEAR = """
            vec3 efLinear(vec3 c) {
                return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(vec3(0.040450001), c));
            }
            """;

    /** 3D のシェーダ（頂点・色・影の深さ）で同じ定数。 */
    private static final String SCENE3D_PARAMS = """
            EF_UBO(0, PassParams) {
                mat4 uViewProj;
                vec4 uCameraPos;
                vec4 uLightDir;
                vec4 uLightColor;
                vec4 uAmbientColor;
                vec4 uBlockLight;
                vec4 uFog;
                vec4 uFogColor;
                int uBaseInstance;
                int uExtraCount;
                vec4 uExtra[24];
                vec4 uShadow[3];
                vec4 uShadowInfo;
                int uSkinBase;
                int uDisplay;
            };
            """;

    /** 3D（モード A）のインスタンス頂点シェーダー。 */
    public static final String SCENE3D_VERTEX = SCENE3D_PARAMS + LINEAR + """
            EF_LOC(0) in vec3 aPos;
            EF_LOC(1) in vec3 aNorm;
            EF_LOC(2) in vec2 aUv;
            EF_LOC(3) in vec4 aColor;
            EF_LOC(4) in vec2 aLight;

            EF_TBO_F(8, uInstanceTboF);
            EF_TBO_I(9, uInstanceTboI);
            EF_TBO_I(10, uSkin);

            EF_LOC(0) out vec3 vWorldPos;
            EF_LOC(1) out vec3 vWorldNorm;
            EF_LOC(2) out vec2 vUv;
            EF_LOC(3) out vec4 vBaseColor;
            EF_LOC(4) out vec4 vPbrFlags;
            EF_LOC(5) out vec3 vEmissive;
            EF_LOC(6) out vec3 vLightCutoff;

            // 色を計算の値にする（WorkingColor.channel と同じ式）: 線形の光の量か、uDisplay なら表示の値のまま。この後の補間・照明・重ねはどちらでも
            // 同じ式で、表示の色へ戻すのは最後のパス（POST_FRAGMENT）だけ
            vec3 efWork(vec3 c) { return uDisplay != 0 ? c : efLinear(c); }

            // 頂点の骨の番号と重み（SkinRange の 16 バイト）で、骨の行列（uInstanceTboF の rows から 3 行ずつ）を混ぜて動かす。
            // SkinRange.move と同じ式。変えるときは両方を直す
            void efSkin(int rows, inout vec3 pos, inout vec3 norm) {
                ivec4 s = EF_REC_I4(uSkin, EF_VERTEX_ID + uSkinBase);
                ivec4 joint = ivec4(s.x & 0xFFFF, (s.x >> 16) & 0xFFFF, s.y & 0xFFFF, (s.y >> 16) & 0xFFFF);
                vec4 weight = vec4(ivec4(s.z & 0xFFFF, (s.z >> 16) & 0xFFFF, s.w & 0xFFFF, (s.w >> 16) & 0xFFFF)) / 65535.0;
                vec4 r0 = vec4(0.0), r1 = vec4(0.0), r2 = vec4(0.0);
                for (int k = 0; k < 4; k++) {
                    if (weight[k] == 0.0) continue;
                    int at = rows + joint[k] * 3;
                    r0 += EF_REC_V4(uInstanceTboF, at) * weight[k];
                    r1 += EF_REC_V4(uInstanceTboF, at + 1) * weight[k];
                    r2 += EF_REC_V4(uInstanceTboF, at + 2) * weight[k];
                }
                vec4 p = vec4(pos, 1.0);
                pos = vec3(dot(r0, p), dot(r1, p), dot(r2, p));
                vec3 c0 = cross(r1.xyz, r2.xyz), c1 = cross(r2.xyz, r0.xyz), c2 = cross(r0.xyz, r1.xyz);
                norm = vec3(dot(c0, norm), dot(c1, norm), dot(c2, norm)) * (dot(r0.xyz, c0) < 0.0 ? -1.0 : 1.0);
            }

            void main() {
                int baseTexel = (EF_INSTANCE_ID + uBaseInstance) * 8;
                vec4 c0 = EF_REC_V4(uInstanceTboF, baseTexel + 0);
                vec4 c1 = EF_REC_V4(uInstanceTboF, baseTexel + 1);
                vec4 c2 = EF_REC_V4(uInstanceTboF, baseTexel + 2);
                vec4 c3 = EF_REC_V4(uInstanceTboF, baseTexel + 3);
                mat4 model = mat4(c0, c1, c2, c3);

                vec4 t4 = EF_REC_V4(uInstanceTboF, baseTexel + 4);
                vec4 t5 = EF_REC_V4(uInstanceTboF, baseTexel + 5);
                vec4 t6f = EF_REC_V4(uInstanceTboF, baseTexel + 6);
                mat3 normalMat = mat3(
                    t4.x, t4.y, t4.z,
                    t4.w, t5.x, t5.y,
                    t5.z, t5.w, t6f.x
                );

                ivec4 t6i = EF_REC_I4(uInstanceTboI, baseTexel + 6);
                ivec4 t7i = EF_REC_I4(uInstanceTboI, baseTexel + 7);

                vec3 pos = aPos, norm = aNorm;
                if (t7i.w > 0) efSkin(t7i.w, pos, norm);
                vec4 worldPos = model * vec4(pos, 1.0);
                vWorldPos = worldPos.xyz;
                vWorldNorm = normalize(normalMat * norm);
                vUv = aUv;

                int argb = t7i.x;
                float ca = float((argb >> 24) & 0xFF) / 255.0;
                float cr = float((argb >> 16) & 0xFF) / 255.0;
                float cg = float((argb >> 8) & 0xFF) / 255.0;
                float cb = float(argb & 0xFF) / 255.0;
                vBaseColor = vec4(efWork(vec3(cr, cg, cb)) * efWork(aColor.rgb), ca * aColor.a);

                int pbr = t7i.y;
                float metallic = float(pbr & 0xFF) / 255.0;
                float roughness = float((pbr >> 8) & 0xFF) / 255.0;
                float blendCode = float((pbr >> 16) & 0xFF);
                float flags = float(t6i.w);
                vLightCutoff = vec3(aLight, (float((pbr >> 24) & 0xFF) - 0.5) / 255.0); // 段の中間で比べ、丸めの差で揺れない
                vPbrFlags = vec4(metallic, roughness, blendCode, flags);

                int em = t7i.z;
                float er = float((em >> 16) & 0xFF) / 255.0;
                float eg = float((em >> 8) & 0xFF) / 255.0;
                float eb = float(em & 0xFF) / 255.0;
                float eStrength = (float((em >> 24) & 0xFF) / 255.0) * 4.0;
                vEmissive = efWork(vec3(er, eg, eb)) * eStrength;
                if ((t6i.w & 512) != 0) vEmissive *= efWork(aColor.rgb);

                gl_Position = uViewProj * worldPos;
            }
            """;

    /** 3D（モード A）のフラグメントシェーダー。 */
    public static final String SCENE3D_FRAGMENT = SCENE3D_PARAMS + """
            EF_LOC(0) in vec3 vWorldPos;
            EF_LOC(1) in vec3 vWorldNorm;
            EF_LOC(2) in vec2 vUv;
            EF_LOC(3) in vec4 vBaseColor;
            EF_LOC(4) in vec4 vPbrFlags;
            EF_LOC(5) in vec3 vEmissive;
            EF_LOC(6) in vec3 vLightCutoff;

            EF_TEX2D(1, uBaseTex);
            EF_TEX2D(2, uShadowMap);
            EF_TEX2D(3, uLightMap);

            EF_LOC(0) out vec4 fragColor;

            // 頂点の光（x = 空、y = ブロック）で引く光の表。横がブロックの光、縦が空の光で、0 と 1 は端の画素の中心。Texture3D.sampleLight と同じ式
            vec3 efLightMap(vec2 light) {
                vec2 size = vec2(textureSize(uLightMap, 0));
                return textureLod(uLightMap, (light.yx * (size - 1.0) + 0.5) / size, 0.0).rgb;
            }

            // 1 灯ぶんの Cook-Torrance（GGX 法線分布・Smith 相関の可視性・Schlick のフレネル）。radiance は面に届く光（減衰済み）。
            // 明るさは「白い拡散面に光量 1 を当てると基本色になる」基準（BRDF に π を掛けて戻す）。
            // ソフトウェア版（Scene3DShader）と同じ式。変えるときは両方を直す。
            vec3 efDirect(vec3 N, vec3 V, vec3 L, vec3 radiance, vec3 base, float metallic, float a2, vec3 f0, float ndv) {
                float ndl = max(dot(N, L), 0.0);
                vec3 H = normalize(L + V);
                float ndh = max(dot(N, H), 0.0);
                float vdh = max(dot(V, H), 0.0);
                float dd = ndh * ndh * (a2 - 1.0) + 1.0;
                float D = a2 / (3.14159265 * dd * dd);
                float vis = 0.5 / (ndl * sqrt(ndv * ndv * (1.0 - a2) + a2) + ndv * sqrt(ndl * ndl * (1.0 - a2) + a2));
                float fw = pow(1.0 - vdh, 5.0);
                vec3 F = f0 + (1.0 - f0) * fw;
                vec3 kd = (vec3(1.0) - F) * (1.0 - metallic);
                return (kd * base + D * vis * F * 3.14159265) * radiance * ndl;
            }

            // 主ライトの光が届く割合: 影の面（光から見た深さ）を 4×4 画素の重み付きで比べる。面の升目の粗さで自分に影が落ちないよう、光に対する
            // 傾きに応じて法線の向きへずらした点で引く
            float efShadow(vec3 N, float ndl) {
                vec4 p = vec4(vWorldPos + N * (uShadowInfo.y * 2.5 * sqrt(max(1.0 - ndl * ndl, 0.0))), 1.0);
                vec2 at = vec2(dot(uShadow[0], p), dot(uShadow[1], p)) * uShadowInfo.z - 0.5;
                float z = min(dot(uShadow[2], p) - uShadowInfo.w, 0.99999);
                vec2 cell = floor(at), f = at - cell;
                if (min(cell.x, cell.y) < 1.0 || max(cell.x, cell.y) > uShadowInfo.z - 3.0) return 1.0;
                float lit = 0.0;
                for (int y = -1; y <= 2; y++) {
                    float wy = y == -1 ? 1.0 - f.y : y == 2 ? f.y : 1.0;
                    for (int x = -1; x <= 2; x++) {
                        float wx = x == -1 ? 1.0 - f.x : x == 2 ? f.x : 1.0;
                        vec3 d = texelFetch(uShadowMap, ivec2(cell) + ivec2(x, y), 0).rgb;
                        lit += wx * wy * step(z, dot(d, vec3(1.0, 1.0 / 255.0, 1.0 / 65025.0)));
                    }
                }
                return lit / 9.0;
            }

            void main() {
                int flags = int(vPbrFlags.w + 0.5);
                vec2 uvX = dFdx(vUv), uvY = dFdy(vUv);
                vec4 baseC = vBaseColor;
                if ((flags & 4) != 0) {
                    // ベースカラー画像（非事前乗算。読むと計算の値になる形式で置いてある）を基本色に掛ける。Texture3D.sample と同じ式
                    vec2 uv = ((flags & 8) != 0) ? fract(vUv) : vUv;
                    // 縮小した段は、fract の継ぎ目で細かさの見積もりが跳ばないよう、繰り返す前の座標の傾きで選ぶ
                    vec4 texel = (flags & 1024) != 0 ? textureGrad(uBaseTex, uv, uvX, uvY) : texture(uBaseTex, uv);
                    if ((flags & 16) != 0) texel.rgb /= max(texel.a, 0.001); // 文書の部分木を貼った板の絵は事前乗算
                    baseC *= texel;
                }
                float alpha = baseC.a;
                int blendCode = int(vPbrFlags.z + 0.5);
                if (alpha < vLightCutoff.z) {
                    discard;
                }
                if (blendCode != 2) alpha = 1.0;
                bool unlit = (flags & 2) != 0, mapped = (flags & 2048) != 0;

                vec3 rgb;
                if (unlit) {
                    rgb = (mapped ? baseC.rgb * efLightMap(vLightCutoff.xy) : baseC.rgb) + vEmissive;
                } else {
                    // Cook-Torrance（GGX 法線分布・Smith 相関の可視性・Schlick のフレネル）。
                    // 明るさは「白い拡散面に光量 1 を当てると基本色になる」基準（BRDF に π を掛けて戻す）。
                    // ソフトウェア版（Scene3DShader）と同じ式。変えるときは両方を直す。
                    vec3 N = normalize(vWorldNorm);
                    if (!gl_FrontFacing) N = -N;
                    vec3 V = normalize(uCameraPos.xyz - vWorldPos);
                    float ndv = max(dot(N, V), 1e-4);
                    float metallic = vPbrFlags.x;
                    float roughness = clamp(vPbrFlags.y, 0.05, 1.0);
                    float a2 = roughness * roughness * roughness * roughness;
                    vec3 f0 = mix(vec3(0.04), baseC.rgb, metallic);

                    // 頂点の光: x = 空の光（主ライトと環境光）の届く割合、y = ブロックの光の届く割合
                    vec3 sun = normalize(-uLightDir.xyz);
                    float reach = vLightCutoff.x, facing = dot(N, sun);
                    if (uShadowInfo.x > 0.5 && (flags & 32) != 0 && facing > 0.0) reach *= efShadow(N, facing);
                    vec3 direct = efDirect(N, V, sun, uLightColor.xyz * reach, baseC.rgb, metallic, a2, f0, ndv);
                    // 追加ライト（ポイント / スポット）: 逆二乗減衰に範囲の窓、スポットは縁を smoothstep
                    for (int i = 0; i < uExtraCount; i++) {
                        vec4 la = uExtra[i * 3];
                        vec4 lb = uExtra[i * 3 + 1];
                        vec4 lc = uExtra[i * 3 + 2];
                        vec3 toL = la.xyz - vWorldPos;
                        float d2 = dot(toL, toL);
                        vec3 L = toL / max(sqrt(d2), 1e-4);
                        float q = d2 / (la.w * la.w);
                        float win = clamp(1.0 - q * q, 0.0, 1.0);
                        float att = win * win / max(d2, 0.01);
                        if (lc.w > -1.5) {
                            float t = clamp((dot(-L, lc.xyz) - lc.w) / (lb.w - lc.w), 0.0, 1.0);
                            att *= t * t * (3.0 - 2.0 * t);
                        }
                        direct += efDirect(N, V, L, lb.xyz * att, baseC.rgb, metallic, a2, f0, ndv);
                    }
                    // 環境光: 拡散は基本色、鏡面は視線に応じたフレネルで簡易に（IBL は無い）
                    vec3 fEnv = f0 + (max(vec3(1.0 - roughness), f0) - f0) * pow(1.0 - ndv, 5.0);
                    vec3 around = mapped ? efLightMap(vLightCutoff.xy) : uAmbientColor.xyz * vLightCutoff.x + uBlockLight.xyz * vLightCutoff.y;
                    vec3 ambient = around * (baseC.rgb * (1.0 - metallic) + fEnv * (1.0 - roughness * 0.5));
                    rgb = ambient + direct + vEmissive;
                }
                // 霧: 視点からの距離（正投影は奥行き）で霧の色へ寄せる。uFog = (始まり, 1 / 幅, 距離から引く長さ, 0 = 無い・1 = 直線の距離・
                // 2 = 水平の距離と高さの差の大きい方)。足す物は 0、掛ける物は 1 へ寄せる（霧の向こうでは、後ろの色を変えない）
                if (uFog.w > 0.5 && (flags & 64) == 0) {
                    vec3 d = uCameraPos.xyz - vWorldPos;
                    float away = uFog.w > 1.5 ? max(length(d.xz), abs(d.y)) : length(d) - uFog.z;
                    float ft = clamp((away - uFog.x) * uFog.y, 0.0, 1.0);
                    rgb = mix(rgb, (flags & 128) != 0 ? vec3(0.0) : (flags & 256) != 0 ? vec3(1.0) : uFogColor.xyz, ft * ft * (3.0 - 2.0 * ft));
                }
                fragColor = vec4(min(rgb, vec3(60000.0)) * alpha, alpha); // 半精度で無限大にしない
                // 足す物は後ろを隠さない。背景が透ける窓（uFogColor.w = 背景の不透明さ）では、光の強さの分だけ不透明にする（窓の後ろの物に重なって見える）
                if ((flags & 128) != 0) {
                    fragColor.a = min(max(fragColor.r, max(fragColor.g, fragColor.b)), 1.0) * (1.0 - uFogColor.w);
                }
            }
            """;

    /** 影の深さを書くフラグメントシェーダー（頂点は {@link #SCENE3D_VERTEX}）。深さを 3 成分へ 8 ビットずつ詰める。切り抜いた画素は書かない。 */
    public static final String SCENE3D_SHADOW_FRAGMENT = SCENE3D_PARAMS + """
            EF_LOC(2) in vec2 vUv;
            EF_LOC(3) in vec4 vBaseColor;
            EF_LOC(4) in vec4 vPbrFlags;
            EF_LOC(6) in vec3 vLightCutoff;

            EF_TEX2D(1, uBaseTex);

            EF_LOC(0) out vec4 fragColor;

            void main() {
                int flags = int(vPbrFlags.w + 0.5);
                float alpha = vBaseColor.a;
                if ((flags & 4) != 0) alpha *= texture(uBaseTex, (flags & 8) != 0 ? fract(vUv) : vUv).a;
                if (alpha < vLightCutoff.z) discard;
                vec3 d = fract(min(gl_FragCoord.z, 0.999999) * vec3(1.0, 255.0, 65025.0));
                fragColor = vec4(d.x - d.y / 255.0, d.y - d.z / 255.0, d.z, 1.0);
            }
            """;

    /** 仕上げのパスの定数（頂点・断片で同一）。 */
    private static String postParams() {
        return """
            EF_UBO(0, PassParams) {
                vec4 uDev;
                vec2 uView;
                float uOffset;
                float uThreshold;
                float uKnee;
                float uIntensity;
                int uMode;
                float uExposure;
                int uToneMap;
                vec4 uBackground;
                int uDisplay;
            };
            """;
    }

    /** 仕上げの全画面パス用の頂点シェーダー（{@link LayerShaderSources#TEX_VERT} と同じく {@code uDev} の矩形を 4 頂点の帯で塗る）。 */
    static String postVertex() {
        return "#define EF_HAS_PASS_PARAMS" + (char) 10 + postParams() + LayerShaderSources.TEX_VERT;
    }

    /**
     * 計算の値の HDR の面から表示の色を作る仕上げのパス。{@code uMode}: 0 = しきい値の取り出し付きで 1/2 へ縮小、1 = 1/2 へ縮小、2 = 2 倍へ拡大して {@code uAux}（同じ大きさの段）を足す、
     * 3 = 仕上げ（{@code uSrc} の HDR を背景に重ね、{@code uAux} のブルーム × 強さを足し、トーンマップと sRGB 化をする。どの場面も必ず 1 回通る）。タップは {@code DualKawase} の参照実装と同じ
     * （{@code Bloom3D} が同じ式の CPU 実装）。座標は描画先の画素の中心から求め、ソース側のテクスチャの行の向きと自然に揃う。
     */
    public static final String POST_FRAGMENT = postParams() + LINEAR + """
            EF_TEX2D(1, uSrc);
            EF_TEX2D(2, uAux);
            EF_LOC(0) out vec4 fragColor;

            vec4 tapSrc(vec2 p) {
                return texture(uSrc, p / vec2(textureSize(uSrc, 0)));
            }

            vec4 prefilter(vec4 c) {
                float br = max(c.r, max(c.g, c.b));
                float rq = clamp(br - uThreshold + uKnee, 0.0, 2.0 * uKnee);
                rq = rq * rq / (4.0 * uKnee + 1e-5);
                float w = max(max(rq, br - uThreshold) / max(br, 1e-5), 0.0);
                return c * w;
            }

            vec3 aces(vec3 x) {
                x = max(x, vec3(0.0));
                return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
            }

            // 線形 → sRGB（LinearColor.toSrgb と同じ式）
            vec3 efSrgb(vec3 c) {
                return mix(c * 12.92, 1.055 * pow(max(c, vec3(1e-6)), vec3(1.0 / 2.4)) - 0.055, step(vec3(0.0031308001), c));
            }

            void main() {
                vec2 p = gl_FragCoord.xy;
                float o = uOffset;
                if (uMode <= 1) {
                    vec2 c = p * 2.0;
                    vec4 t0 = tapSrc(c), t1 = tapSrc(c + vec2(-o, -o)), t2 = tapSrc(c + vec2(o, -o)),
                         t3 = tapSrc(c + vec2(-o, o)), t4 = tapSrc(c + vec2(o, o));
                    if (uMode == 0) {
                        t0 = prefilter(t0); t1 = prefilter(t1); t2 = prefilter(t2); t3 = prefilter(t3); t4 = prefilter(t4);
                    }
                    fragColor = (t0 * 4.0 + t1 + t2 + t3 + t4) / 8.0;
                } else if (uMode == 2) {
                    vec2 c = p * 0.5;
                    float q = o * 0.5;
                    vec4 s = (tapSrc(c + vec2(-o, 0.0)) + tapSrc(c + vec2(o, 0.0)) + tapSrc(c + vec2(0.0, -o)) + tapSrc(c + vec2(0.0, o))) * 2.0
                           + tapSrc(c + vec2(-q, -q)) + tapSrc(c + vec2(q, -q)) + tapSrc(c + vec2(-q, q)) + tapSrc(c + vec2(q, q));
                    fragColor = s / 12.0 + texelFetch(uAux, ivec2(int(floor(p.x)), int(floor(p.y))), 0);
                } else {
                    vec4 scene = texelFetch(uSrc, ivec2(int(floor(p.x)), int(floor(p.y))), 0);
                    vec4 b = texture(uAux, p / uView);
                    float under = 1.0 - scene.a;
                    float a = clamp(scene.a + uBackground.a * under + b.a * uIntensity, 0.0, 1.0);
                    vec3 rgb = scene.rgb + uBackground.rgb * under + b.rgb * uIntensity;
                    rgb = rgb / max(a, 1e-5);
                    if (uDisplay != 0 && uToneMap == 0 && uExposure == 1.0) {
                        fragColor = vec4(clamp(rgb, 0.0, 1.0) * a, a);
                    } else { // 倍率とトーンマップは線形の光の量に掛ける
                        rgb = (uDisplay != 0 ? efLinear(max(rgb, vec3(0.0))) : rgb) * uExposure;
                        rgb = uToneMap == 1 ? aces(rgb) : clamp(rgb, 0.0, 1.0);
                        fragColor = vec4(efSrgb(rgb) * a, a);
                    }
                }
            }
            """;
}
