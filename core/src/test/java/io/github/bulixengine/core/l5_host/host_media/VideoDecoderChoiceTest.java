package io.github.bulixengine.core.l5_host.host_media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.platform.media.VideoDecoder;
import io.github.bulixengine.platform.media.VideoStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** クラスパスの動画の口が幾つもあるときの選び方（BX-374）。 */
class VideoDecoderChoiceTest {

    private static VideoDecoder decoder(String name, boolean supported, List<String> log) {
        return new VideoDecoder() {
            @Override
            public VideoStream open(String src) {
                log.add(name + " open");
                return null;
            }

            @Override
            public boolean supported() {
                log.add(name + "?");
                return supported;
            }
        };
    }

    @Test
    void theFirstSupportedDecoderIsUsed() throws IOException {
        List<String> log = new ArrayList<>();
        VideoDecoder d = VideoDecoderBridge.firstSupported(List.of(decoder("a", false, log), decoder("b", true, log), decoder("c", true, log)));
        assertEquals(List.of(), log, "動画が要るまで聞かない（OS のライブラリを読み込まない）");
        assertTrue(d.supported());
        assertNull(d.open("x.mp4"));
        assertEquals(List.of("a?", "b?", "b?", "b open"), log);
        assertFalse(log.contains("c?"));
    }

    @Test
    void oneDecoderIsUsedAsItIsAndNoneIsUnsupported() {
        VideoDecoder only = decoder("a", false, new ArrayList<>());
        assertSame(only, VideoDecoderBridge.firstSupported(List.of(only)));
        assertSame(VideoDecoder.UNSUPPORTED, VideoDecoderBridge.firstSupported(List.of()));
        VideoDecoder none = VideoDecoderBridge.firstSupported(List.of(only, only));
        assertFalse(none.supported());
    }
}
