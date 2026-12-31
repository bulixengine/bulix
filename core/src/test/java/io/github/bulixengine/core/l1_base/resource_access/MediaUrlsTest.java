package io.github.bulixengine.core.l1_base.resource_access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MediaUrlsTest {

    @Test @DisplayName("動画は http(s) とホストがあるものだけ")
    void videoUrls() {
        assertTrue(MediaUrls.isSupportedExternalVideoUrl("https://e.test/a.mp4"));
        assertTrue(MediaUrls.isSupportedExternalVideoUrl("HTTP://e.test/a.mp4"));
        assertFalse(MediaUrls.isSupportedExternalVideoUrl("file:///etc/passwd"));
        assertFalse(MediaUrls.isSupportedExternalVideoUrl("mod:video/a.mp4"));
        assertFalse(MediaUrls.isSupportedExternalVideoUrl("http:///nohost"));
        assertFalse(MediaUrls.isSupportedExternalVideoUrl("not a url"));
    }

    @Test @DisplayName("Google Drive の共有リンクは直リンクになる")
    void drive() {
        assertEquals("https://drive.google.com/uc?export=download&id=ABC",
                MediaUrls.convertToDirectLink("https://drive.google.com/file/d/ABC/view?usp=sharing"));
        assertEquals("https://e.test/a", MediaUrls.convertToDirectLink("https://e.test/a"));
    }

    @Test @DisplayName("URL のハッシュは 32 桁で安定し、URL ごとに違う")
    void hash() {
        assertEquals(32, MediaUrls.urlHash("a").length());
        assertEquals(MediaUrls.urlHash("a"), MediaUrls.urlHash("a"));
        assertNotEquals(MediaUrls.urlHash("a"), MediaUrls.urlHash("b"));
    }
}
