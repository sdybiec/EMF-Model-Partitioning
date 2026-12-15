// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.xmi.XMLResource;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;

/**
 * Writes the partition-size sweep's models as plain XMI files, so the Tessera Workbench's {@code bench} can measure
 * them as it would any user's model: the extended library, {@code SHARDED} hubs, medium locality, with every branch
 * scaled to a given number of objects (docs/research/proposal-workbench.md, phase 2's done-criterion).
 *
 * <p>Usage: {@code WorkbenchValidationModels <directory> <objects> <objects-per-branch,...> <seed>}. Writes
 * {@code library-n<objects>-s<objects-per-branch>.xmi} for each size; the metamodel is {@code extlibrary.ecore} on
 * the classpath, from {@code src/main/resources}.
 */
public final class WorkbenchValidationModels {

    private WorkbenchValidationModels() {
    }

    /**
     * Writes the models.
     *
     * @param args directory, model size in objects, comma-separated objects per branch, seed
     * @throws IOException if a model cannot be written
     */
    public static void main(String[] args) throws IOException {
        if (args.length != 4) {
            throw new IllegalArgumentException(
                    "usage: WorkbenchValidationModels <directory> <objects> <objects-per-branch,...> <seed>");
        }
        Path directory = Files.createDirectories(Path.of(args[0]));
        long objects = Long.parseLong(args[1]);
        long seed = Long.parseLong(args[3]);
        LibraryMetamodel mm = LibraryMetamodel.dynamic();
        List<String> written = new ArrayList<>();
        for (String perBranch : args[2].split(",")) {
            int s = Integer.parseInt(perBranch.trim());
            ExtendedLibraryGenerator.Config config = ExtendedLibraryGenerator.Config.defaults(seed, 1)
                    .withHubPolicy(HubPolicy.SHARDED, ScenarioSupport.REGION_SIZE)
                    .withObjectsPerBranch(s)
                    .withObjects(objects)
                    .withCrossPartitionProbability(
                            ScenarioSupport.crossPartitionProbability(Configuration.LOCALITY_MEDIUM));
            Path file = directory.resolve("library-n" + objects + "-s" + s + ".xmi");
            XMLResource resource = (XMLResource) UuidXmi.resourceSet(mm.pkg)
                    .createResource(URI.createFileURI(file.toString()));
            resource.getContents().add(new ExtendedLibraryGenerator(mm).generate(config).system());
            int count = ExtendedLibraryGenerator.assignIds(resource, config.seed());
            ScenarioSupport.saveMonolith(resource);
            written.add(file.getFileName() + ": " + count + " objects, " + config.branches() + " branches");
        }
        written.forEach(System.out::println);
    }
}
