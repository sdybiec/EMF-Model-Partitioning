// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

/**
 * Monolith-mode resources for the experiments: XMI with UUIDs ({@code xmi:id}), as Tessera's partition
 * resources use, so the monolith and Tessera serialize the same information
 * (docs/research/experiment-plan.md, "What is held equal across modes"). Also the XMI load options
 * every mode uses.
 */
public final class UuidXmi {

    private UuidXmi() {
    }

    /**
     * Give {@code resourceSet} the load options every mode uses, {@link XmiOptions#LOAD}, as its default
     * load options. Resources loaded through the resource set get them: {@code getResource(uri, true)} and
     * proxy resolution, which is how every scenario loads. Tessera loads referrer partitions for
     * structural moves with an empty options map of its own, which this cannot reach.
     */
    public static void useLoadOptions(ResourceSet resourceSet) {
        resourceSet.getLoadOptions().putAll(XmiOptions.LOAD);
    }

    /** A resource set whose XMI resources use UUIDs, with {@code model}'s package registered. */
    static ResourceSet resourceSet(BenchmarkModel model) {
        return resourceSet(model.pkg);
    }

    /** A resource set whose XMI resources use UUIDs, with {@code pkg} registered. */
    public static ResourceSet resourceSet(EPackage pkg) {
        ResourceSet resourceSet = new ResourceSetImpl();
        XMIResourceFactoryImpl uuidXmi = new XMIResourceFactoryImpl() {
            @Override
            public Resource createResource(URI uri) {
                return new XMIResourceImpl(uri) {
                    @Override
                    protected boolean useUUIDs() {
                        return true;
                    }
                };
            }
        };
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap().put("xmi", uuidXmi);
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", uuidXmi);
        resourceSet.getPackageRegistry().put(pkg.getNsURI(), pkg);
        useLoadOptions(resourceSet);
        return resourceSet;
    }
}
