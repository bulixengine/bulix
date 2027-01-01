package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.test_support.page_samples.TestItems;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * シーンの動画の一覧（BX-226。MOD のメディアの管理が毎ティック読む）: 表示項目の列を組まずに層の命令から読み、列の動画の項目と
 * 同じ指定・繰り返し・消音を返す。
 */
class SceneMediaTest {
    private static final String HTML = "<html><body style='margin:0'>"
            + "<video src='https://example.com/a.mp4' loop muted style='display:block;width:40px;height:30px'></video>"
            + "<video src='https://example.com/b.mp4' style='display:block;width:40px;height:30px'></video>"
            + "<img src='https://example.com/c.png' style='display:block;width:20px;height:20px'>"
            + "<div style='width:10px;height:10px;background:#f00'></div></body></html>";

    @Test
    void videosAreReadFromTheSceneOpsAndMatchTheListItems() {
        try (EngineView v = new EngineView("scene-media")) {
            v.loadLocalHtml(HTML, 200, 200);
            List<SceneVideo> videos = v.videos();
            assertEquals(Set.of("https://example.com/a.mp4 loop=true muted=true", "https://example.com/b.mp4 loop=false muted=false"),
                    videos.stream().map(x -> x.src() + " loop=" + x.loop() + " muted=" + x.muted()).collect(Collectors.toSet()),
                    "動画だけを、指定と属性つきで");
            assertTrue(videos.stream().allMatch(x -> x.playback() != null && x.key() == x.playback() && x.playback().src().equals(x.src())),
                    "要素の動画は要素の再生の状態を鍵に持つ（BX-367B）");
            Set<String> fromList = TestItems.of(v).stream().filter(i -> i.type() == ElementType.VIDEO).map(TestItem::text)
                    .collect(Collectors.toSet());
            assertEquals(fromList, videos.stream().map(SceneVideo::src).collect(Collectors.toSet()), "列の動画の項目と同じ");
            assertTrue(SceneMedia.videos(null).isEmpty());
        }
    }
}
