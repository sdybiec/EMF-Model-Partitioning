// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.jface;

import java.util.Objects;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.jface.viewers.IElementComparer;

/**
 * An {@link IElementComparer} that compares model objects by the ID in their URI's fragment, which a dead copy keeps,
 * and other elements by {@code equals}. A JFace viewer finds its elements by Java identity unless it is given a
 * comparer; after an eviction it holds dead copies, and the live object for the same element is another Java object,
 * so without this the viewer cannot select, reveal or update the live object. Give it to each viewer over the model:
 *
 * <pre>{@code
 * viewer.setComparer(new ObjectIdComparer());
 * }</pre>
 *
 * <p>Tessera gives each object an ID that stays the same wherever the object is stored, and its URI's fragment is that
 * ID, so two copies of one object compare equal and two objects never do. An object in no resource yet, newly created,
 * has no ID, and compares by identity.
 *
 * @since 2.5.0
 */
public final class ObjectIdComparer implements IElementComparer {

    @Override
    public boolean equals(Object a, Object b) {
        if (a instanceof EObject x && b instanceof EObject y) {
            if (x == y) {
                return true;
            }
            String idX = id(x);
            return idX != null && idX.equals(id(y));
        }
        return Objects.equals(a, b);
    }

    @Override
    public int hashCode(Object element) {
        if (element instanceof EObject object) {
            String id = id(object);
            return id == null ? System.identityHashCode(object) : id.hashCode();
        }
        return Objects.hashCode(element);
    }

    /** The object's ID; {@code null} for one in no resource and not a dead copy, which compares by identity. */
    private static String id(EObject object) {
        if (object.eResource() == null && !object.eIsProxy()) {
            return null;
        }
        return EcoreUtil.getURI(object).fragment();
    }
}
