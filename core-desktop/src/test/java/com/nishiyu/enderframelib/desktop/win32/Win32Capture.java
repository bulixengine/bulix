package com.nishiyu.enderframelib.desktop.win32;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

/**
 * 試験の道具: 窓の中を、窓自身に {@code WM_PRINTCLIENT} で描かせて写し取る（画面の写しは使わない）。試験の窓は見せない
 * （作者の画面に出さない）ので、見えない窓を写さない {@code PrintWindow} ではなく、窓の描き直しと同じ経路を直に呼ぶ。
 * 見える窓の {@code PrintWindow} は単体ビューアを動かして確かめる。
 */
final class Win32Capture {
    private Win32Capture() {}

    private static final MethodHandle SEND = Linker.nativeLinker().downcallHandle(
            SymbolLookup.libraryLookup("user32", Arena.global()).find("SendMessageW").orElseThrow(),
            FunctionDescriptor.of(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));

    /** 窓の中の左上 {@code width × height} の画素（0xRRGGBB。アルファは捨てる）。 */
    static int[] client(Win32Window window, int width, int height) {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment bmi = a.allocate(Win32.BITMAPINFO_SIZE, 8);
            Win32.topDownBitmapInfo(bmi, width, height);
            MemorySegment bitsOut = a.allocate(ADDRESS);
            long dib = (long) Win32.CreateDIBSection.invokeExact(0L, bmi.address(), Win32.DIB_RGB_COLORS, bitsOut.address(), 0L, 0);
            if (dib == 0L) throw new IllegalStateException("CreateDIBSection");
            long dc = (long) Win32.CreateCompatibleDC.invokeExact(0L);
            long old = (long) Win32.SelectObject.invokeExact(dc, dib);
            try {
                long r = (long) SEND.invokeExact(window.handle(), Win32.WM_PRINTCLIENT, dc, (long) Win32.PRF_CLIENT);
                MemorySegment bits = bitsOut.get(ADDRESS, 0).reinterpret(4L * width * height);
                int[] out = new int[width * height];
                MemorySegment.copy(bits, JAVA_INT, 0, out, 0, out.length);
                for (int i = 0; i < out.length; i++) out[i] &= 0xFFFFFF;
                return out;
            } finally {
                long prev = (long) Win32.SelectObject.invokeExact(dc, old);
                int d1 = (int) Win32.DeleteObject.invokeExact(dib);
                int d2 = (int) Win32.DeleteDC.invokeExact(dc);
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** マウスのメッセージの {@code lParam}（窓の中の座標。負の値も 16 ビットで詰める）。 */
    static long point(int x, int y) {
        return ((long) (y & 0xFFFF) << 16) | (x & 0xFFFF);
    }
}
