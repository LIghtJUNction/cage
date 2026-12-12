package io.github.lightjunction.cage.hook;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

import static org.junit.Assert.*;

public final class LocalClipboardTest {
    private final Queue<Runnable> main = new ArrayDeque<>();
    private final LocalClipboard clipboard = new LocalClipboard(main::add);

    @Test public void newProcessStartsEmptyAndDoesNotShareState() {
        assertNull(clipboard.read());
        clipboard.write("parent");
        LocalClipboard other = new LocalClipboard(main::add);
        assertNull(other.read());
        other.write("child");
        assertEquals("parent", clipboard.read());
        clipboard.write(null);
        assertEquals("child", other.read());
    }

    @Test public void storesImmutablePlainTextAndDistinguishesEmptyFromClear() {
        StringBuilder source = new StringBuilder("before");
        clipboard.write(source);
        source.append(" after");
        assertEquals("before", clipboard.read());
        clipboard.write("");
        assertEquals("", clipboard.read());
        clipboard.write(null);
        assertNull(clipboard.read());
    }

    @Test public void listenerFiresOnceOnMainQueuePerWriteAndClear() {
        List<String> events = new ArrayList<>();
        Object listener = new Object();
        clipboard.listen(listener, () -> events.add(clipboard.read()));
        clipboard.listen(listener, () -> fail("duplicate listener"));
        clipboard.write("一");
        assertTrue(events.isEmpty());
        main.remove().run();
        clipboard.write(null);
        main.remove().run();
        assertTrue(main.isEmpty());
        assertEquals(2, events.size());
        assertEquals("一", events.get(0));
        assertNull(events.get(1));
    }

    @Test public void removalCancelsPendingAndFutureNotifications() {
        Object listener = new Object();
        clipboard.listen(listener, () -> fail("removed listener"));
        clipboard.write("before removal");
        clipboard.remove(listener);
        clipboard.write("after removal");
        main.remove().run();
        assertTrue(main.isEmpty());
    }
}
