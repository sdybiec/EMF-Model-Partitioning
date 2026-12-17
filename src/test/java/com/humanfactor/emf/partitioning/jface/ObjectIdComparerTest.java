// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.jface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.humanfactor.emf.partitioning.core.DefaultPartitionManager;
import com.humanfactor.emf.partitioning.edit.LibraryFixture;
import java.nio.file.Path;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A dead copy and its live object are one element; two objects never are. */
class ObjectIdComparerTest {

    @TempDir
    Path dir;

    private final ObjectIdComparer comparer = new ObjectIdComparer();

    @Test
    void aDeadCopyAndItsLiveObjectAreOneElement() {
        LibraryFixture library = new LibraryFixture(dir);
        DefaultPartitionManager manager = library.open(2);
        EObject root = library.root(manager);
        EObject kept = library.branch(root, 0);
        library.read(root, 1);
        library.read(root, 2);
        assertTrue(kept.eIsProxy());
        EObject live = manager.current(kept);
        assertNotSame(kept, live);

        assertTrue(comparer.equals(kept, live));
        assertEquals(comparer.hashCode(kept), comparer.hashCode(live));
        assertFalse(comparer.equals(live, library.branch(root, 1)), "two branches are two elements");
    }

    @Test
    void objectsInNoResourceCompareByIdentity() {
        LibraryFixture library = new LibraryFixture(dir);
        EObject a = library.mm.create(library.mm.book);
        EObject b = library.mm.create(library.mm.book);
        assertFalse(comparer.equals(a, b));
        assertTrue(comparer.equals(a, a));
        assertTrue(comparer.equals("text", "text"), "other elements by equals");
    }
}
