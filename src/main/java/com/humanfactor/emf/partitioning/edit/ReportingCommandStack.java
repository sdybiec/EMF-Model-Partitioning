// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import java.util.Objects;
import java.util.function.Consumer;
import org.eclipse.emf.common.command.BasicCommandStack;

/**
 * A {@link BasicCommandStack} that hands each exception a command throws to the application. {@code BasicCommandStack}
 * catches an exception in {@code execute}, {@code undo} or {@code redo} and only logs it, so the user is not told that
 * an edit was not made: under an eviction budget, an edit to a dead copy fails that way (Tessera throws
 * {@code StaleObjectException}). Here the application decides: show it, or rethrow it.
 *
 * @since 2.5.0
 */
public class ReportingCommandStack extends BasicCommandStack {

    private final Consumer<? super Exception> onError;

    /** A command stack that gives each exception a command throws to {@code onError}. */
    public ReportingCommandStack(Consumer<? super Exception> onError) {
        this.onError = Objects.requireNonNull(onError, "onError");
    }

    /** A command stack that rethrows each exception a command throws, wrapped if it is checked. */
    public static ReportingCommandStack rethrowing() {
        return new ReportingCommandStack(exception -> {
            throw exception instanceof RuntimeException runtime ? runtime : new IllegalStateException(exception);
        });
    }

    @Override
    protected void handleError(Exception exception) {
        onError.accept(exception);
    }
}
