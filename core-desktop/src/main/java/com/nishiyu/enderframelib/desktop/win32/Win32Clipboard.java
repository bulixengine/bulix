package com.nishiyu.enderframelib.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

import com.nishiyu.enderframelib.common.TextEditing;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;

/**
 * Windows のクリップボードの文字（{@code CF_UNICODETEXT}。FFM。計画書 §3.8 M6c ②）。窓 {@code owner} を持ち主にして開き、
 * 開けない（他のアプリが開いている）ときは空の文字・書かない、として扱う。
 */
public final class Win32Clipboard implements TextEditing.Clipboard {
    private static final int MAX_CHARS = 16 << 20;
    private final long owner;

    public Win32Clipboard(long owner) {
        this.owner = owner;
    }

    @Override
    public String get() {
        try {
            if ((int) Win32.OpenClipboard.invokeExact(owner) == 0) return "";
            try {
                long h = (long) Win32.GetClipboardData.invokeExact(Win32.CF_UNICODETEXT);
                if (h == 0L) return "";
                long p = (long) Win32.GlobalLock.invokeExact(h);
                if (p == 0L) return "";
                try {
                    MemorySegment all = MemorySegment.ofAddress(p).reinterpret(2L * MAX_CHARS);
                    int n = 0;
                    while (n < MAX_CHARS && all.get(java.lang.foreign.ValueLayout.JAVA_CHAR_UNALIGNED, 2L * n) != 0) n++;
                    byte[] b = new byte[2 * n];
                    MemorySegment.copy(all, JAVA_BYTE, 0, b, 0, b.length);
                    return new String(b, StandardCharsets.UTF_16LE);
                } finally {
                    int r = (int) Win32.GlobalUnlock.invokeExact(h);
                }
            } finally {
                int r = (int) Win32.CloseClipboard.invokeExact();
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    @Override
    public void set(String text) {
        byte[] b = ((text == null ? "" : text) + "\0").getBytes(StandardCharsets.UTF_16LE);
        try {
            if ((int) Win32.OpenClipboard.invokeExact(owner) == 0) return;
            try {
                int e = (int) Win32.EmptyClipboard.invokeExact();
                long h = (long) Win32.GlobalAlloc.invokeExact(Win32.GMEM_MOVEABLE, (long) b.length);
                if (h == 0L) return;
                long p = (long) Win32.GlobalLock.invokeExact(h);
                if (p == 0L) {
                    long f = (long) Win32.GlobalFree.invokeExact(h);
                    return;
                }
                MemorySegment.copy(b, 0, MemorySegment.ofAddress(p).reinterpret(b.length), JAVA_BYTE, 0, b.length);
                int u = (int) Win32.GlobalUnlock.invokeExact(h);
                if ((long) Win32.SetClipboardData.invokeExact(Win32.CF_UNICODETEXT, h) == 0L) {
                    long f = (long) Win32.GlobalFree.invokeExact(h); // 渡せなかったときだけ自分で放す（渡した後は OS のもの）
                }
            } finally {
                int r = (int) Win32.CloseClipboard.invokeExact();
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }
}
