// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.junit.jupiter.api.Test;

import com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage;
import com.humanfactor.emf.partitioning.internal.sidecar.SidecarPackage;

/**
 * The diagrams of docs/partitions.md, "How Tessera manages partitions", generated from the code they show (design
 * review, section 18): the lifecycle from {@link PartitionState#mayBecome}, the bookkeeping's class diagram from
 * {@code tessera-bookkeeping.ecore}, and the sidecars' from {@code tessera-sidecar.ecore}. Each sits on the page
 * between {@code <!-- generated: NAME -->} and {@code <!-- end generated -->}; this test fails when one differs
 * from what the code generates now. {@code -Ddocs.update=true} writes them instead.
 */
class PartitionsPageDiagramsTest {

    static final Path PAGE = Path.of("docs", "partitions.md");

    private static final Pattern BLOCK = Pattern.compile(
            "(<!-- generated: (?<name>[a-z-]+) -->\\n)(?<body>.*?)(<!-- end generated -->)", Pattern.DOTALL);

    /**
     * What makes each transition the lifecycle allows, as the page labels it. A transition the code allows and this
     * does not name fails the test: say what makes it, here, and the page shows it.
     */
    static final Map<String, String> EVENTS = new LinkedHashMap<>();

    static {
        EVENTS.put("NEW>LOADED", "saved");
        EVENTS.put("NEW>DELETED", "deleted, merged, or its split undone");
        EVENTS.put("NEW>RELEASED", "released with its model");
        EVENTS.put("LOADED>EVICTED", "evicted, its objects proxies");
        EVENTS.put("LOADED>DELETED", "deleted or merged");
        EVENTS.put("LOADED>RELEASED", "released with its model");
        EVENTS.put("EVICTED>LOADED", "loaded again, on access");
        EVENTS.put("EVICTED>DELETED", "deleted or merged");
        EVENTS.put("EVICTED>RELEASED", "released with its model");
    }

    /** The lifecycle as a Mermaid state diagram: how a partition is first registered, then every transition. */
    static String lifecycle() {
        StringBuilder out = new StringBuilder("```mermaid\nstateDiagram-v2\n");
        out.append("    [*] --> NEW: made by a split, or a new fragment root at a save\n");
        out.append("    [*] --> LOADED: loaded from the store\n");
        List<String> unnamed = new ArrayList<>();
        for (PartitionState from : PartitionState.values()) {
            for (PartitionState to : PartitionState.values()) {
                if (from == to || !from.mayBecome(to)) {
                    continue; // a state set again is no transition to draw
                }
                String event = EVENTS.get(from + ">" + to);
                if (event == null) {
                    unnamed.add(from + ">" + to);
                } else {
                    out.append("    ").append(from).append(" --> ").append(to).append(": ").append(event)
                            .append('\n');
                }
            }
        }
        if (!unnamed.isEmpty()) {
            fail("transitions the lifecycle allows that the page does not name; add them to EVENTS: " + unnamed);
        }
        for (String transition : EVENTS.keySet()) {
            String[] states = transition.split(">");
            assertTrue(PartitionState.valueOf(states[0]).mayBecome(PartitionState.valueOf(states[1])),
                    transition + " is named on the page but the lifecycle no longer allows it");
        }
        return out.append("```\n").toString();
    }

