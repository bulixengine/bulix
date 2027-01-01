package io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources;

import io.github.bulixengine.spi.gpu.description.Glsl;

/**
 * 3D（モード A）と仕上げのパス（ブルーム・トーンマップ）の GLSL の源。{@link ShaderSources} から分けた（BX-242）。版の行は付けない（{@code Glsl} が API ごとの前置きを付ける）。
 */
final class Scene3DShaderSources {
    private Scene3DShaderSources() {}

    /** 表示の値 → 線形の光の量（{@code LinearColor.fromSrgb} と同じ式）。 */
    private static final String LINEAR = """
            vec3 efLinear(vec3 c) {
                return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(vec3(0.040450001), c));
            }
            """;

    /**
     * 3D のシェーダーで同じ定数。前から、どの種類も使うもの・描く命令ごとの設定・頂点の光を使う種類（{@code EF_PLAIN} の後ろ）のもの・面の向きを使う種類
     * （{@code EF_LIT}）だけのもの（{@link Scene3DPrograms} が、種類ごとに要る所までを塊にする）。{@code uFlags} は {@code MaterialDesc#flags} の印。
     */
    private static final String SCENE3D_PARAMS = """
            EF_UBO(0, PassParams) {
                mat4 uViewProj;
                vec4 uCameraPos;
                vec4 uFog;
                vec4 uFogColor;
                int uDisplay;
                int uFlags;
                float uCutoff;
                int uSkinBase;
            #if !defined(EF_DEPTH) && !defined(EF_PLAIN)
                vec4 uAmbientColor;
                vec4 uBlockLight;
            #endif
            #ifdef EF_LIT
                vec4 uLightDir; // w は、主ライトが光を出しているか
                vec4 uLightColor;
                vec4 uShadow[3];
                vec4 uShadowInfo;
                vec4 uExtra[24];
                int uExtraCount;
            #endif
            };

            const int TEXTURED = 1, REPEAT = 2, PREMULTIPLIED = 4, MIPMAPS = 8, BLENDED = 16, NO_FOG = 32, ADDITIVE = 64, MULTIPLY = 128,
                    EMISSIVE_VERTEX_COLORS = 256, LIGHT_MAP = 512, SHADED = 1024;
            """;

    /** 頂点から画素へ渡す値（{@code way} は out か in）。その種類が使うものだけを、1 本に 4 成分まで詰めて渡す。 */
    private static String link(String way) {
        return """
            #ifdef EF_DEPTH
            EF_LOC(0) EF_WAY vec3 vUvAlpha;
            #else
            EF_LOC(0) EF_WAY vec4 vBaseColor;
            #if defined(EF_PLAIN)
            EF_LOC(1) EF_WAY vec3 vPosSky;
            EF_LOC(2) EF_WAY vec2 vUvBlock;
            #else
            EF_LOC(1) EF_WAY vec4 vPosSky;      // ワールドの位置と、空の光の届く割合
            EF_LOC(2) EF_WAY vec4 vUvBlock;     // uv と、ブロックの光の届く割合、金属らしさ
            #if defined(EF_LIT)
            EF_LOC(3) EF_WAY vec4 vGlow;        // 光る色と、粗さ
            EF_LOC(4) EF_WAY vec4 vNormShadow;  // 法線と、影を受けるか
            #elif defined(EF_GLOW)
            EF_LOC(3) EF_WAY vec3 vGlow;
            #endif
            #endif
            #endif
            """.replace("EF_WAY", way);
    }

