// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.util.EcoreUtil;

import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator;
import com.humanfactor.emf.partitioning.benchmark.data.ExtendedLibraryGenerator.HubPolicy;
import com.humanfactor.emf.partitioning.benchmark.data.LibraryMetamodel;
import com.humanfactor.emf.partitioning.benchmark.runner.Configuration;
import com.humanfactor.emf.partitioning.benchmark.runner.Profile;
import com.humanfactor.emf.partitioning.benchmark.runner.Recorder;
import com.humanfactor.emf.partitioning.benchmark.runner.Scenario;

/**
 * Small update and save, H2's workload (docs/research/experiment-plan.md, workstream 3): open the model
 * cold, change one partition, and save. H2 predicts that a split model's save cost tracks the changed
 * partitions (here one), while the monolith rewrites everything.
 *
 * <p>Change kinds, each a configuration of its own ({@code change_kind}), on branch {@value #BRANCH}'s
 * first book:
 * <ul>
 *   <li>{@code A}: edit an attribute, the book's title;</li>
 *   <li>{@code S}: add an object inside the partition, a new loan of that book to the branch's first
 *       borrower (both in the same branch, so only that branch's partition changes).</li>
 * </ul>
 * k = 1 changed partition, in a cold-open session: only the partitions the change touches are loaded.
 * Opening and navigating are untimed. Timed: {@code update_save_time} (the change and the save) and
 * {@code save_time} (the save alone). {@code files_written} and {@code bytes_written} count every file
 * the save writes ({@link IoCounter}), Tessera's sidecars included; {@code sidecar_files_written} and
 * {@code sidecar_bytes_written} are the sidecars' share, and {@code files_deleted} the files the save
 * removed. Every iteration starts from a fresh copy of the model, so each saves the same change.
 *
 * <p><b>Write amplification</b> is {@code bytes_written} over {@code logical_bytes_changed}: the UTF-8
 * size of the changed object's own XMI element after the change, its start tag with every attribute and
 * cross-reference set (references as bare IDs, as the monolith writes them) and no children
 * ({@link #logicalBytes}). It is computed from the object, so it is the same in every mode.
 */
public final class UpdateSaveScenario implements Scenario {

    static final String NAME = "update-save";
    static final int BRANCH = 2;
    static final List<String> CHANGE_KINDS = List.of("A", "S");

    /** Per profile: target sizes, warmup and measured iterations. */
    private record Design(List<Long> sizes, int warmup, int iterations) {
    }

