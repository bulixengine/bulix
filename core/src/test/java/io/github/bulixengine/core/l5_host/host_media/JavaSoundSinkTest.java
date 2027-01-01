package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.test_support.Faults;
import java.lang.reflect.Proxy;
import javax.sound.sampled.SourceDataLine;
import org.junit.jupiter.api.Test;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 単体アプリの音の出口（BX-216）: 動画の音の形（符号つき 16 bit・ネイティブのバイト順）で開き、出力の機器が無い環境では開かずに false を
 * 返す。開けた環境では、書く量を空きと標本の組に収め、閉じた後は何もしない。
 */
class JavaSoundSinkTest {

    @Test
    void formatMatchesTheVideoFeedPcm() {
        AudioFormat f = JavaSoundSink.format(48000, 2);
        assertEquals(AudioFormat.Encoding.PCM_SIGNED, f.getEncoding());
        assertEquals(16, f.getSampleSizeInBits());
        assertEquals(2, f.getChannels());
        assertEquals(4, f.getFrameSize());
        assertEquals(ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN, f.isBigEndian());
    }

    @Test
    void unsupportedShapesDoNotOpen() {
        JavaSoundSink s = new JavaSoundSink();
        assertFalse(s.open(48000, 3), "3 チャンネル以上は受けない（管が 2 チャンネルへそろえる）");
        assertFalse(s.open(0, 2));
        assertEquals(0, s.available());
        assertEquals(0, s.write(new byte[8], 0, 8), "開いていなければ書かない");
        s.pause(true);
        s.flush();
        s.close();
    }

    @Test
    void openedLineTakesWholeFramesWithinItsRoom() {
        JavaSoundSink s = new JavaSoundSink();
        if (!s.open(48000, 2)) {
            System.out.println("JavaSoundSink: この環境に音の出力が無い（開かずに読み捨てる経路）");
            return;
        }
        try {
            int room = s.available();
            assertTrue(room >= 48000 * 4 * JavaSoundSink.BUFFER_MILLIS / 1000 / 2, "列の深さ " + room);
            assertEquals(0, s.write(new byte[3], 0, 3) % 4, "標本の組の倍数だけ書く");
            s.pause(true);
            s.flush();
            s.pause(false);
        } finally {
            s.close();
        }
        assertEquals(0, s.available(), "閉じた後は空き 0");
        s.close();
    }

    /** 偽の音の線の呼び出しを 1 つずつ失敗させる（BX-389）: 線は 1 度だけ閉じ、止めるのに失敗しても閉じる。 */
    @Test
    void everyCallOfTheLineMayFail() {
        assertTrue(Faults.failEveryCall(() -> new Faults.Scene() {
            private final JavaSoundSink sink = new JavaSoundSink(format -> line(faults));

            @Override
            protected void live() {
                assertTrue(sink.open(48000, 2));
                sink.write(new byte[64], 0, 64);
                sink.pause(true);
                sink.close();
            }

            @Override
            protected void after(String when) {
                sink.close();
                sink.close();
                assertEquals(0, sink.available());
            }
        }) >= 7);
    }

    private static SourceDataLine line(Faults faults) {
        int id = faults.make("線");
        return (SourceDataLine) Proxy.newProxyInstance(JavaSoundSinkTest.class.getClassLoader(), new Class<?>[]{SourceDataLine.class}, (proxy, method, args) -> {
            if (method.getName().equals("close")) faults.delete("線", id);
            else faults.step(method.getName());
            return method.getName().equals("available") ? 4096 : method.getName().equals("write") ? args[2] : null;
        });
    }
}
