// SPDX-License-Identifier: EPL-2.0

/**
 * A runnable end-to-end demonstration of Tessera.
 *
 * <p>{@link com.humanfactor.emf.partitioning.demo.TesseraDemo} partitions a sample
 * Library model into files, queries it cold (lazy-loading partitions on access and
 * following a cross-partition reference), bounds resident memory with LRU
 * eviction, and re-partitions incrementally after an edit — narrating each step.
 */
package com.humanfactor.emf.partitioning.demo;
