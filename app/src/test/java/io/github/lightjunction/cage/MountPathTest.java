package io.github.lightjunction.cage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MountPathTest {
    private static final String A = "7c19c749-c46f-4725-819a-676386350250";
    private static final String B = "0e45107c-9c6f-4306-a0cb-859b2c5a253d";
    private static final String ROOT = "primary:Documents/share";

    @Test public void roundTripsWithoutExposingTheSourceRoot() {
        String raw = ROOT + "/项目/进度 #1%.txt";
        String id = MountPath.encode(A, ROOT, raw);
        assertEquals(A + ":项目/进度 #1%.txt", id);
        assertEquals(raw, MountPath.parse(id).source(ROOT));
        assertEquals(A, MountPath.encode(A, ROOT, ROOT));
        assertEquals(ROOT, MountPath.parse(A).source(ROOT));
    }

    @Test public void grantsRespectComponentBoundariesAndMountGenerations() {
        MountPath child = MountPath.parse(A + ":photos/2026/file");
        assertTrue(child.below(MountPath.parse(A)));
        assertTrue(child.below(MountPath.parse(A + ":photos")));
        assertFalse(child.below(MountPath.parse(A + ":photo")));
        assertFalse(child.below(MountPath.parse(B + ":photos")));
        assertFalse(child.below(child));
        assertFalse(MountPath.parse(A).below(child));
    }

    @Test public void rejectsMalformedIdsAndNonChildren() {
        for (String value : new String[]{null, "", "other:photo", A + "/file", A + ":",
                A + ":/root", A + ":dir//name", A + ":dir/.", A + ":dir/../secret",
                A + ":../secret", A + ":dir/", A + ":a\\b", A + ":x\0y"}) {
            assertThrows(IllegalArgumentException.class, () -> MountPath.parse(value));
        }
        assertThrows(IllegalArgumentException.class, () -> MountPath.encode(A, ROOT, ROOT + "d/secret"));
        assertThrows(IllegalArgumentException.class, () -> MountPath.encode(A, ROOT, "other:secret"));
        assertThrows(IllegalArgumentException.class, () -> MountPath.encode(A, ROOT, ROOT + "/../other"));
        assertFalse(MountPath.validName("folder/file"));
    }

    @Test public void overlappingMountsCannotAliasDifferentModes() {
        assertTrue(MountPath.overlaps(ROOT, ROOT));
        assertTrue(MountPath.overlaps(ROOT, ROOT + "/child"));
        assertTrue(MountPath.overlaps(ROOT, "primary:documents"));
        assertFalse(MountPath.overlaps(ROOT, ROOT + "d"));
        assertFalse(MountPath.overlaps(ROOT, "abcd:Documents/share"));
    }

    @Test public void readOnlyAllowsExactlyRead() {
        assertTrue(MountPath.canOpen(false, "r"));
        for (String mode : new String[]{"w", "wt", "wa", "rw", "rwt"}) {
            assertFalse(MountPath.canOpen(false, mode));
            assertTrue(MountPath.canOpen(true, mode));
        }
        for (String mode : new String[]{null, "rw+", "a", "rwa", ""}) {
            assertFalse(MountPath.canOpen(false, mode));
            assertFalse(MountPath.canOpen(true, mode));
        }
    }
}