    /**
     * 3D のインスタンスの頂点シェーダー（1 つの源から、{@link Scene3DPrograms} が、種類（{@code EF_}＋{@link Scene3DKind}）と {@code EF_SKIN} の有無で作り分ける。
     * 入力の {@code aNorm} と {@code aLight} は、使う種類だけに前から足す）。位置は、どの種類でも 1 ビットも違わない（{@code invariant}）: 別の種類の材質で同じ形を重ねて、同じ奥行きの所だけを描ける。
     */
    public static final String SCENE3D_VERTEX = SCENE3D_PARAMS + LINEAR + """
            EF_LOC(0) in vec3 aPos;
            EF_LOC(2) in vec2 aUv;
            EF_LOC(3) in vec4 aColor;
            EF_INSTANCE_INPUT;

            EF_TBO_F(8, uInstanceTboF);
            EF_TBO_I(9, uInstanceTboI);

            """ + link("out") + """
            invariant gl_Position;

            // 色を計算の値にする（WorkingColor.channel と同じ式）: 線形の光の量か、uDisplay なら表示の値のまま。この後の補間・照明・重ねはどちらでも
            // 同じ式で、表示の色へ戻すのは最後のパス（POST_FRAGMENT）だけ
            vec3 efWork(vec3 c) { return uDisplay != 0 ? c : efLinear(c); }

            #ifdef EF_LIT
            // 八面体に写して 16 ビット 2 つに詰めた向き（長さは 1 とは限らない）。PackedNormal.read と同じ式。変えるときは両方を直す
            vec3 efNormal(vec2 two) {
                vec2 e = (floor(two * 65535.0 + 0.5) - 32767.0) / 32767.0;
                vec3 n = vec3(e, 1.0 - abs(e.x) - abs(e.y));
                float fold = max(-n.z, 0.0);
                n.x += n.x >= 0.0 ? -fold : fold;
                n.y += n.y >= 0.0 ? -fold : fold;
                return n;
            }
            #endif

            #ifdef EF_SKIN
            EF_TBO_I(10, uSkin);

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
            #endif

            void main() {
                int row = EF_DRAW_INSTANCE * 8;
                mat4 model = mat4(EF_REC_V4(uInstanceTboF, row), EF_REC_V4(uInstanceTboF, row + 1), EF_REC_V4(uInstanceTboF, row + 2),
                    EF_REC_V4(uInstanceTboF, row + 3));
                ivec4 look = EF_REC_I4(uInstanceTboI, row + 7); // 基本色・表面・光る色・骨の行列の最初の行（InstancedBatcher.writeInstances）

                vec3 pos = aPos;
            #ifdef EF_LIT
                vec3 norm = efNormal(aNorm);
            #else
                vec3 norm = vec3(0.0); // 使わない
            #endif
            #ifdef EF_SKIN
                if (look.w > 0) efSkin(look.w, pos, norm);
            #endif
                vec4 worldPos = model * vec4(pos, 1.0);
                gl_Position = uViewProj * worldPos;

                float alpha = float((look.x >> 24) & 0xFF) / 255.0 * aColor.a;
            #ifdef EF_DEPTH
                vUvAlpha = vec3(aUv, alpha);
            #else
                vec3 tint = efWork(aColor.rgb);
                vec3 base = vec3(float((look.x >> 16) & 0xFF) / 255.0, float((look.x >> 8) & 0xFF) / 255.0, float(look.x & 0xFF) / 255.0);
                vBaseColor = vec4(efWork(base) * tint, alpha);
                vPosSky.xyz = worldPos.xyz;
                vUvBlock.xy = aUv;
            #ifndef EF_PLAIN
                vPosSky.w = aLight.x;
                vUvBlock.z = aLight.y;
                vUvBlock.w = float(look.y & 0xFF) / 255.0;
            #endif
            #if defined(EF_GLOW) || defined(EF_LIT)
                vec3 glow = vec3(float((look.z >> 16) & 0xFF) / 255.0, float((look.z >> 8) & 0xFF) / 255.0, float(look.z & 0xFF) / 255.0);
                glow = efWork(glow) * ((float((look.z >> 24) & 0xFF) / 255.0) * 4.0);
                if ((uFlags & EMISSIVE_VERTEX_COLORS) != 0) glow *= tint;
                vGlow.rgb = glow;
            #endif
            #ifdef EF_LIT
                vGlow.w = float((look.y >> 8) & 0xFF) / 255.0;
                vec4 t4 = EF_REC_V4(uInstanceTboF, row + 4), t5 = EF_REC_V4(uInstanceTboF, row + 5), t6 = EF_REC_V4(uInstanceTboF, row + 6);
                mat3 normalMat = mat3(t4.xyz, vec3(t4.w, t5.xy), vec3(t5.zw, t6.x));
                vNormShadow = vec4(normalize(normalMat * norm), float((look.y >> 16) & 1));
            #endif
            #endif
            }
            """;

