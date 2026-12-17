// SPDX-License-Identifier: EPL-2.0

/**
 * The eviction test kit: runs an application's own script of what it does with its model on a model in one resource,
 * with no Tessera, and on the same model under Tessera, without eviction and under eviction budgets, and reports where
 * they differ. See {@link com.humanfactor.emf.partitioning.testkit.EvictionTestKit}.
 *
 * <p>It does not depend on a test framework: a report's {@code assertNoDifferences} throws an {@link AssertionError},
 * which JUnit and TestNG both report as a failure.
 *
 * @since 2.5.0
 */
package com.humanfactor.emf.partitioning.testkit;
