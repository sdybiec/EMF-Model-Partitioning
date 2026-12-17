// SPDX-License-Identifier: EPL-2.0

/**
 * Helpers for applications built on EMF.Edit that use Tessera with an eviction budget, as the adoption guide
 * ({@code docs/emf-edit-guide.md}) describes. An object an application keeps across an eviction becomes a dead copy;
 * these take care of the changes every EMF.Edit application otherwise makes by hand:
 *
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.edit.TesseraEditingDomain}: commands built on a dead copy act on the
 *       live object;
 *   <li>{@link com.humanfactor.emf.partitioning.edit.ReportingCommandStack}: a command that fails is reported, not
 *       only logged;
 *   <li>{@link com.humanfactor.emf.partitioning.edit.ShownPartitions}: an eviction advisor for what the application
 *       shows;
 *   <li>{@link com.humanfactor.emf.partitioning.edit.EvictionRefresher}: one refresh of the views, on the UI thread,
 *       after partitions leave or return.
 * </ul>
 *
 * <p>They need EMF.Edit ({@code org.eclipse.emf:org.eclipse.emf.edit}), an optional dependency of Tessera: an
 * application that uses them depends on it already.
 *
 * @since 2.5.0
 */
package com.humanfactor.emf.partitioning.edit;
