package com.nishiyu.enderframelib.core.paint.gl;

/**
 * GL の描画器（{@link GlDevice}・{@link GlSurface}・{@link GlScissor}）が使う OpenGL の定数（計画書 §3.8 M6c ③）。値は Khronos の
 * 定義のまま（LWJGL の定数の値を写した。呼び出しの口 {@link GlApi} の実装に依らない）。
 */
public final class Gl {
    private Gl() {}

    public static final int GL_ACTIVE_TEXTURE = 0x84E0;
    public static final int GL_ARRAY_BUFFER = 0x8892;
    public static final int GL_ARRAY_BUFFER_BINDING = 0x8894;
    public static final int GL_BACK = 0x405;
    public static final int GL_BLEND = 0xBE2;
    public static final int GL_BLEND_DST_ALPHA = 0x80CA;
    public static final int GL_BLEND_DST_RGB = 0x80C8;
    public static final int GL_BLEND_SRC_ALPHA = 0x80CB;
    public static final int GL_BLEND_SRC_RGB = 0x80C9;
    public static final int GL_CCW = 0x901;
    public static final int GL_CW = 0x900;
    public static final int GL_CLAMP_TO_EDGE = 0x812F;
    public static final int GL_COLOR_ATTACHMENT0 = 0x8CE0;
    public static final int GL_COLOR_BUFFER_BIT = 0x4000;
    public static final int GL_COLOR_CLEAR_VALUE = 0xC22;
    public static final int GL_COLOR_WRITEMASK = 0xC23;
    public static final int GL_COMPILE_STATUS = 0x8B81;
    public static final int GL_CULL_FACE = 0xB44;
    public static final int GL_CULL_FACE_MODE = 0xB45;
    public static final int GL_CURRENT_PROGRAM = 0x8B8D;
    public static final int GL_DEPTH_ATTACHMENT = 0x8D00;
    public static final int GL_DEPTH_BUFFER_BIT = 0x100;
    public static final int GL_DEPTH_COMPONENT24 = 0x81A6;
    public static final int GL_DEPTH_TEST = 0xB71;
    public static final int GL_DEPTH_WRITEMASK = 0xB72;
    public static final int GL_DRAW_FRAMEBUFFER = 0x8CA9;
    public static final int GL_DRAW_FRAMEBUFFER_BINDING = 0x8CA6;
    public static final int GL_DYNAMIC_DRAW = 0x88E8;
    public static final int GL_ELEMENT_ARRAY_BUFFER = 0x8893;
    public static final int GL_ELEMENT_ARRAY_BUFFER_BINDING = 0x8895;
    public static final int GL_FALSE = 0x0;
    public static final int GL_FLOAT = 0x1406;
    public static final int GL_FRAGMENT_SHADER = 0x8B30;
    public static final int GL_FRAMEBUFFER = 0x8D40;
    public static final int GL_FRAMEBUFFER_BINDING = 0x8CA6;
    public static final int GL_FRAMEBUFFER_COMPLETE = 0x8CD5;
    public static final int GL_FRONT_FACE = 0xB46;
    public static final int GL_HALF_FLOAT = 0x140B;
    public static final int GL_INVALID_INDEX = 0xFFFFFFFF;
    public static final int GL_LESS = 0x201;
    public static final int GL_LINEAR = 0x2601;
    public static final int GL_LINK_STATUS = 0x8B82;
    public static final int GL_MAP_COHERENT_BIT = 0x80;
    public static final int GL_MAP_PERSISTENT_BIT = 0x40;
    public static final int GL_MAP_WRITE_BIT = 0x2;
    public static final int GL_MAX_SAMPLES = 0x8D57;
    public static final int GL_MAX_TEXTURE_BUFFER_SIZE = 0x8C2B;
    public static final int GL_MAX_TEXTURE_SIZE = 0xD33;
    public static final int GL_NEAREST = 0x2600;
    public static final int GL_ONE = 0x1;
    public static final int GL_ONE_MINUS_SRC_ALPHA = 0x303;
    public static final int GL_PACK_ALIGNMENT = 0xD05;
    public static final int GL_PACK_ROW_LENGTH = 0xD02;
    public static final int GL_QUERY_RESULT = 0x8866;
    public static final int GL_QUERY_RESULT_AVAILABLE = 0x8867;
    public static final int GL_R16F = 0x822D;
    public static final int GL_R32F = 0x822E;
    public static final int GL_R32I = 0x8235;
    public static final int GL_R8 = 0x8229;
    public static final int GL_READ_FRAMEBUFFER = 0x8CA8;
    public static final int GL_READ_FRAMEBUFFER_BINDING = 0x8CAA;
    public static final int GL_RED = 0x1903;
    public static final int GL_RENDERBUFFER = 0x8D41;
    public static final int GL_RENDERBUFFER_BINDING = 0x8CA7;
    public static final int GL_RGBA = 0x1908;
    public static final int GL_RGBA16F = 0x881A;
    public static final int GL_RGBA32F = 0x8814;
    public static final int GL_RGBA32I = 0x8D82;
    public static final int GL_RGBA8 = 0x8058;
    public static final int GL_SCISSOR_BOX = 0xC10;
    public static final int GL_SCISSOR_TEST = 0xC11;
    public static final int GL_STREAM_DRAW = 0x88E0;
    public static final int GL_SYNC_FLUSH_COMMANDS_BIT = 0x1;
    public static final int GL_SYNC_GPU_COMMANDS_COMPLETE = 0x9117;
    public static final int GL_TEXTURE0 = 0x84C0;
    public static final int GL_TEXTURE_2D = 0xDE1;
    public static final int GL_TEXTURE_BINDING_2D = 0x8069;
    public static final int GL_TEXTURE_BINDING_BUFFER = 0x8C2C;
    public static final int GL_TEXTURE_BUFFER = 0x8C2A;
    public static final int GL_TEXTURE_MAG_FILTER = 0x2800;
    public static final int GL_TEXTURE_MIN_FILTER = 0x2801;
    public static final int GL_TEXTURE_WRAP_S = 0x2802;
    public static final int GL_TEXTURE_WRAP_T = 0x2803;
    public static final int GL_TIMEOUT_EXPIRED = 0x911B;
    public static final int GL_TIME_ELAPSED = 0x88BF;
    public static final int GL_TRIANGLES = 0x4;
    public static final int GL_TRIANGLE_STRIP = 0x5;
    public static final int GL_UNIFORM_BUFFER = 0x8A11;
    public static final int GL_UNIFORM_BUFFER_BINDING = 0x8A28;
    public static final int GL_UNPACK_ALIGNMENT = 0xCF5;
    public static final int GL_UNPACK_ROW_LENGTH = 0xCF2;
    public static final int GL_UNSIGNED_BYTE = 0x1401;
    public static final int GL_UNSIGNED_INT = 0x1405;
    public static final int GL_VERTEX_ARRAY_BINDING = 0x85B5;
    public static final int GL_VERTEX_SHADER = 0x8B31;
    public static final int GL_VIEWPORT = 0xBA2;
    /** {@code glWaitSync} の待ち時間（64 ビットの全ビット 1）。 */
    public static final long GL_TIMEOUT_IGNORED = 0xFFFF_FFFF_FFFF_FFFFL;
}
