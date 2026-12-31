package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/**
 * WGL の呼び出しの部品（FFM。計画書 §3.8 BX-259 ③）: opengl32 の {@code wgl*} の関数と、{@code wglGetProcAddress} で引く拡張
 * （{@code wglCreateContextAttribsARB}・{@code wglSwapIntervalEXT}）、GL の関数の番地の引き方。Win32 の窓の DC の上に GL の
 * コンテキストを直に作るので、見えない窓を使わない（{@link WglPlatform}）。初期化するのは Windows の上だけ。
 */
final class Wgl {
    private Wgl() {}

    private static final SymbolLookup OPENGL32 = SymbolLookup.libraryLookup("opengl32", Arena.global());

    static final MethodHandle wglCreateContext = Win32.fn(OPENGL32, "wglCreateContext", Win32.j(JAVA_LONG));
    static final MethodHandle wglDeleteContext = Win32.fn(OPENGL32, "wglDeleteContext", Win32.i(JAVA_LONG));
    static final MethodHandle wglMakeCurrent = Win32.fn(OPENGL32, "wglMakeCurrent", Win32.i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle wglGetCurrentContext = Win32.fn(OPENGL32, "wglGetCurrentContext", Win32.j());
    static final MethodHandle wglGetCurrentDC = Win32.fn(OPENGL32, "wglGetCurrentDC", Win32.j());
    static final MethodHandle wglGetProcAddress = Win32.fn(OPENGL32, "wglGetProcAddress", Win32.j(JAVA_LONG));

    /** {@code HGLRC wglCreateContextAttribsARB(HDC, HGLRC share, const int *attribs)}。 */
    static final FunctionDescriptor CREATE_CONTEXT_ATTRIBS = Win32.j(JAVA_LONG, JAVA_LONG, JAVA_LONG);
    /** {@code BOOL wglSwapIntervalEXT(int)}。 */
    static final FunctionDescriptor SWAP_INTERVAL = Win32.i(JAVA_INT);

    // WGL_ARB_create_context・WGL_ARB_create_context_profile
    static final int WGL_CONTEXT_MAJOR_VERSION_ARB = 0x2091, WGL_CONTEXT_MINOR_VERSION_ARB = 0x2092, WGL_CONTEXT_FLAGS_ARB = 0x2094;
    static final int WGL_CONTEXT_PROFILE_MASK_ARB = 0x9126, WGL_CONTEXT_CORE_PROFILE_BIT_ARB = 0x1, WGL_CONTEXT_FORWARD_COMPATIBLE_BIT_ARB = 0x2;

    // PIXELFORMATDESCRIPTOR
    static final int PFD_SIZE = 40;
    static final int PFD_DOUBLEBUFFER = 0x1, PFD_DRAW_TO_WINDOW = 0x4, PFD_SUPPORT_OPENGL = 0x20;

    /** 32 ビットの RGBA・深度 24・ステンシル 8・ダブルバッファの窓の画素の形（GLFW の既定と同じ）を {@code pfd} に書く。 */
    static void windowPixelFormat(MemorySegment pfd) {
        pfd.fill((byte) 0);
        pfd.set(JAVA_SHORT, 0, (short) PFD_SIZE);  // nSize
        pfd.set(JAVA_SHORT, 2, (short) 1);         // nVersion
        pfd.set(JAVA_INT, 4, PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER);
        pfd.set(JAVA_BYTE, 8, (byte) 0);           // iPixelType = PFD_TYPE_RGBA
        pfd.set(JAVA_BYTE, 9, (byte) 32);          // cColorBits
        pfd.set(JAVA_BYTE, 16, (byte) 8);          // cAlphaBits
        pfd.set(JAVA_BYTE, 23, (byte) 24);         // cDepthBits
        pfd.set(JAVA_BYTE, 24, (byte) 8);          // cStencilBits
    }

    /**
     * 今現在のコンテキストで GL・WGL の関数 {@code name} の番地を引く（無ければ {@link MemorySegment#NULL}）。{@code wglGetProcAddress} は
     * GL 1.1 の関数を返さない（0〜3・-1 を返す実装がある）ので、そのときは opengl32 の書き出しから引く。
     */
    static MemorySegment proc(String name) {
        long p;
        try (Arena temp = Arena.ofConfined()) {
            p = (long) wglGetProcAddress.invokeExact(temp.allocateFrom(name).address());
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
        if (p == 0L || p == 1L || p == 2L || p == 3L || p == -1L) return OPENGL32.find(name).orElse(MemorySegment.NULL);
        return MemorySegment.ofAddress(p);
    }

    /** 番地 {@code fn} の関数を {@code descriptor} の形で呼ぶ口。 */
    static MethodHandle bind(MemorySegment fn, FunctionDescriptor descriptor) {
        return Linker.nativeLinker().downcallHandle(fn, descriptor);
    }
}