    /** {@code pkg} as a Mermaid class diagram: classes, attributes, enums, supertypes and references. */
    static String classes(EPackage pkg) {
        StringBuilder out = new StringBuilder("```mermaid\nclassDiagram\n");
        List<String> relations = new ArrayList<>();
        for (EClassifier classifier : pkg.getEClassifiers()) {
            out.append("    class ").append(classifier.getName()).append(" {\n");
            if (classifier instanceof EEnum enumeration) {
                out.append("        <<enumeration>>\n");
                for (EEnumLiteral literal : enumeration.getELiterals()) {
                    out.append("        ").append(literal.getName()).append('\n');
                }
            } else if (classifier instanceof EClass eClass) {
                if (eClass.isAbstract()) {
                    out.append("        <<abstract>>\n");
                }
                for (EAttribute attribute : eClass.getEAttributes()) {
                    out.append("        ").append(attribute.getName()).append(" : ")
                            .append(attribute.getEAttributeType().getName())
                            .append(attribute.isMany() ? "[*]" : "")
                            .append(attribute.isID() ? ", ID" : "")
                            .append(attribute.isTransient() ? ", transient" : "").append('\n');
                }
                for (EClass superType : eClass.getESuperTypes()) {
                    relations.add("    " + superType.getName() + " <|-- " + eClass.getName());
                }
                for (EReference reference : eClass.getEReferences()) {
                    EReference opposite = reference.getEOpposite();
                    if (opposite != null && opposite.getName().compareTo(reference.getName()) < 0) {
                        continue; // a pair of opposites is drawn once, from the name first in order
                    }
                    String arrow = reference.isContainment() ? "*--" : opposite != null ? "--" : "-->";
                    String label = opposite == null ? reference.getName()
                            : reference.getName() + " / " + opposite.getName();
                    relations.add("    " + eClass.getName() + " " + arrow + " \"" + bounds(reference) + "\" "
                            + reference.getEReferenceType().getName() + " : " + label);
                }
            } else {
                out.append("        <<datatype>>\n");
            }
            out.append("    }\n");
        }
        relations.forEach(relation -> out.append(relation).append('\n'));
        return out.append("```\n").toString();
    }

    private static String bounds(EStructuralFeature feature) {
        int lower = feature.getLowerBound();
        int upper = feature.getUpperBound();
        String high = upper == EStructuralFeature.UNBOUNDED_MULTIPLICITY ? "*" : String.valueOf(upper);
        return lower == upper ? high : lower + ".." + high;
    }

    static Map<String, String> generated() {
        Map<String, String> diagrams = new LinkedHashMap<>();
        diagrams.put("bookkeeping", classes(BookkeepingPackage.eINSTANCE));
        diagrams.put("lifecycle", lifecycle());
        diagrams.put("sidecars", classes(SidecarPackage.eINSTANCE));
        return diagrams;
    }

    @Test
    void thePagesDiagramsAreWhatTheCodeGenerates() throws IOException {
        // The repository's text is LF (.gitattributes), but a clone made before that, or with core.autocrlf on
        // Windows, may hold the page with CRLF: compare, and rewrite, in LF either way.
        String page = Files.readString(PAGE, StandardCharsets.UTF_8).replace("\r\n", "\n");
        Map<String, String> diagrams = generated();
        Matcher matcher = BLOCK.matcher(page);
        StringBuilder rewritten = new StringBuilder();
        List<String> found = new ArrayList<>();
        List<String> stale = new ArrayList<>();
        while (matcher.find()) {
            String name = matcher.group("name");
            String diagram = diagrams.get(name);
            if (diagram == null) {
                fail("docs/partitions.md has a generated block '" + name + "' that nothing generates");
            }
            found.add(name);
            if (!diagram.equals(matcher.group("body"))) {
                stale.add(name);
            }
            matcher.appendReplacement(rewritten, Matcher.quoteReplacement(matcher.group(1) + diagram + matcher.group(4)));
        }
        matcher.appendTail(rewritten);
        assertEquals(List.copyOf(diagrams.keySet()), found, "the page has each generated diagram, once, in order");
        if (Boolean.getBoolean("docs.update")) {
            Files.writeString(PAGE, rewritten.toString(), StandardCharsets.UTF_8);
            return;
        }
        assertTrue(stale.isEmpty(), "docs/partitions.md's diagrams " + stale + " differ from what the code "
                + "generates: run mvn test -Dtest=PartitionsPageDiagramsTest -Ddocs.update=true and commit the page");
    }
}