    private static final Map<Profile, Design> DESIGN = Map.of(
            Profile.SMOKE, new Design(List.of(500L), 1, 2),
            Profile.FULL, new Design(ScenarioSupport.FULL_SIZES, 5, 20));

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Configuration> configurations(Profile profile) {
        Design design = DESIGN.get(profile);
        List<Configuration> configs = new ArrayList<>();
        if (design == null) {
            return configs; // no cells in this profile (the pilot)
        }
        for (long size : design.sizes()) {
            for (HubPolicy hub : ScenarioSupport.HUB_POLICIES) {
                ExtendedLibraryGenerator.Config model = ScenarioSupport.model(hub, size);
                for (String kind : CHANGE_KINDS) {
                    configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, Configuration.MONOLITH,
                            ScenarioSupport.NONE, model, null, null, Map.of()).withChangeKind(kind)
                            .withIterations(design.warmup(), design.iterations()), profile, ScenarioSupport.WARM_FORKS));
                    for (String mode : ScenarioSupport.SPLIT_MODES) {
                        configs.add(ScenarioSupport.forks(ScenarioSupport.configuration(NAME, mode,
                                ScenarioSupport.BRANCH, model, null, null, Map.of()).withChangeKind(kind)
                                .withIterations(design.warmup(), design.iterations()), profile, ScenarioSupport.WARM_FORKS));
                    }
                }
            }
        }
        return ScenarioSupport.inAccessModes(configs, profile);
    }

    @Override
    public void prepare(Configuration config, Path directory) throws IOException {
        ScenarioSupport.persist(config, directory);
    }

    @Override
    public void measure(Configuration config, Path directory, Recorder recorder) throws IOException {
        ScenarioSupport.ColdModel cold = ScenarioSupport.coldModel(config, directory);
        LibraryMetamodel mm = cold.mm();
        EObject root = cold.open();
        EObject[] picked = cold.read(() -> {
            EObject branch = cold.branch(root, BRANCH);
            return new EObject[] {branch, mm.many(branch, mm.books).get(0), mm.many(branch, mm.borrowers).get(0)};
        });
        EObject branch = picked[0];
        EObject book = picked[1];
        EObject borrower = picked[2];
        IoCounter io = IoCounter.install(cold.resourceSet());

        long start = System.nanoTime();
        EObject changedObject = config.changeKind().equals("A") ? book : mm.create(mm.loan);
        cold.edit(() -> { // under EMF Transaction, one command, as an application's edit
            if (config.changeKind().equals("A")) {
                mm.set(book, mm.bookTitle, book.eGet(mm.bookTitle) + " (revised)");
            } else {
                EObject loan = changedObject;
                mm.set(loan, mm.loanCheckoutDate, 1_800_000_000_000L);
                mm.set(loan, mm.loanDueDate, 1_800_000_000_000L + 21L * 24 * 3600 * 1000);
                mm.set(loan, mm.loanReturned, Boolean.FALSE);
                mm.set(loan, mm.loanItem, book);
                mm.set(loan, mm.loanBorrower, borrower);
                mm.add(branch, mm.loans, loan);
            }
        });
        long changed = System.nanoTime();
        cold.save();
        long end = System.nanoTime();

        recorder.record("update_save_time", end - start, "ns");
        recorder.record("save_time", end - changed, "ns");
        recorder.record("files_written", io.filesWritten(), "count");
        recorder.record("bytes_written", io.bytesWritten(), "bytes");
        recorder.record("sidecar_files_written", io.sidecarFilesWritten(), "count");
        recorder.record("sidecar_bytes_written", io.sidecarBytesWritten(), "bytes");
        recorder.record("files_deleted", io.filesDeleted(), "count");
        long logical = logicalBytes(changedObject);
        recorder.record("logical_bytes_changed", logical, "bytes");
        recorder.record("write_amplification", (double) io.bytesWritten() / logical, "ratio");
        cold.recordModel(recorder);
    }

    /**
     * The UTF-8 size of {@code object}'s own XMI element: {@code <feature xmi:id="..." a="..." r="..."/>},
     * with every attribute and non-containment reference that is set, references written as the
     * targets' IDs, and no children. Mode-independent: it reads the object, not a file.
     */
    static long logicalBytes(EObject object) {
        StringBuilder element = new StringBuilder("<").append(object.eContainmentFeature().getName())
                .append(" xmi:id=\"").append(escape(idOf(object))).append('"');
        for (EAttribute attribute : object.eClass().getEAllAttributes()) {
            if (!attribute.isTransient() && !attribute.isDerived() && object.eIsSet(attribute) && !attribute.isMany()) {
                element.append(' ').append(attribute.getName()).append("=\"").append(escape(
                        EcoreUtil.convertToString(attribute.getEAttributeType(), object.eGet(attribute)))).append('"');
            }
        }
        for (EReference reference : object.eClass().getEAllReferences()) {
            if (reference.isContainment() || reference.isContainer() || reference.isTransient()
                    || reference.isDerived() || !object.eIsSet(reference)) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            Object value = object.eGet(reference, false);
            for (Object target : reference.isMany() ? (List<?>) value : List.of(value)) {
                ids.add(idOf((EObject) target));
            }
            element.append(' ').append(reference.getName()).append("=\"").append(escape(String.join(" ", ids)))
                    .append('"');
        }
        return element.append("/>").toString().getBytes(StandardCharsets.UTF_8).length;
    }

    /** An object's {@code xmi:id}, or a proxy's URI fragment, without resolving it. */
    private static String idOf(EObject object) {
        if (object.eIsProxy()) {
            return ((InternalEObject) object).eProxyURI().fragment();
        }
        return object.eResource() instanceof XMLResource xml ? xml.getID(object) : null;
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
