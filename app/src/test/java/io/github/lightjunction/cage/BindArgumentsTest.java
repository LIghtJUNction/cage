package io.github.lightjunction.cage;

import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.*;

public final class BindArgumentsTest {
    @Test public void pathsStayInsideDownload() throws Exception {
        assertEquals("412f42", BindRequest.encode("A/B"));
        assertTrue(BindRequest.encode("相机/旅行 2026").matches("[a-f0-9]+"));
        for (String bad : new String[]{"", "/", "..", "/a", ".app", "a/../b", "a//b",
                "a/", "a\\b", "a\nb", "a/b/c/d/e/f/g/h/i"}) {
            assertThrows(IOException.class, () -> BindRequest.encode(bad));
        }
    }

    @Test public void targetAndReceiptAreBounded() throws Exception {
        BindRequest.target("io.test.app", "Photos_1");
        assertThrows(IOException.class, () -> BindRequest.target("io..app", "Photos"));
        assertThrows(IOException.class, () -> BindRequest.target("io.test.app", "../x"));
        assertTrue(BindRequest.receipt("12345:947:ro"));
        for (String bad : new String[]{"", "0:1:rw", "11:1:rwx", "1:1:ro x", "1:1:ro\n"}) {
            assertFalse(BindRequest.receipt(bad));
        }
    }
}
