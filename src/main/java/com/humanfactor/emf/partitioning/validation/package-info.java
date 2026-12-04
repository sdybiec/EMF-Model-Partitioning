// SPDX-License-Identifier: EPL-2.0

/**
 * Validating a partitioned model with EMF's {@code Diagnostician}.
 *
 * <p>{@link com.humanfactor.emf.partitioning.validation.ResolvingDiagnostician} validates a model whose containment
 * crosses resources without the false "unresolved proxy" errors and the exception EMF's default mode gives on one,
 * in plain EMF as in Tessera. {@link com.humanfactor.emf.partitioning.core.DefaultPartitionManager#validate} runs it
 * as one operation with eviction suspended for the pass.
 */
package com.humanfactor.emf.partitioning.validation;
