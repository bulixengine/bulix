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
    private final boolean persistent;
    private int next = 1000;

    final GlApi api = (GlApi) Proxy.newProxyInstance(GlApi.class.getClassLoader(), new Class<?>[]{GlApi.class}, this);

    /**
     * @param persistent 永続マップの使えるコンテキストか
     * @param guest      ホストのコンテキストに相乗りするか（ホストの置いた結び付けと状態で始める。偽なら作ったばかりのコンテキスト）
     */
    FaultyGl(boolean persistent, boolean guest) {
        this.persistent = persistent;
        if (guest) placeHostState();
        else state.putAll(Map.of("activeTexture", GL_TEXTURE0, "blendFunc", List.of(1, 0, 1, 0), "depthFunc", 0x201, "depthMask", true, "clearDepth", 1f,
                "cullFace", GL_BACK, "frontFace", GL_CCW, "clearColor", List.of(0f, 0f, 0f, 0f), "colorMask", List.of(true, true, true, true)));
        state.putIfAbsent("viewport", List.of(0, 0, 8, 8));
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
        state.put("clearColor", List.of(0.1f, 0.2f, 0.3f, 0.4f));
        state.put("colorMask", List.of(true, false, true, false));
        state.put("viewport", List.of(1, 2, 3, 4));
        state.put("scissor", List.of(5, 6, 7, 8));
        for (int cap : new int[]{GL_SCISSOR_TEST, GL_BLEND, GL_DEPTH_TEST, GL_CULL_FACE, GL_POLYGON_OFFSET_FILL}) state.put("enabled." + cap, cap != GL_BLEND);
        for (int p : new int[]{GL_UNPACK_ALIGNMENT, GL_PACK_ALIGNMENT}) state.put("pixelStore." + p, 8);
        for (int p : new int[]{GL_UNPACK_ROW_LENGTH, GL_PACK_ROW_LENGTH}) state.put("pixelStore." + p, 9);
    }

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
            case "version" -> { return persistent || (int) args[0] < 4; }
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
        boolean fails = ++calls == failAt;
        if (fails) failedCall = call;
        if (!fails || !makes) does.run();
        if (fails) throw new Injected(call);
    }

    private Object run(String name, Object[] a, Class<?> type) {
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
            }
            case "glBindFramebuffer" -> {
                if ((int) a[0] != GL_DRAW_FRAMEBUFFER) bind("framebuffer." + GL_READ_FRAMEBUFFER, "Framebuffers", a[1]);
                if ((int) a[0] != GL_READ_FRAMEBUFFER) bind("framebuffer." + GL_DRAW_FRAMEBUFFER, "Framebuffers", a[1]);
            }
            case "glBindRenderbuffer" -> bind("renderbuffer", "Renderbuffers", a[1]);
            case "glBindVertexArray" -> bind("vertexArray", "VertexArrays", a[0]);
            case "glUseProgram" -> bind("program", "Program", a[0]);
            case "glEnable" -> state.put("enabled." + a[0], true);
            case "glDisable" -> state.put("enabled." + a[0], false);
            case "glIsEnabled" -> { return state.getOrDefault("enabled." + a[0], false); }
            case "glPixelStorei" -> state.put("pixelStore." + a[0], a[1]);
            case "glViewport" -> state.put("viewport", List.of(a));
            case "glScissor" -> state.put("scissor", List.of(a));
            case "glClearColor" -> state.put("clearColor", List.of(a));
            case "glClearDepth" -> state.put("clearDepth", (float) (double) (Double) a[0]);
            case "glColorMask" -> state.put("colorMask", List.of(a));
            case "glDepthMask" -> state.put("depthMask", a[0]);
            case "glDepthFunc" -> state.put("depthFunc", a[0]);
            case "glCullFace" -> state.put("cullFace", a[0]);
            case "glFrontFace" -> state.put("frontFace", a[0]);
            case "glPolygonOffset" -> state.put("polygonOffset", List.of(a));
            case "glBlendFuncSeparate" -> state.put("blendFunc", List.of(a));
            case "glGetInteger" -> { return integer((int) a[0]); }
            case "glGetIntegeri" -> { return state.getOrDefault("bufferBase." + GL_UNIFORM_BUFFER + "." + a[1], 0); }
            case "glGetBoolean" -> { return state.get("depthMask"); }
            case "glGetIntegerv" -> copy((int) a[0] == GL_VIEWPORT ? "viewport" : "scissor", a[1]);
            case "glGetFloatv" -> {
                float[] out = (float[]) a[1];
                switch ((int) a[0]) {
                    case GL_DEPTH_CLEAR_VALUE -> out[0] = (float) state.get("clearDepth");
                    case GL_POLYGON_OFFSET_FACTOR -> out[0] = (float) ((List<?>) state.get("polygonOffset")).get(0);
                    case GL_POLYGON_OFFSET_UNITS -> out[0] = (float) ((List<?>) state.get("polygonOffset")).get(1);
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
        if (key == null) return pname == GL_MAX_SAMPLES ? 4 : pname == GL_MAX_TEXTURE_SIZE ? 16384 : 1 << 27;
        Object v = state.getOrDefault(key, 0);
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
