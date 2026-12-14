// SPDX-License-Identifier: EPL-2.0

/**
 * The Tessera Workbench: read-only tools for deciding how to partition a model.
 *
 * <p>{@link com.humanfactor.emf.partitioning.workbench.StructureProfiler} reports how a model would split under
 * candidate fragmenting references; {@link com.humanfactor.emf.partitioning.core.StoreInspection} reports what a
 * stored model holds; {@link com.humanfactor.emf.partitioning.workbench.WorkbenchReport} renders either as text or as
 * one self-contained HTML page; {@link com.humanfactor.emf.partitioning.workbench.ModelStatistics} and
 * {@link com.humanfactor.emf.partitioning.workbench.TwinGenerator} measure a model and build a synthetic twin of it;
 * {@link com.humanfactor.emf.partitioning.workbench.Workbench} is the command line.
 * Nothing in this package writes to a store or changes a model; a twin is a new model.
 *
 * @since 2.3.0
 */
package com.humanfactor.emf.partitioning.workbench;
