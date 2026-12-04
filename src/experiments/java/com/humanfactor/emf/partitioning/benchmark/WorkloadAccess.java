// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;

import org.eclipse.emf.ecore.resource.ResourceSet;

import com.humanfactor.emf.partitioning.access.ModelAccessStrategy;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;

/**
 * How a scenario's workload reaches the model, by the configuration's access mode (spec §11, §12.4):
 * <ul>
 *   <li>{@link Configuration#PLAIN}: directly, as plain EMF code does ({@link #PLAIN});</li>
 *   <li>{@link Configuration#EMF_TRANSACTION}: in an EMF Transaction editing domain over the model's resource set,
 *       in every mode, as an application built on EMF Transaction does. Each read runs in a read transaction
 *       ({@code runExclusive}), and each edit as a command on the domain's command stack, recording undo. The
 *       monolith and the hand-split get EMF Transaction's own editing domain; Tessera, the domain of its
 *       {@code EmfTransactionModelAccessStrategy}.</li>
 * </ul>
 *
 * <p>EMF Transaction is compiled only with {@code -Pemf-transaction}, so its implementation lives in that
 * profile's test sources ({@code src/emf-transaction/test}) and is looked up by name.
 */
public interface WorkloadAccess {

    /** Run {@code read}: directly, or in a read transaction. */
    <T> T read(Supplier<T> read);

    /** Run {@code edit}: directly, or as a command on the editing domain's command stack. */
    void edit(Runnable edit);

    /** Plain access: reads and edits run as they are. */
    WorkloadAccess PLAIN = new WorkloadAccess() {
        @Override
        public <T> T read(Supplier<T> read) {
            return read.get();
        }

        @Override
        public void edit(Runnable edit) {
            edit.run();
        }
    };

    /** The EMF Transaction implementation's class, in {@code src/emf-transaction/test}. */
    String TRANSACTIONAL = "com.humanfactor.emf.partitioning.benchmark.TransactionalWorkloadAccess";

    /** Tessera's EMF Transaction access strategy, compiled only with {@code -Pemf-transaction}. */
    String TRANSACTION_STRATEGY = "com.humanfactor.emf.partitioning.access.EmfTransactionModelAccessStrategy";

    /**
     * The environment variable that leaves EMF Transaction out of a run: {@code EXPERIMENT_ACCESS=PLAIN}. A full
     * run otherwise refuses to start without it on the class path ({@link #modes}).
     */
    String ACCESS_ENV = "EXPERIMENT_ACCESS";

    /**
     * The access modes a run measures (spec §12.4): plain, and EMF Transaction where it is on the class path
     * ({@code -Pemf-transaction}). A full run covers both, and refuses to start without EMF Transaction unless
     * {@value #ACCESS_ENV}{@code =PLAIN} leaves it out on purpose; other profiles cover what is there.
     */
    static List<String> modes(Profile profile) {
        String only = System.getenv(ACCESS_ENV);
        if (only != null && !only.isBlank()) {
            String mode = only.strip().toLowerCase(Locale.ROOT);
            if (!Configuration.ACCESS_MODES.contains(mode)) {
                throw new IllegalArgumentException(ACCESS_ENV + " must be one of " + Configuration.ACCESS_MODES
                        + " (any case): " + only);
            }
            if (mode.equals(Configuration.EMF_TRANSACTION) && !WorkloadAccess.transactionAvailable()) {
                throw new IllegalStateException(ACCESS_ENV + "=" + only + " needs -Pemf-transaction");
            }
            return List.of(mode);
        }
        if (WorkloadAccess.transactionAvailable()) {
            return Configuration.ACCESS_MODES;
        }
        if (profile == Profile.FULL) {
            throw new IllegalStateException("a full run measures plain access and EMF Transaction (spec §12.4): run"
                    + " with -Pexperiments,emf-transaction, or set " + ACCESS_ENV + "=PLAIN to leave EMF Transaction"
                    + " out on purpose");
        }
        return List.of(Configuration.PLAIN);
    }

    /** Whether EMF Transaction, and so the {@link Configuration#EMF_TRANSACTION} arm, is on the class path. */
    static boolean transactionAvailable() {
        try {
            Class.forName(TRANSACTIONAL, false, WorkloadAccess.class.getClassLoader());
            Class.forName(TRANSACTION_STRATEGY, false, WorkloadAccess.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** Access for the monolith or the hand-split: an EMF Transaction editing domain over {@code resourceSet}. */
    static WorkloadAccess over(Configuration config, ResourceSet resourceSet) {
        return config.transactional() ? (WorkloadAccess) invoke(TRANSACTIONAL, "over", ResourceSet.class, resourceSet)
                : PLAIN;
    }

    /** Access for Tessera: the editing domain of its manager's access {@code strategy}. */
    static WorkloadAccess of(Configuration config, ModelAccessStrategy strategy) {
        return config.transactional()
                ? (WorkloadAccess) invoke(TRANSACTIONAL, "of", ModelAccessStrategy.class, strategy) : PLAIN;
    }

    /** Tessera's access strategy for {@code config}: plain, or EMF Transaction's over the manager's resource set. */
    static Function<ResourceSet, ModelAccessStrategy> tesseraStrategy(Configuration config) {
        if (!config.transactional()) {
            return resourceSet -> new com.humanfactor.emf.partitioning.access.PlainModelAccessStrategy();
        }
        return resourceSet -> (ModelAccessStrategy) invoke(TRANSACTION_STRATEGY, "over", ResourceSet.class, resourceSet);
    }

    private static Object invoke(String type, String method, Class<?> parameter, Object argument) {
        try {
            return Class.forName(type).getMethod(method, parameter).invoke(null, argument);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("the " + Configuration.EMF_TRANSACTION
                    + " access mode needs EMF Transaction on the class path: run with -Pemf-transaction", e);
        }
    }
}
