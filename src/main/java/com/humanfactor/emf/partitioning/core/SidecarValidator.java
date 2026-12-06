// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.BasicDiagnostic;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.DiagnosticChain;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EValidator;
import org.eclipse.emf.ecore.impl.EValidatorRegistryImpl;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.util.EObjectValidator;

import com.humanfactor.emf.partitioning.internal.IdList;
import com.humanfactor.emf.partitioning.internal.sidecar.CatalogEntry;
import com.humanfactor.emf.partitioning.internal.sidecar.LocationEntry;
import com.humanfactor.emf.partitioning.internal.sidecar.ReferenceEntry;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarEntry;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;

/**
 * The stored sidecar model's rules as an {@link EValidator} (ADR 0017): what a shard must hold to be read. EMF's own
 * constraints on every entry ({@link EObjectValidator}: the values a record must have, and a partition ID unique in its
 * shard), and Tessera's:
 * <ul>
 *   <li>a partition ID, and a model ID, are well formed: not empty, and no comma;</li>
 *   <li>an ID list holds well-formed IDs, with no empty one between its commas;</li>
 *   <li>an entry is in the shard its partition ID belongs to ({@link ShardedSidecar#shardOf}): in another, no lookup
 *       would find it.</li>
 * </ul>
 * The catalog's side of R4 compares a record with the session's partitions, and is checked by the bookkeeping's
 * validator ({@link EmfBookkeeping#validate}) where a partition is registered.
 */
final class SidecarValidator extends EObjectValidator {

    static final String SOURCE = "com.humanfactor.emf.partitioning.sidecar";

    /** The context key for the number of the shard being checked; absent for a file of every shard (the legacy one). */
    static final String SHARD = "tessera.shard";

    private static final SidecarValidator VALIDATOR = new SidecarValidator();
    private static final Diagnostician DIAGNOSTICIAN;

    static {
        EValidator.Registry registry = new EValidatorRegistryImpl(); // this package only: none registered globally
        registry.put(SidecarPackage.eINSTANCE, VALIDATOR);
        DIAGNOSTICIAN = new Diagnostician(registry);
    }

    private SidecarValidator() {
    }

    /**
     * What is wrong with {@code shard}'s entries, as one line each; empty if nothing is. {@code shardNumber} is the
     * shard the entries must belong to, or {@code -1} for a file of every shard.
     *
     * <p>Every shard read is checked, so the check of a shard that passes builds no diagnostics: each entry is asked
     * only whether it is valid, which stops at its first violation. A shard with one is checked again, through EMF's
     * {@link Diagnostician}, for every violation it has, to report them.
     */
    static List<String> check(SidecarResource shard, int shardNumber) {
        Map<Object, Object> context = new HashMap<>();
        if (shardNumber >= 0) {
            context.put(SHARD, shardNumber);
        }
        List<String> violations = new ArrayList<>();
        for (EObject entry : shard.getContents()) {
            if (VALIDATOR.validate(entry.eClass(), entry, null, context)) {
                continue;
            }
            BasicDiagnostic diagnostics = new BasicDiagnostic();
            DIAGNOSTICIAN.validate(entry, diagnostics, context);
            for (Diagnostic each : diagnostics.getChildren()) {
                if (each.getSeverity() >= Diagnostic.WARNING) {
                    violations.add(each.getMessage());
                }
            }
        }
        return violations;
    }

    @Override
    protected EPackage getEPackage() {
        return SidecarPackage.eINSTANCE;
    }

    @Override
    public boolean validate(EClass eClass, EObject object, DiagnosticChain diagnostics, Map<Object, Object> context) {
        boolean valid = super.validate(eClass, object, diagnostics, context);
        if (!valid && diagnostics == null) {
            return false; // asked only whether it is valid: the first violation answers
        }
        List<String> found = new ArrayList<>();
        if (object instanceof SidecarEntry entry) {
            entry(entry, context, found);
        }
        if (diagnostics != null) {
            for (String violation : found) {
                diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, SOURCE, 0, violation, new Object[] {object}));
            }
        }
        return valid && found.isEmpty();
    }

    @Override
    public boolean validate(org.eclipse.emf.ecore.EDataType eDataType, Object value, DiagnosticChain diagnostics,
                            Map<Object, Object> context) {
        return true; // a value's own rules are its entry's, which say which entry it is in
    }

    private static void entry(SidecarEntry entry, Map<Object, Object> context, List<String> found) {
        String partition = entry.getPartition();
        if (!IdList.wellFormed(partition)) {
            found.add("a sidecar entry has a malformed partition ID: '" + partition + "'");
            return;
        }
        if (context.get(SHARD) instanceof Integer shard && ShardedSidecar.shardOf(partition) != shard) {
            found.add("partition " + partition + "'s entry is in shard " + String.format("%02x", shard)
                    + ", not its own, " + String.format("%02x", ShardedSidecar.shardOf(partition)));
        }
        Object value = entry instanceof ReferenceEntry references ? references.getTargets()
                : entry instanceof LocationEntry locations ? locations.getObjects() : null;
        if (entry instanceof CatalogEntry catalog && !IdList.wellFormed(catalog.getModel())) {
            found.add("partition " + partition + "'s catalog entry has a malformed model ID: '" + catalog.getModel()
                    + "'");
        } else if (value instanceof IdList ids && !ids.wellFormed()) {
            found.add("partition " + partition + "'s entry has an empty ID in its list: '" + ids + "'");
        }
    }
}
