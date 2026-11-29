// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.examples.codegen;

import java.io.File;

import org.eclipse.emf.codegen.ecore.generator.Generator;
import org.eclipse.emf.codegen.ecore.genmodel.GenModel;
import org.eclipse.emf.codegen.ecore.genmodel.GenModelPackage;
import org.eclipse.emf.codegen.ecore.genmodel.generator.GenBaseGeneratorAdapter;
import org.eclipse.emf.codegen.ecore.genmodel.generator.GenModelGeneratorAdapterFactory;
import org.eclipse.emf.common.util.BasicMonitor;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.URIConverter;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.EcoreResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

/**
 * Regenerates the tutorial's typed EMF model from {@code extlibrary.genmodel}.
 *
 * <p>This is the authentic EMF developer workflow the tutorial teaches: an {@code .ecore}
 * metamodel plus an {@code .genmodel} (code-generation settings) produce typed Java — interfaces
 * with real getters ({@code library.getBranches()}), an {@code *Impl} for each class, a factory,
 * and a package descriptor. The generated sources are checked in (standard EMF practice); rerun
 * this only after editing the metamodel.
 *
 * <p>It runs <b>headless</b> (no Eclipse), which requires two non-obvious steps this class
 * demonstrates: registering {@link GenModelGeneratorAdapterFactory} on the generator (normally
 * contributed by an Eclipse extension point), and mapping the genmodel's {@code platform:/resource}
 * model directory onto the real project root so output lands on disk.
 *
 * <p>Run it via the {@code codegen} Maven profile (which adds the code-generator dependency):
 * <pre>
 *   mvn -q -Pcodegen compile exec:java
 * </pre>
 * Optional args: {@code [genmodelPath] [projectRoot]} (defaults:
 * {@code src/main/resources/extlibrary.genmodel} and the current directory).
 */
public final class ExtlibCodegen {

    /** The {@code /tessera} project name in the genmodel's {@code modelDirectory}. */
    private static final String PROJECT = "tessera";

    private ExtlibCodegen() {
    }

    public static void main(String[] args) throws Exception {
        String genmodelPath = args.length > 0 ? args[0] : "src/main/resources/extlibrary.genmodel";
        File projectRoot = new File(args.length > 1 ? args[1] : ".").getCanonicalFile();

        ResourceSet rs = new ResourceSetImpl();
        rs.getResourceFactoryRegistry().getExtensionToFactoryMap().put("ecore", new EcoreResourceFactoryImpl());
        rs.getResourceFactoryRegistry().getExtensionToFactoryMap().put("genmodel", new XMIResourceFactoryImpl());
        rs.getPackageRegistry().put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
        rs.getPackageRegistry().put(GenModelPackage.eNS_URI, GenModelPackage.eINSTANCE);

        Resource resource = rs.getResource(URI.createFileURI(new File(genmodelPath).getCanonicalPath()), true);
        GenModel genModel = (GenModel) resource.getContents().get(0);
        genModel.reconcile();
        genModel.setCanGenerate(true);

        // The genmodel writes to platform:/resource/tessera/…; point that at the real project root.
        URIConverter.URI_MAP.put(
                URI.createURI("platform:/resource/" + PROJECT + "/"),
                URI.createFileURI(projectRoot.getPath() + "/"));

        Generator generator = new Generator();
        generator.getAdapterFactoryDescriptorRegistry()
                .addDescriptor(GenModelPackage.eNS_URI, GenModelGeneratorAdapterFactory.DESCRIPTOR);
        generator.setInput(genModel);

        Diagnostic diagnostic = generator.generate(
                genModel, GenBaseGeneratorAdapter.MODEL_PROJECT_TYPE, new BasicMonitor.Printing(System.out));

        if (diagnostic.getSeverity() != Diagnostic.OK) {
            System.err.println(diagnostic);
            throw new IllegalStateException("code generation reported " + diagnostic.getSeverity());
        }

        // EMF's model-project generation also writes Eclipse-plugin scaffolding (MANIFEST.MF,
        // plugin.xml, build.properties, plugin.properties) at the project root. This is a Maven
        // project, not an Eclipse plugin, so remove that scaffolding to keep the tree clean.
        deleteQuietly(new File(projectRoot, "plugin.xml"));
        deleteQuietly(new File(projectRoot, "plugin.properties"));
        deleteQuietly(new File(projectRoot, "build.properties"));
        deleteQuietly(new File(projectRoot, "META-INF/MANIFEST.MF"));
        deleteQuietly(new File(projectRoot, "META-INF"));

        System.out.println("Generated the extlibrary model under " + projectRoot + "/src/main/java");
    }

    private static void deleteQuietly(File file) {
        if (file.exists() && !file.delete()) {
            System.err.println("warning: could not delete generated scaffolding " + file);
        }
    }
}
