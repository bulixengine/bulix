package io.github.bulixengine.common.host;

import org.junit.jupiter.api.Test;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 単体アプリの音の出口（M6i）: 動画の音の形（符号つき 16 bit・ネイティブのバイト順）で開き、出力の機器が無い環境では開かずに false を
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
}
