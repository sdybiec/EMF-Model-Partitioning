// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;

/**
 * Monolith-mode resources for the experiments: XMI with UUIDs ({@code xmi:id}), as Tessera's partition
 * resources use, so the monolith and Tessera serialize the same information
 * (docs/research/experiment-plan.md, "What is held equal across modes"). Also the XMI load options
 * every mode uses.
 */
final class UuidXmi {

    private UuidXmi() {
    }

    /**
     * Give {@code resourceSet} the load options every mode uses: {@link XMLResource#OPTION_DEFER_IDREF_RESOLUTION}.
     *
     * <p>Without it, every reference to an {@code xmi:id} the parser has not reached yet makes EMF scan
     * the whole resource ({@code ResourceImpl.getEObjectByID}), so loading is quadratic in the objects
     * of one resource. This model has such references everywhere ({@code Writer.books} lists books that
     * come later in the document), so with the default options a monolith takes 2.2 s to load at 10⁴
     * objects, 17 s at 3·10⁴, and does not finish in nine minutes at 10⁶. With the option, the
     * references are resolved once at the end of the load, against the complete ID map. A competent
     * EMF application loading large UUID models sets it, so the monolith baseline does too, and Tessera
     * and the hand-split get the same options for parity.
     *
     * <p>Resources loaded through the resource set get these options: {@code getResource(uri, true)}
     * and proxy resolution, which is how every scenario loads. Tessera loads referrer partitions for
     * structural moves with an empty options map of its own, which this cannot reach.
     */
    static void useLoadOptions(ResourceSet resourceSet) {
        resourceSet.getLoadOptions().put(XMLResource.OPTION_DEFER_IDREF_RESOLUTION, Boolean.TRUE);
    }

    /** A resource set whose XMI resources use UUIDs, with {@code model}'s package registered. */
    static ResourceSet resourceSet(BenchmarkModel model) {
        return resourceSet(model.pkg);
    }

    /** A resource set whose XMI resources use UUIDs, with {@code pkg} registered. */
    static ResourceSet resourceSet(EPackage pkg) {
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
