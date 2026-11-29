// SPDX-License-Identifier: EPL-2.0

/**
 * Developer tutorial (see {@code docs/tutorial.md}). A runnable, narrated walkthrough of Tessera's
 * core loop — partition a monolithic model, query it cold with lazy cross-partition loading, bound
 * memory with eviction, and re-partition on edit — driven against the <em>generated</em> typed
 * extended-library model in {@link com.humanfactor.emf.partitioning.examples.extlib}.
 *
 * <p>{@link com.humanfactor.emf.partitioning.examples.tutorial.LibraryTutorial} is the walkthrough;
 * {@link com.humanfactor.emf.partitioning.examples.tutorial.SampleLibrary} builds the sample data.
 * The companion test exercises every step, so the tutorial stays honest as the API evolves.
 */
package com.humanfactor.emf.partitioning.examples.tutorial;
