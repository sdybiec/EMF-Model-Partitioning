// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.validation;

import java.util.Collections;
import java.util.Map;

import org.eclipse.emf.common.util.DiagnosticChain;
import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EValidator;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.util.EObjectValidator;
import org.eclipse.emf.ecore.util.EcoreUtil;

/**
 * A {@link Diagnostician} that validates a model whose containment crosses resources, as a partitioned model's does,
 * without loading it first and without the failures EMF's own default mode has on one.
 *
 * <p><b>What it fixes.</b> In its default, iterative mode, {@code Diagnostician} walks the containment tree with
 * {@link EcoreUtil#getAllContents(java.util.Collection)}, which does not resolve proxies, while the checks it runs on
 * each object do. On a model whose containment crosses resources, in plain EMF as in Tessera:
 * <ul>
 *   <li>the walk reaches a containment proxy no check has resolved, and reports it as an unresolved proxy, although
 *       it resolves; and</li>
 *   <li>where a check has resolved it first (the bidirectional check, for a containment with a container reference as
 *       its opposite), EMF has replaced the proxy in its list, and the walk then reaches the old proxy, which has no
 *       container: labelling it for the error throws a {@code NullPointerException}, which the validation reports as
 *       an exception.</li>
 * </ul>
 * Calling {@code EcoreUtil.resolveAll} first avoids both, by loading the whole model before the walk. Reported to EMF
 * as <a href="https://github.com/eclipse-emf/org.eclipse.emf/issues/126">eclipse-emf/org.eclipse.emf#126</a>.
 *
 * <p>This diagnostician walks the same tree, in the same order and iteratively, but resolving as it goes: each
 * containment proxy is resolved, and replaced, before the walk takes it, so the walk visits only resolved objects. The
 * rest is {@code Diagnostician}'s: its checks, its context, and its recursive mode, which resolves already and which
 * it keeps for {@link #isValidateContentsRecursively()} or {@link #VALIDATE_RECURSIVELY}.
 *
 * <p>The walk still loads every partition it reaches. On a partitioned model with a resident budget, validate through
 * {@link com.humanfactor.emf.partitioning.core.DefaultPartitionManager#validate}, which suspends eviction for the pass:
 * EMF's checks resolve a cross-reference and then check its target, and under a budget the next resolution can evict
 * the previous target first.
 */
public class ResolvingDiagnostician extends Diagnostician {

    /** One for the global validator registry, as {@link Diagnostician#INSTANCE} is. */
    public static final ResolvingDiagnostician INSTANCE = new ResolvingDiagnostician();

    /** A diagnostician over the global validator registry. */
    public ResolvingDiagnostician() {
        super();
    }

    /** A diagnostician over {@code registry}. */
    public ResolvingDiagnostician(EValidator.Registry registry) {
        super(registry);
    }

    /**
     * {@code Diagnostician}'s iterative walk, resolving containment proxies as it goes; or its recursive mode, if that
     * is asked for.
     */
    @Override
    public boolean validate(EObject eObject, DiagnosticChain diagnostics, Map<Object, Object> context) {
        if (isValidateContentsRecursively() || Boolean.TRUE.equals(context.get(VALIDATE_RECURSIVELY))) {
            return super.validate(eObject, diagnostics, context); // recursive: walks eContents(), which resolves
        }
        Object requested = context.put(VALIDATE_RECURSIVELY, Boolean.FALSE);
        try {
            boolean result = true;
            for (TreeIterator<EObject> objects = EcoreUtil.getAllContents(Collections.singleton(eObject), true);
                 objects.hasNext(); ) {
                EObject object = objects.next();
                boolean circular = context.get(EObjectValidator.ROOT_OBJECT) == object;
                result &= validate(object.eClass(), object, diagnostics, context);
                if (circular) {
                    objects.prune();
                } else if (!result && diagnostics == null) {
                    break;
                }
            }
            return result;
        } finally {
            context.put(VALIDATE_RECURSIVELY, requested);
        }
    }
}
