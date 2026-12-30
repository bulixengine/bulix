package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 失敗を注入する GL の偽物（M6a-14）: 作った物と消した回数・今の結び付けと状態を数え、{@link #failAt} 番目の呼び出しで投げる。
 * 物を作る呼び出しは何も作らずに投げ（番号を受け取れない）、それ以外（結ぶ・消す・設定する）は済ませてから投げる: 失敗した呼び出しをもう 1 度
 * 出さなくても、残る物 0・結び付けの差 0・消した回数 1 になる形だけを正しいとする。
 */
final class FaultyGl implements InvocationHandler {
    /** 注入した失敗。 */
    static final class Injected extends RuntimeException {
        Injected(String call) { super(call); }
    }

    /** 作った物（{@code 種類:番号}）→ 消した回数。 */
    final Map<String, Integer> made = new LinkedHashMap<>();
    /** 今の結び付けと状態（ホストが置いた値で始める）。 */
    final Map<String, Object> state = new TreeMap<>();
    private final Map<String, Object> host;
    /** 作っていない物を消した・もう無い物を結んだ呼び出し。 */
    final List<String> misuse = new ArrayList<>();
    /** 投げる呼び出しの番号（1 から。0 なら投げない）と、今までに数えた呼び出し。 */
    int failAt, calls;
    /** 関数の名前 → 呼んだ回数。 */
    final Map<String, Integer> counts = new TreeMap<>();
    String failedCall;
    /** ドライバの名乗り（{@code GL_RENDERER}）。 */
    String renderer = "";
    /** 呼び出しのたびに名前を受け取る見張り（番の外の呼び出しを数える）。 */
    java.util.function.Consumer<String> watch = c -> { };
    private final boolean persistent, guest;
    private int next = 1000;

    final GlApi api = (GlApi) Proxy.newProxyInstance(GlApi.class.getClassLoader(), new Class<?>[]{GlApi.class}, this);

    /**
     * @param persistent 永続マップの使えるコンテキストか
     * @param guest      ホストのコンテキストに相乗りするか（ホストの置いた結び付けと状態で始める。偽なら作ったばかりのコンテキスト）
     */
    FaultyGl(boolean persistent, boolean guest) {
        this.persistent = persistent;
        this.guest = guest;
        for (int[] d : DEFAULT_ON) state.put("enabled." + d[0], true);
        state.putAll(Map.of("polygonMode", List.of(GL_FILL, GL_FILL), "depthRange", List.of(0f, 1f), "blendEquation", List.of(GL_FUNC_ADD, GL_FUNC_ADD),
                "clipControl", List.of(GL_LOWER_LEFT, GL_NEGATIVE_ONE_TO_ONE), "uniformRange", List.of(0L, 0L)));
        if (guest) placeHostState();
        else state.putAll(Map.of("activeTexture", GL_TEXTURE0, "blendFunc", List.of(1, 0, 1, 0), "depthFunc", 0x201, "depthMask", true, "clearDepth", 1f,
                "cullFace", GL_BACK, "frontFace", GL_CCW, "clearColor", List.of(0f, 0f, 0f, 0f), "colorMask", List.of(true, true, true, true)));
        state.putIfAbsent("attribute." + GlSharedProgram.BASE_INSTANCE, List.of(0, 0, 0, Float.floatToRawIntBits(1f)));
        state.putIfAbsent("viewport", List.of(0f, 0f, 8f, 8f));
        state.putIfAbsent("scissor", List.of(0, 0, 8, 8));
        host = new TreeMap<>(state);
    }

    private void placeHostState() {
        state.put("activeTexture", GL_TEXTURE0 + 3);
        state.put("texture." + GL_TEXTURE_2D + "." + (GL_TEXTURE0 + 3), 31);
        for (int u = 0; u < 32; u++) {
            if (u != 3) state.put("texture." + GL_TEXTURE_2D + "." + (GL_TEXTURE0 + u), 40 + u);
            state.put("texture." + GL_TEXTURE_BUFFER + "." + (GL_TEXTURE0 + u), 50 + u);
        }
        state.put("buffer." + GL_ARRAY_BUFFER, 11);
        state.put("buffer." + GL_UNIFORM_BUFFER, 12);
        state.put("bufferBase." + GL_UNIFORM_BUFFER + ".0", 13);
        state.put("vertexArray", 14);
        state.put("elements.14", 15);
        state.put("framebuffer." + GL_READ_FRAMEBUFFER, 16);
        state.put("framebuffer." + GL_DRAW_FRAMEBUFFER, 17);
        state.put("renderbuffer", 18);
        state.put("program", 19);
        state.put("blendFunc", List.of(1, 2, 3, 4));
        state.put("depthFunc", 5);
        state.put("depthMask", false);
        state.put("clearDepth", 0.25f);
        state.put("cullFace", 6);
        state.put("frontFace", 7);
        state.put("polygonOffset", List.of(1.5f, -2f));
        state.put("attribute." + GlSharedProgram.BASE_INSTANCE, List.of(7, 8, 9, 10));
        state.put("clearColor", List.of(0.1f, 0.2f, 0.3f, 0.4f));
        state.put("colorMask", List.of(true, false, true, false));
        for (int[] s : NEUTRAL) state.put("enabled." + s[0], s[1] == 0);
        for (int p : TRANSFERS) state.put("pixelStore." + p, 3);
        state.put("buffer." + GL_PIXEL_UNPACK_BUFFER, 21);
        state.put("buffer." + GL_PIXEL_PACK_BUFFER, 22);
        state.put("buffer." + GL_QUERY_BUFFER, 23);
        state.put("polygonMode", List.of(0x1B01, 0x1B00)); // 表は線、裏は点
        state.put("depthRange", List.of(1f, 0.25f));
        state.put("blendEquation", List.of(0x800A, 0x800B));
        if (persistent) state.put("clipControl", List.of(0x8CA2, 0x935F)); // 左上原点・0 から 1（GL 4.5）
        state.put("uniformRange", List.of(256L, 512L));
        for (int u = 0; u < 32; u++) state.put("sampler." + u, 60 + u);
        state.put("viewport", List.of(persistent ? 1.5f : 1f, 2f, 3f, 4f)); // 端数のある視野は GL 4.1 から
        state.put("scissor", List.of(5, 6, 7, 8));
        for (int cap : new int[]{GL_SCISSOR_TEST, GL_BLEND, GL_DEPTH_TEST, GL_CULL_FACE, GL_POLYGON_OFFSET_FILL}) state.put("enabled." + cap, cap != GL_BLEND);
        // 1 番の描画先・視野に、0 番と違う値（番号の無い関数で書くと消える）
        state.put("enabled." + GL_BLEND + ".1", true);
        state.put("colorMask.1", List.of(false, true, false, true));
        if (persistent) state.putAll(Map.of("enabled." + GL_SCISSOR_TEST + ".1", false, "viewport.1", List.of(9f, 8f, 7f, 6f), "scissor.1", List.of(9, 8, 7, 6),
                "depthRange.1", List.of(0.5f, 0.75f), "blendFunc.1", List.of(5, 6, 7, 8), "blendEquation.1", List.of(0x8007, 0x8008)));
        for (int p : new int[]{GL_UNPACK_ALIGNMENT, GL_PACK_ALIGNMENT}) state.put("pixelStore." + p, 8);
        for (int p : new int[]{GL_UNPACK_ROW_LENGTH, GL_PACK_ROW_LENGTH}) state.put("pixelStore." + p, 9);
    }

    /** エンジンの命令が既定のままだと見なす切り替え（名前、既定が入なら 1）と、画素の転送。 */
    private static final int[][] NEUTRAL = {{GL_STENCIL_TEST, 0}, {GL_COLOR_LOGIC_OP, 0}, {GL_RASTERIZER_DISCARD, 0}, {GL_DEPTH_CLAMP, 0},
            {GL_FRAMEBUFFER_SRGB, 0}, {GL_POLYGON_SMOOTH, 0}, {GL_SAMPLE_ALPHA_TO_COVERAGE, 0}, {GL_SAMPLE_ALPHA_TO_ONE, 0}, {GL_SAMPLE_COVERAGE, 0},
            {GL_SAMPLE_MASK, 0}, {GL_PRIMITIVE_RESTART, 0}, {GL_CLIP_DISTANCE0, 0}, {GL_CLIP_DISTANCE0 + 7, 0}, {GL_ALPHA_TEST, 0},
            {GL_MULTISAMPLE, 1}, {GL_DITHER, 1}};
    private static final int[][] DEFAULT_ON = {{GL_MULTISAMPLE}, {GL_DITHER}};
    private static final int[] TRANSFERS = {GL_UNPACK_SWAP_BYTES, GL_UNPACK_SKIP_ROWS, GL_UNPACK_SKIP_PIXELS, GL_PACK_SWAP_BYTES, GL_PACK_SKIP_ROWS, GL_PACK_SKIP_PIXELS};

    /** 描く・消す・写す・送る・読む命令を出した時点で、結果を変えるホストの状態が残っていないか。 */
    private void checkNeutral(String call) {
        for (int[] s : NEUTRAL) if ((boolean) state.getOrDefault("enabled." + s[0], false) != (s[1] != 0)) misuse.add(call + ": ホストの切り替えが残る 0x" + Integer.toHexString(s[0]));
        for (int p : TRANSFERS) if (!state.getOrDefault("pixelStore." + p, 0).equals(0)) misuse.add(call + ": ホストの転送が残る 0x" + Integer.toHexString(p));
        for (int b : new int[]{GL_PIXEL_UNPACK_BUFFER, GL_PIXEL_PACK_BUFFER}) if (!isZero(state.get("buffer." + b))) misuse.add(call + ": 画素のバッファが残る");
        if (!state.get("polygonMode").equals(List.of(GL_FILL, GL_FILL)) || !state.get("depthRange").equals(List.of(0f, 1f))
                || !state.get("blendEquation").equals(List.of(GL_FUNC_ADD, GL_FUNC_ADD))
                || !state.get("clipControl").equals(List.of(GL_LOWER_LEFT, GL_NEGATIVE_ONE_TO_ONE))) {
            misuse.add(call + ": ホストの描き方が残る");
        }
        for (int u = 0; u < 32; u++) {
            if (u == 3) continue; // ホストの今のユニット: 送る・作る間に結ぶだけで、ここからは引かない
            if ((int) state.getOrDefault("texture." + GL_TEXTURE_2D + "." + (GL_TEXTURE0 + u), 0) >= 1000 && !isZero(state.get("sampler." + u)) && call.startsWith("glDraw")) {
                misuse.add(call + ": ホストのサンプラーが残る " + u);
            }
        }
    }

    /** 番号の無い関数で書いた値: 全ての番号へ書く（その版に番号があるときだけ）。 */
    private void all(String key, Object value, boolean indexed) {
        state.put(key, value);
        if (indexed) state.put(key + ".1", value);
    }

    private static List<Object> tail(Object[] a) { return List.of(a).subList(1, a.length); }

    /** 残った物・2 度以上消した物・使い方の誤りが無いことを確かめる。 */
    void assertNothingLeft(String when) {
        List<String> wrong = new ArrayList<>(misuse);
        made.forEach((thing, deletes) -> {
            if (deletes != 1) wrong.add(thing + " を消した回数 " + deletes);
        });
        assertEquals(List.of(), wrong, when);
    }

    /** 結び付けと状態がホストの置いた値のままであることを確かめる。 */
    void assertHostState(String when) {
        List<String> wrong = new ArrayList<>();
        TreeMap<String, Object> all = new TreeMap<>(state);
        host.forEach(all::putIfAbsent);
        for (String k : all.keySet()) {
            Object was = host.get(k), now = state.get(k);
            if (k.startsWith("elements.") && !k.equals("elements.14")) continue; // エンジンの頂点の配列が持つ結び付け
            if (!(was == null ? isZero(now) : was.equals(now))) wrong.add(k + ": " + was + " → " + now);
        }
        assertEquals(List.of(), wrong, when);
    }

    private static boolean isZero(Object v) {
        return v == null || v.equals(0) || v.equals(false);
    }

    @Override
    public Object invoke(Object proxy, Method m, Object[] args) {
        String name = m.getName();
        switch (name) {
            case "version" -> { return persistent || (int) args[0] < 4; } // 4.6 か 3.3
            case "extension" -> { return false; }
            case "toString" -> { return "FaultyGl"; }
            case "hashCode" -> { return System.identityHashCode(this); }
            case "equals" -> { return proxy == args[0]; }
            default -> { }
        }
        counts.merge(name, 1, Integer::sum);
        boolean makes = name.startsWith("glGen") || name.startsWith("glCreate") || name.equals("glFenceSync") || name.equals("glMapBufferRange");
        Object[] r = new Object[1];
        step(name + (args == null ? "()" : Arrays.toString(args)), makes, () -> r[0] = run(name, args, m.getReturnType()));
        return r[0];
    }

    /** 呼び出し 1 つ（窓の口も同じ番号で数える）: 番が来たら投げる。{@code makes} なら何もせずに、そうでなければ済ませてから。 */
    void step(String call, boolean makes, Runnable does) {
        watch.accept(call);
        boolean fails = ++calls == failAt;
        if (fails) failedCall = call;
        if (!fails || !makes) does.run();
        if (fails) throw new Injected(call);
    }

    private Object run(String name, Object[] a, Class<?> type) {
        if (guest && (name.startsWith("glDraw") || Set.of("glClear", "glBlitFramebuffer", "glTexSubImage2D", "glReadPixels").contains(name)
                || name.equals("glTexImage2D") && a[8] != null)) checkNeutral(name);
        if (guest && name.equals("glTexImage2D") && !isZero(state.get("buffer." + GL_PIXEL_UNPACK_BUFFER))) misuse.add("ホストのバッファから画素を読んだ");
        if (guest && name.startsWith("glGetQueryObject") && !isZero(state.get("buffer." + GL_QUERY_BUFFER))) misuse.add("問い合わせの結果をホストのバッファへ書いた");
        if (name.startsWith("glGen")) return make(name.substring(5));
        switch (name) {
            case "glCreateShader" -> { return make("Shader"); }
            case "glCreateProgram" -> { return make("Program"); }
            case "glFenceSync" -> { return (long) make("Sync"); }
            case "glDeleteShader" -> delete("Shader", a[0]);
            case "glDeleteProgram" -> delete("Program", a[0]);
            case "glDeleteSync" -> delete("Sync", a[0]);
            case "glDeleteTextures", "glDeleteBuffers", "glDeleteFramebuffers", "glDeleteRenderbuffers", "glDeleteVertexArrays", "glDeleteQueries" ->
                    delete(name.substring(8), a[0]);
            case "glMapBufferRange" -> { return ByteBuffer.allocateDirect((int) (long) (Long) a[2]).order(ByteOrder.nativeOrder()); }
            case "glUnmapBuffer" -> { return true; }
            case "glCheckFramebufferStatus" -> { return GL_FRAMEBUFFER_COMPLETE; }
            case "glGetShaderi", "glGetProgrami" -> { return 1; }
            case "glClientWaitSync" -> { return 0x911A; } // GL_ALREADY_SIGNALED
            case "glGetUniformLocation", "glGetUniformBlockIndex" -> { return 0; }
            case "glActiveTexture" -> state.put("activeTexture", a[0]);
            case "glBindTexture" -> bind("texture." + a[0] + "." + state.get("activeTexture"), "Textures", a[1]);
            case "glBindBuffer" -> bind((int) a[0] == GL_ELEMENT_ARRAY_BUFFER ? "elements." + state.get("vertexArray") : "buffer." + a[0], "Buffers", a[1]);
            case "glBindBufferBase" -> {
                bind("bufferBase." + a[0] + "." + a[1], "Buffers", a[2]);
                bind("buffer." + a[0], "Buffers", a[2]);
                state.put("uniformRange", List.of(0L, 0L));
            }
            case "glBindBufferRange" -> {
                bind("bufferBase." + a[0] + "." + a[1], "Buffers", a[2]);
                bind("buffer." + a[0], "Buffers", a[2]);
                state.put("uniformRange", List.of(a[3], a[4]));
            }
            case "glGetInteger64i" -> { return ((List<?>) state.get("uniformRange")).get((int) a[0] == GL_UNIFORM_BUFFER_START ? 0 : 1); }
            case "glGetQueryi" -> { return 64; }
            case "glGetString" -> { return renderer; }
            case "glBindSampler" -> state.put("sampler." + a[0], a[1]);
            case "glEnablei", "glDisablei" -> state.put("enabled." + a[0] + ((int) a[1] == 0 ? "" : "." + a[1]), name.equals("glEnablei"));
            case "glViewportIndexedf" -> state.put("viewport", tail(a));
            case "glScissorIndexed" -> state.put("scissor", tail(a));
            case "glDepthRange", "glDepthRangeIndexed" -> {
                int o = a.length - 2;
                List<Object> v = List.of((float) (double) (Double) a[o], (float) (double) (Double) a[o + 1]);
                if (o == 0) all("depthRange", v, persistent);
                else state.put("depthRange", v);
            }
            case "glColorMaski" -> state.put("colorMask", tail(a));
            case "glBlendFuncSeparatei" -> state.put("blendFunc", tail(a));
            case "glBlendEquationSeparatei" -> state.put("blendEquation", tail(a));
            case "glBlendEquationSeparate" -> all("blendEquation", List.of(a), persistent);
            case "glClipControl" -> state.put("clipControl", List.of(a));
            case "glPolygonMode" -> {
                List<?> v = (List<?>) state.get("polygonMode");
                state.put("polygonMode", List.of((int) a[0] == GL_BACK ? v.get(0) : a[1], (int) a[0] == GL_FRONT ? v.get(1) : a[1]));
            }
            case "glBindFramebuffer" -> {
                if ((int) a[0] != GL_DRAW_FRAMEBUFFER) bind("framebuffer." + GL_READ_FRAMEBUFFER, "Framebuffers", a[1]);
                if ((int) a[0] != GL_READ_FRAMEBUFFER) bind("framebuffer." + GL_DRAW_FRAMEBUFFER, "Framebuffers", a[1]);
            }
            case "glBindRenderbuffer" -> bind("renderbuffer", "Renderbuffers", a[1]);
            case "glBindVertexArray" -> bind("vertexArray", "VertexArrays", a[0]);
            case "glUseProgram" -> bind("program", "Program", a[0]);
            case "glEnable", "glDisable" -> all("enabled." + a[0], name.equals("glEnable"), (int) a[0] == GL_BLEND || (int) a[0] == GL_SCISSOR_TEST && persistent);
            case "glIsEnabled" -> { return state.getOrDefault("enabled." + a[0], false); }
            case "glPixelStorei" -> state.put("pixelStore." + a[0], a[1]);
            case "glViewport" -> all("viewport", List.of((float) (int) a[0], (float) (int) a[1], (float) (int) a[2], (float) (int) a[3]), persistent);
            case "glScissor" -> all("scissor", List.of(a), persistent);
            case "glClearColor" -> state.put("clearColor", List.of(a));
            case "glClearDepth" -> state.put("clearDepth", (float) (double) (Double) a[0]);
            case "glDepthMask" -> state.put("depthMask", a[0]);
            case "glDepthFunc" -> state.put("depthFunc", a[0]);
            case "glCullFace" -> state.put("cullFace", a[0]);
            case "glFrontFace" -> state.put("frontFace", a[0]);
            case "glPolygonOffset" -> state.put("polygonOffset", List.of(a));
            case "glVertexAttribI4i" -> state.put("attribute." + a[0], tail(a));
            case "glGetVertexAttribIiv" -> copy("attribute." + a[0], a[2]);
            case "glBlendFuncSeparate" -> all("blendFunc", List.of(a), persistent);
            case "glGetInteger" -> { return integer((int) a[0]); }
            case "glGetIntegeri" -> { return state.getOrDefault("bufferBase." + GL_UNIFORM_BUFFER + "." + a[1], 0); }
            case "glGetBoolean" -> { return state.get("depthMask"); }
            case "glGetIntegerv" -> copy((int) a[0] == GL_POLYGON_MODE ? "polygonMode" : "scissor", a[1]);
            case "glGetFloatv" -> {
                float[] out = (float[]) a[1];
                switch ((int) a[0]) {
                    case GL_DEPTH_CLEAR_VALUE -> out[0] = (float) state.get("clearDepth");
                    case GL_POLYGON_OFFSET_FACTOR -> out[0] = (float) ((List<?>) state.get("polygonOffset")).get(0);
                    case GL_POLYGON_OFFSET_UNITS -> out[0] = (float) ((List<?>) state.get("polygonOffset")).get(1);
                    case GL_VIEWPORT -> copy("viewport", out);
                    case GL_DEPTH_RANGE -> copy("depthRange", out);
                    default -> copy("clearColor", out);
                }
            }
            case "glGetBooleanv" -> copy("colorMask", a[1]);
            default -> { }
        }
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == boolean.class) return false;
        return type == String.class ? "" : null;
    }

    private void copy(String key, Object out) {
        List<?> v = (List<?>) state.get(key);
        for (int i = 0; i < v.size(); i++) Array.set(out, i, v.get(i));
    }

    private int integer(int pname) {
        String key = switch (pname) {
            case GL_MAX_TEXTURE_SIZE -> { yield null; }
            case GL_CONTEXT_PROFILE_MASK -> { yield null; }
            case GL_PIXEL_UNPACK_BUFFER_BINDING -> "buffer." + GL_PIXEL_UNPACK_BUFFER;
            case GL_PIXEL_PACK_BUFFER_BINDING -> "buffer." + GL_PIXEL_PACK_BUFFER;
            case GL_QUERY_BUFFER_BINDING -> "buffer." + GL_QUERY_BUFFER;
            case GL_SAMPLER_BINDING -> "sampler." + ((int) state.get("activeTexture") - GL_TEXTURE0);
            case GL_CLIP_ORIGIN, GL_CLIP_DEPTH_MODE -> "clipControl";
            case GL_BLEND_EQUATION_RGB, GL_BLEND_EQUATION_ALPHA -> "blendEquation";
            case GL_UNPACK_SWAP_BYTES, GL_UNPACK_SKIP_ROWS, GL_UNPACK_SKIP_PIXELS, GL_PACK_SWAP_BYTES, GL_PACK_SKIP_ROWS, GL_PACK_SKIP_PIXELS -> "pixelStore." + pname;
            case GL_ACTIVE_TEXTURE -> "activeTexture";
            case GL_TEXTURE_BINDING_2D -> "texture." + GL_TEXTURE_2D + "." + state.get("activeTexture");
            case GL_TEXTURE_BINDING_BUFFER -> "texture." + GL_TEXTURE_BUFFER + "." + state.get("activeTexture");
            case GL_ARRAY_BUFFER_BINDING -> "buffer." + GL_ARRAY_BUFFER;
            case GL_UNIFORM_BUFFER_BINDING -> "buffer." + GL_UNIFORM_BUFFER;
            case GL_ELEMENT_ARRAY_BUFFER_BINDING -> "elements." + state.get("vertexArray");
            case GL_VERTEX_ARRAY_BINDING -> "vertexArray";
            case GL_FRAMEBUFFER_BINDING -> "framebuffer." + GL_DRAW_FRAMEBUFFER;
            case GL_READ_FRAMEBUFFER_BINDING -> "framebuffer." + GL_READ_FRAMEBUFFER;
            case GL_RENDERBUFFER_BINDING -> "renderbuffer";
            case GL_CURRENT_PROGRAM -> "program";
            case GL_DEPTH_FUNC -> "depthFunc";
            case GL_CULL_FACE_MODE -> "cullFace";
            case GL_FRONT_FACE -> "frontFace";
            case GL_BLEND_SRC_RGB, GL_BLEND_DST_RGB, GL_BLEND_SRC_ALPHA, GL_BLEND_DST_ALPHA -> "blendFunc";
            case GL_UNPACK_ALIGNMENT, GL_PACK_ALIGNMENT, GL_UNPACK_ROW_LENGTH, GL_PACK_ROW_LENGTH -> "pixelStore." + pname;
            default -> null;
        };
        if (pname == GL_CONTEXT_PROFILE_MASK) return guest ? GL_CONTEXT_COMPATIBILITY_PROFILE_BIT : 1;
        if (key == null) return pname == GL_MAX_SAMPLES ? 4 : pname == GL_MAX_TEXTURE_SIZE ? 16384 : 1 << 27;
        Object v = state.getOrDefault(key, 0);
        if (v instanceof List<?> two && two.size() == 2) return (int) two.get(pname == GL_CLIP_ORIGIN || pname == GL_BLEND_EQUATION_RGB ? 0 : 1);
        if (v instanceof List<?> four) {
            v = four.get(pname == GL_BLEND_SRC_RGB ? 0 : pname == GL_BLEND_DST_RGB ? 1 : pname == GL_BLEND_SRC_ALPHA ? 2 : 3);
        }
        return (int) v;
    }

    private int make(String kind) {
        made.put(kind + ":" + ++next, 0);
        return next;
    }

    private void delete(String kind, Object id) {
        long n = ((Number) id).longValue();
        if (n == 0) return; // GL は 0 を黙って読み飛ばす
        String thing = kind + ":" + n;
        if (!made.containsKey(thing)) misuse.add("作っていない物を消した: " + thing);
        else made.merge(thing, 1, Integer::sum);
        // 結んである物を消すと、その結び付けは 0 に戻る（GL の決まり）
        state.replaceAll((k, v) -> boundKind(k).equals(kind) && v.equals((int) n) ? 0 : v);
    }

    private static String boundKind(String key) {
        if (key.startsWith("texture.")) return "Textures";
        if (key.startsWith("buffer") || key.startsWith("elements.")) return "Buffers";
        if (key.startsWith("framebuffer.")) return "Framebuffers";
        return switch (key) {
            case "renderbuffer" -> "Renderbuffers";
            case "vertexArray" -> "VertexArrays";
            default -> "";
        };
    }

    private void bind(String key, String kind, Object id) {
        int n = (int) id;
        if (n >= 1000 && made.getOrDefault(kind + ":" + n, 1) != 0) misuse.add("もう無い物を結んだ: " + kind + ":" + n);
        state.put(key, n);
    }
}