    /** 3D の画素のシェーダー（種類 {@code EF_}＋{@link Scene3DKind} ごとに作り分ける）。 */
    public static final String SCENE3D_FRAGMENT = SCENE3D_PARAMS + link("in") + """
            EF_TEX2D(1, uBaseTex);

            EF_LOC(0) out vec4 fragColor;

            #ifndef EF_PLAIN
            EF_TEX2D(2, uLightMap);

            // 頂点の光（x = 空、y = ブロック）で引く光の表。横がブロックの光、縦が空の光で、0 と 1 は端の画素の中心。Texture3D.sampleLight と同じ式
            vec3 efLightMap(vec2 light) {
                vec2 size = vec2(textureSize(uLightMap, 0));
                return textureLod(uLightMap, (light.yx * (size - 1.0) + 0.5) / size, 0.0).rgb;
            }
            #endif

            #ifdef EF_LIT
            EF_TEX2D(3, uShadowMap);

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
                vec4 p = vec4(vPosSky.xyz + N * (uShadowInfo.y * 2.5 * sqrt(max(1.0 - ndl * ndl, 0.0))), 1.0);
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
            #endif

            void main() {
                vec4 baseC = vBaseColor;
                if ((uFlags & TEXTURED) != 0) {
                    // ベースカラー画像（非事前乗算。読むと計算の値になる形式で置いてある）を基本色に掛ける。Texture3D.sample と同じ式
                    vec2 uv = (uFlags & REPEAT) != 0 ? fract(vUvBlock.xy) : vUvBlock.xy;
                    // 縮小した段は、fract の継ぎ目で細かさの見積もりが跳ばないよう、繰り返す前の座標の傾きで選ぶ
                    vec4 texel = (uFlags & MIPMAPS) != 0 ? textureGrad(uBaseTex, uv, dFdx(vUvBlock.xy), dFdy(vUvBlock.xy)) : texture(uBaseTex, uv);
                    if ((uFlags & PREMULTIPLIED) != 0) texel.rgb /= max(texel.a, 0.001); // 文書の部分木を貼った板の絵は事前乗算
                    baseC *= texel;
                }
                float alpha = baseC.a;
                if (alpha < uCutoff) discard;
                if ((uFlags & BLENDED) == 0) alpha = 1.0;
                vec3 rgb = baseC.rgb;
            #ifndef EF_PLAIN
                vec2 light = vec2(vPosSky.w, vUvBlock.z); // 頂点の光: x = 空の光の届く割合、y = ブロックの光の届く割合
            #ifdef EF_LIT
                const bool shaded = true;
                vec3 direct = vec3(0.0);
            #else
                bool shaded = (uFlags & SHADED) != 0; // 照明を受ける材質か（受けない材質は、光の表と光る色だけ）
            #endif
                if (shaded) {
                    // Cook-Torrance（GGX 法線分布・Smith 相関の可視性・Schlick のフレネル）。
                    // 明るさは「白い拡散面に光量 1 を当てると基本色になる」基準（BRDF に π を掛けて戻す）。
                    // ソフトウェア版（Scene3DShader）と同じ式。変えるときは両方を直す。
                    float metallic = vUvBlock.w;
                    vec3 f0 = mix(vec3(0.04), baseC.rgb, metallic);
            #ifdef EF_LIT
                    vec3 N = normalize(vNormShadow.xyz);
                    if (!gl_FrontFacing) N = -N;
                    vec3 V = normalize(uCameraPos.xyz - vPosSky.xyz);
                    float ndv = max(dot(N, V), 1e-4);
                    float roughness = clamp(vGlow.w, 0.05, 1.0);
                    float a2 = roughness * roughness * roughness * roughness;
                    if (uLightDir.w > 0.5) { // 主ライトと環境光は、空の光の届く割合だけ届く
                        vec3 sun = normalize(-uLightDir.xyz);
                        float reach = light.x, facing = dot(N, sun);
                        if (uShadowInfo.x > 0.5 && vNormShadow.w > 0.5 && facing > 0.0) reach *= efShadow(N, facing);
                        direct = efDirect(N, V, sun, uLightColor.xyz * reach, baseC.rgb, metallic, a2, f0, ndv);
                    }
                    // 追加ライト（ポイント / スポット）: 逆二乗減衰に範囲の窓、スポットは縁を smoothstep
                    for (int i = 0; i < uExtraCount; i++) {
                        vec4 la = uExtra[i * 3];
                        vec4 lb = uExtra[i * 3 + 1];
                        vec4 lc = uExtra[i * 3 + 2];
                        vec3 toL = la.xyz - vPosSky.xyz;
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
            #else
                    float roughness = 1.0; // 粗さが 1 なら、下の環境光の鏡面は見る向きに依らない（MaterialDesc.kind）
                    vec3 fEnv = f0;
            #endif
                    rgb = baseC.rgb * (1.0 - metallic) + fEnv * (1.0 - roughness * 0.5);
                }
                // 周りの光は、影を調べ終えてから求める（先に求めて持ち続けると、影のある場面が約 2% 遅くなる）
                rgb *= (uFlags & LIGHT_MAP) != 0 ? efLightMap(light) : shaded ? uAmbientColor.xyz * light.x + uBlockLight.xyz * light.y : vec3(1.0);
            #if defined(EF_LIT)
                rgb = rgb + direct + vGlow.rgb;
            #elif defined(EF_GLOW)
                rgb += vGlow;
            #endif
            #endif
                // 霧: 視点からの距離（正投影は奥行き）で霧の色へ寄せる。uFog = (始まり, 1 / 幅, 距離から引く長さ, 0 = 無い・1 = 直線の距離・
                // 2 = 水平の距離と高さの差の大きい方)。足す物は 0、掛ける物は 1 へ寄せる（霧の向こうでは、後ろの色を変えない）
                if (uFog.w > 0.5 && (uFlags & NO_FOG) == 0) {
                    vec3 d = uCameraPos.xyz - vPosSky.xyz;
                    float away = uFog.w > 1.5 ? max(length(d.xz), abs(d.y)) : length(d) - uFog.z;
                    float ft = clamp((away - uFog.x) * uFog.y, 0.0, 1.0);
                    rgb = mix(rgb, (uFlags & ADDITIVE) != 0 ? vec3(0.0) : (uFlags & MULTIPLY) != 0 ? vec3(1.0) : uFogColor.xyz, ft * ft * (3.0 - 2.0 * ft));
                }
                fragColor = vec4(min(rgb, vec3(60000.0)) * alpha, alpha); // 半精度で無限大にしない
                // 足す物は後ろを隠さない。背景が透ける窓（uFogColor.w = 背景の不透明さ）では、光の強さの分だけ不透明にする（窓の後ろの物に重なって見える）
                if ((uFlags & ADDITIVE) != 0) {
                    fragColor.a = min(max(fragColor.r, max(fragColor.g, fragColor.b)), 1.0) * (1.0 - uFogColor.w);
                }
            }
            """;

    /** 影の深さを書く画素のシェーダー（{@code EF_DEPTH}）。深さを 3 成分へ 8 ビットずつ詰める。切り抜いた画素は書かない。 */
    public static final String SCENE3D_DEPTH_FRAGMENT = SCENE3D_PARAMS + link("in") + """
            EF_TEX2D(1, uBaseTex);

            EF_LOC(0) out vec4 fragColor;

            void main() {
                float alpha = vUvAlpha.z;
                if ((uFlags & TEXTURED) != 0) alpha *= texture(uBaseTex, (uFlags & REPEAT) != 0 ? fract(vUvAlpha.xy) : vUvAlpha.xy).a;
                if (alpha < uCutoff) discard;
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
