package io.github.bulixengine.spi.lifetime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 持ち主が開いた物の一覧（{@link OwnedResources}。BX-382）の決まり。 */
class OwnedResourcesTest {
    private final List<String> closed = new ArrayList<>();
    private final OwnedResources mine = new OwnedResources();

    /** 値が等しくても、別の実体なら別の物として持つ。 */
    private record Thing(String name, Throwable failure, List<String> log) implements AutoCloseable {
        @Override
        public void close() throws Exception {
            log.add(name);
            if (failure instanceof Error e) throw e;
            if (failure instanceof Exception e) throw e;
        }
    }

    private Thing thing(String name) {
        return new Thing(name, null, closed);
    }

    private Thing failing(String name, Throwable failure) {
        return new Thing(name, failure, closed);
    }

    @Test
    void closesInReverseOrderAndOnlyOnce() {
        Thing a = thing("a");
        assertSame(a, mine.own(a));
        mine.own(thing("b"));
        mine.own(() -> closed.add("action"));
        assertEquals(3, mine.size());
        assertFalse(mine.isClosed());
        mine.close();
        mine.close();
        assertEquals(List.of("action", "b", "a"), closed);
        assertEquals(0, mine.size());
        assertTrue(mine.isClosed());
    }

    @Test
    void releasesOneThingEarly() {
        Thing a = mine.own(thing("same")), b = mine.own(thing("same"));
        assertEquals(a, b);
        assertEquals(2, mine.size());
        mine.release(a);
        mine.release(a);
        mine.release(null);
        assertEquals(1, mine.size());
        mine.close();
        assertEquals(List.of("same", "same"), closed);
    }

    @Test
    void aFailureDoesNotStopTheRest() {
        mine.own(failing("a", new Exception("checked")));
        mine.own(failing("b", new AssertionError("b")));
        RuntimeException first = new IllegalArgumentException("c");
        mine.own(failing("c", first));
        assertSame(first, assertThrows(IllegalArgumentException.class, mine::close));
        assertEquals(List.of("c", "b", "a"), closed);
        assertEquals(List.of("b", "checked"), List.of(first.getSuppressed()).stream().map(Throwable::getMessage).toList());
        assertDoesNotThrow(mine::close);
    }

    @Test
    void aFailedConstructionKeepsItsCause() {
        mine.own(failing("a", new IllegalStateException("cleanup")));
        IllegalStateException same = new IllegalStateException("cause");
        mine.own(failing("b", same));
        mine.closeAfter(same);
        assertEquals(List.of("b", "a"), closed);
        assertArrayEquals(new String[]{"cleanup"}, List.of(same.getSuppressed()).stream().map(Throwable::getMessage).toArray());
    }

    @Test
    void aCheckedFailureIsWrapped() {
        Exception checked = new Exception("x");
        mine.release(null);
        Thing a = mine.own(failing("a", checked));
        assertSame(checked, assertThrows(IllegalStateException.class, () -> mine.release(a)).getCause());
        assertEquals(0, mine.size());
    }

    @Test
    void aThingGivenToAClosedOwnerIsNotLeftOpen() {
        mine.close();
        IllegalStateException late = assertThrows(IllegalStateException.class, () -> mine.own(failing("late", new RuntimeException("x"))));
        assertEquals(List.of("late"), closed);
        assertEquals("x", late.getSuppressed()[0].getMessage());
        assertEquals(0, mine.size());
    }

    /** 閉じる途中の物が持ち主を閉じ直しても、どれも 1 度だけ閉じる。 */
    @Test
    void closingAgainFromInsideCloseIsHarmless() {
        mine.own(thing("a"));
        mine.own(() -> {
            closed.add("b");
            mine.close();
        });
        mine.close();
        assertEquals(List.of("b", "a"), closed);
    }
}
