// SPDX-License-Identifier: EPL-2.0

package com.example.tracker.editor;

import java.util.Collection;
import java.util.function.UnaryOperator;
import org.eclipse.emf.common.notify.AdapterFactory;
import org.eclipse.emf.edit.provider.IItemLabelProvider;
import org.eclipse.emf.edit.provider.ITreeItemContentProvider;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.LabelProvider;

/**
 * The generated item providers as JFace providers, as EMF.Edit UI's {@code AdapterFactoryContentProvider} and
 * {@code AdapterFactoryLabelProvider} would give them. EMF.Edit UI is published only to Eclipse's p2 update sites, not
 * to Maven Central, so this sample, which builds from Central, has its own: just what a tree needs.
 *
 * <p>Children are asked of the {@linkplain #live live object}: an element the tree shows may be a dead copy of one
 * whose partition Tessera has evicted since. A label is read from the element as it is: a dead copy keeps its values,
 * so the tree goes on showing what it showed.
 */
final class ItemProviders {

    private final AdapterFactory adapterFactory;
    private final UnaryOperator<Object> live;

    /** Providers over {@code adapterFactory}; {@code live} gives the live object for an element, or {@code null}. */
    ItemProviders(AdapterFactory adapterFactory, UnaryOperator<Object> live) {
        this.adapterFactory = adapterFactory;
        this.live = live;
    }

    ITreeContentProvider content() {
        return new ITreeContentProvider() {
            @Override
            public Object[] getElements(Object input) {
                return input instanceof Object[] elements ? elements : getChildren(input);
            }

            @Override
            public Object[] getChildren(Object element) {
                Object object = live.apply(element);
                ITreeItemContentProvider provider = object == null ? null
                        : (ITreeItemContentProvider) adapterFactory.adapt(object, ITreeItemContentProvider.class);
                Collection<?> children = provider == null ? null : provider.getChildren(object);
                return children == null ? new Object[0] : children.toArray();
            }

            @Override
            public Object getParent(Object element) {
                ITreeItemContentProvider provider =
                        (ITreeItemContentProvider) adapterFactory.adapt(element, ITreeItemContentProvider.class);
                return provider == null ? null : provider.getParent(element);
            }

            @Override
            public boolean hasChildren(Object element) {
                // Asked of every element shown; answered from the element as it is, so showing the tree loads
                // nothing more than it shows. getChildren, asked when the user expands it, loads what it needs.
                ITreeItemContentProvider provider =
                        (ITreeItemContentProvider) adapterFactory.adapt(element, ITreeItemContentProvider.class);
                return provider != null && provider.hasChildren(element);
            }
        };
    }

    LabelProvider label() {
        return new LabelProvider() {
            @Override
            public String getText(Object element) {
                IItemLabelProvider provider =
                        (IItemLabelProvider) adapterFactory.adapt(element, IItemLabelProvider.class);
                return provider == null ? String.valueOf(element) : provider.getText(element);
            }
        };
    }
}
