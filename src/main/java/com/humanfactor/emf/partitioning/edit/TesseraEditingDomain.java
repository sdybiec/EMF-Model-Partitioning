// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.edit;

import com.humanfactor.emf.partitioning.core.PartitionManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.eclipse.emf.common.command.Command;
import org.eclipse.emf.common.command.CommandStack;
import org.eclipse.emf.common.command.UnexecutableCommand;
import org.eclipse.emf.common.notify.AdapterFactory;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.edit.command.CommandParameter;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.edit.domain.AdapterFactoryEditingDomain;
import org.eclipse.emf.edit.domain.IEditingDomainProvider;

/**
 * An {@link AdapterFactoryEditingDomain} over a {@link PartitionManager}'s resource set, whose commands act on the
 * live objects. Every command EMF.Edit builds goes through {@link #createCommand}: {@code SetCommand.create},
 * {@code AddCommand.create}, {@code RemoveCommand.create}, {@code DeleteCommand.create} and the rest. There, each dead
 * copy among the command's owner, value and collection is replaced by its live object, with
 * {@link PartitionManager#current}. So an application that keeps a selection across an eviction, and builds a command
 * on it as it always has, changes the model, where a plain editing domain's command would fail on the dead copy, and
 * {@code BasicCommandStack} would only log it.
 *
 * <p>When the owner is gone (deleted, or its partition removed) the command is unexecutable, as a command on an
 * object no longer in the model is. A gone value or element is left as it is, for the command to judge.
 *
 * @since 2.5.0
 */
public class TesseraEditingDomain extends AdapterFactoryEditingDomain {

    private final PartitionManager manager;

    /**
     * An editing domain over {@code manager}'s resource set, with {@code adapterFactory} and {@code commandStack}.
     * It registers itself on the resource set, unless a domain already is, so that EMF.Edit finds it from the model's
     * objects ({@link AdapterFactoryEditingDomain#getEditingDomainFor(EObject)}): a property sheet that finds no domain
     * changes an object directly, with no command to undo and no change on the command stack.
     */
    public TesseraEditingDomain(AdapterFactory adapterFactory, CommandStack commandStack, PartitionManager manager) {
        super(adapterFactory, commandStack, manager.resourceSet());
        this.manager = manager;
        if (EcoreUtil.getExistingAdapter(resourceSet, IEditingDomainProvider.class) == null) {
            resourceSet.eAdapters().add(new EditingDomainProvider(this));
        }
    }

    /** The manager whose model this domain edits. */
    public PartitionManager manager() {
        return manager;
    }

    @Override
    public Command createCommand(Class<? extends Command> commandClass, CommandParameter parameter) {
        Object owner = parameter.getOwner();
        Object liveOwner = live(owner);
        if (owner != null && liveOwner == null) {
            return UnexecutableCommand.INSTANCE; // the owner was deleted, or its partition removed
        }
        Object value = parameter.getValue();
        Object liveValue = value == null ? null : Objects.requireNonNullElse(live(value), value);
        Collection<?> collection = parameter.getCollection();
        Collection<?> liveCollection = collection == null ? null : liveAll(collection);
        if (liveOwner == owner && liveValue == value && liveCollection == collection) {
            return super.createCommand(commandClass, parameter);
        }
        CommandParameter resolved = new CommandParameter(liveOwner, parameter.getFeature(), liveValue,
                liveCollection, parameter.getIndex());
        return super.createCommand(commandClass, resolved);
    }

    /** The live object for {@code object}: itself unless it is a dead copy; {@code null} if it is gone. */
    private Object live(Object object) {
        return object instanceof EObject eObject && eObject.eIsProxy() ? manager.current(eObject) : object;
    }

    /** {@code collection} with each dead copy replaced by its live object; the same collection if none was dead. */
    private Collection<?> liveAll(Collection<?> collection) {
        List<Object> resolved = new ArrayList<>(collection.size());
        boolean changed = false;
        for (Object element : collection) {
            Object live = element == null ? null : Objects.requireNonNullElse(live(element), element);
            changed |= live != element;
            resolved.add(live);
        }
        return changed ? resolved : collection;
    }
}
