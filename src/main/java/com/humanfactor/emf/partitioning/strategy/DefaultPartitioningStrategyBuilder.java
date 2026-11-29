// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.strategy;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import org.eclipse.emf.ecore.EAnnotation;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;

/**
 * Default {@link PartitioningStrategy.Builder}. Unions API designations (§4.2)
 * with annotation-derived ones (§4.1); {@link #suppress} removes a feature from
 * the effective set.
 */
final class DefaultPartitioningStrategyBuilder implements PartitioningStrategy.Builder {

    private final Set<EReference> included = new LinkedHashSet<>();
    private final Set<EReference> suppressed = new LinkedHashSet<>();

    @Override
    public PartitioningStrategy.Builder fragmentOn(EReference containmentFeature) {
        requireContainment(containmentFeature);
        included.add(containmentFeature);
        return this;
    }

    @Override
    public PartitioningStrategy.Builder suppress(EReference containmentFeature) {
        suppressed.add(Objects.requireNonNull(containmentFeature, "containmentFeature"));
        return this;
    }

    @Override
    public PartitioningStrategy.Builder includeAnnotated(EPackage... packages) {
        for (EPackage pkg : packages) {
            for (EClassifier classifier : pkg.getEClassifiers()) {
                if (classifier instanceof EClass eClass) {
                    for (EReference ref : eClass.getEReferences()) {
                        if (ref.isContainment() && isAnnotatedFragmenting(ref)) {
                            included.add(ref);
                        }
                    }
                }
            }
        }
        return this;
    }

    @Override
    public PartitioningStrategy build() {
        Set<EReference> effective = new LinkedHashSet<>(included);
        effective.removeAll(suppressed);
        return new DefaultPartitioningStrategy(effective);
    }

    private static void requireContainment(EReference feature) {
        Objects.requireNonNull(feature, "containmentFeature");
        if (!feature.isContainment()) {
            throw new IllegalArgumentException(
                    "Only containment references may be fragmenting (spec §4.3): " + feature.getName());
        }
    }

    private static boolean isAnnotatedFragmenting(EReference ref) {
        EAnnotation annotation = ref.getEAnnotation(PartitioningAnnotations.SOURCE);
        return annotation != null
                && "true".equalsIgnoreCase(annotation.getDetails().get(PartitioningAnnotations.KEY_FRAGMENTS));
    }
}
