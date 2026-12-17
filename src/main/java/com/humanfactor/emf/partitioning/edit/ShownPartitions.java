// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import com.humanfactor.emf.partitioning.core.Partition;
import com.humanfactor.emf.partitioning.core.PartitionManager;
import com.humanfactor.emf.partitioning.eviction.EvictionAdvisor;
import com.humanfactor.emf.partitioning.uri.DefaultPartitionUriResolver;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;

/**
 * An {@link EvictionAdvisor} that reports the partitions of what the application shows as in use: its selection, the
 * expanded nodes of a tree, the objects a form is open on. The application tells it what it shows, with
 * {@link #show}, whenever that changes; a pass then evicts those partitions only when nothing else can go.
 *
 * <p>{@code show} loads nothing: a dead copy counts for the partition its proxy names. The advisor itself only looks up
 * a set, as an advisor must, since it is asked inside the eviction pass. Install it with
 * {@code DefaultEvictionManager.setAdvisor}. It is advice, not a veto: leave room in the budget for at least two
 * partitions beyond those shown, since a pass also spares the partitions loaded just before the one it makes room for.
 *
 * @since 2.5.0
 */
public final class ShownPartitions implements EvictionAdvisor {

    private final PartitionManager manager;
    private volatile Set<String> shown = Set.of();

    /** An advisor over {@code manager}'s partitions, with nothing shown yet. */
    public ShownPartitions(PartitionManager manager) {
        this.manager = manager;
    }

    /** What the application shows now, replacing what it showed before. Elements other than objects are ignored. */
    public void show(Collection<?> elements) {
        Set<String> ids = new HashSet<>();
        for (Object element : elements) {
            String id = element instanceof EObject object ? partitionIdOf(object) : null;
            if (id != null) {
                ids.add(id);
            }
        }
        shown = Set.copyOf(ids);
    }

    /** The IDs of the partitions reported in use. */
    public Set<String> partitionIds() {
        return shown;
    }

    @Override
    public boolean inUse(Partition partition) {
        return shown.contains(partition.id());
    }

    private String partitionIdOf(EObject object) {
        if (object.eIsProxy()) {
            URI proxy = ((InternalEObject) object).eProxyURI();
            String file = proxy == null ? null : proxy.trimFragment().trimFileExtension().lastSegment();
            return file == null ? null : DefaultPartitionUriResolver.idOf(file);
        }
        Partition partition = manager.partitionOf(object);
        return partition == null ? null : partition.id();
    }
}
