// SPDX-License-Identifier: EPL-2.0

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Do the places that state a version agree, and does the tag match?
 *
 * <pre>
 *   java tools/VersionGate.java
 *   java tools/VersionGate.java --tag v1.0.1
 *   java tools/VersionGate.java --self-test
 * </pre>
 *
 * <h2>Why single-file Java and not a script</h2>
 *
 * <p>Two reasons, and the second is the one that replaced an earlier Python version of this file.
 *
 * <p>A comparison living in a workflow's YAML is a comparison nobody executed before it ran for
 * real, on the one commit where being wrong is least recoverable: a published version number cannot
 * be taken back. So it is a program, runnable by hand, and {@code --self-test} injects each drift
 * and insists the gate catches it.
 *
 * <p>And it is <b>Java</b> because every machine that can build this project already has a JDK,
 * which is not true of Python on Windows. {@code java tools/VersionGate.java} needs no install, no
 * virtualenv and no classpath: single-file source launching runs it directly. Sonoteca's
 * {@code tools/release/ReleaseChecks.java} made the same move for the same reason, away from shell
 * scripts that assumed GNU userland.
 *
 * <h2>What drifts here, and why it drifts silently</h2>
 *
 * <p>Tessera states its version in three places, one syntax:
 *
 * <pre>
 *   pom.xml                          &lt;version&gt;   the framework
 *   samples/project-tracker/pom.xml  &lt;version&gt;   the sample, its OWN product version
 *   samples/project-tracker/pom.xml  the &lt;version&gt; of its dependency on `partitioning`
 * </pre>
 *
 * <p>The third is the one that drifts, and it drifts <em>quietly</em>. The sample is deliberately a
 * standalone project (the view an external developer gets), so it is not a module of this reactor
 * and it pins the framework as an ordinary released artifact. Bump the framework and forget the
 * sample, and nothing breaks: the old release is still on GitHub Packages, so the sample keeps
 * building and keeps demonstrating the <em>previous</em> version. There is no error to notice. Only
 * an equality check notices.
 *
 * <p>The {@code bump} profile now moves both by one anchored rule, so this gate should never fire in
 * normal use. It stays because "should never" is the claim, not the evidence: a hand edit, a merge,
 * or a future surface the profile does not know about are all outside that rule.
 *
 * <p>The sample's own {@code <version>} is deliberately NOT checked against the framework's. It is a
 * separate product with its own groupId; coupling the two would invent a rule nobody asked for.
 */
public final class VersionGate {

  private static final String FRAMEWORK_ARTIFACT = "partitioning";
  private static final Path ROOT_POM = Path.of("pom.xml");
  private static final Path SAMPLE_POM = Path.of("samples", "project-tracker", "pom.xml");

  /** {@code <artifactId>partitioning</artifactId>} followed by its {@code <version>}. */
  private static final Pattern PINNED = Pattern.compile(
      "<artifactId>" + Pattern.quote(FRAMEWORK_ARTIFACT) + "</artifactId>\\s*<version>([^<]+)</version>");

  public static void main(String[] args) {
    String tag = null;
    boolean selfTest = false;
    Path repo = Path.of(".");
    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "--tag" -> tag = args[++i];
        case "--repo" -> repo = Path.of(args[++i]);
        case "--self-test" -> selfTest = true;
        default -> {
          System.err.println("usage: java tools/VersionGate.java [--tag vX.Y.Z] [--repo DIR] [--self-test]");
          System.exit(2);
        }
      }
    }
    System.exit(selfTest ? selfTest(repo) : report(repo, tag));
  }

  private static int report(Path repo, String tag) {
    List<String> failures;
    String stated;
    try {
      stated = frameworkVersion(repo);
      failures = check(repo, tag);
    } catch (GateException | UncheckedIOException unreadable) {
      System.out.println("::error::" + unreadable.getMessage());
      return 1;
    }
    if (!failures.isEmpty()) {
      failures.forEach(failure -> System.out.println("::error::" + failure));
      return 1;
    }
    System.out.println(tag == null
        ? "every stated version agrees on " + stated
        : "every stated version agrees on " + stated + " and the tag " + tag);
    return 0;
  }

  /** The version this project publishes: the root pom's own, which sits after its artifactId. */
  static String frameworkVersion(Path repo) {
    Matcher matched = PINNED.matcher(read(repo.resolve(ROOT_POM)));
    if (!matched.find()) {
      throw new GateException(ROOT_POM + " states no <version> after <artifactId>"
          + FRAMEWORK_ARTIFACT + "</artifactId>");
    }
    return matched.group(1).trim();
  }

  /** The version the standalone sample pins its dependency on the framework at. */
  static String samplePin(Path repo) {
    Matcher matched = PINNED.matcher(read(repo.resolve(SAMPLE_POM)));
    if (!matched.find()) {
      throw new GateException(SAMPLE_POM + " does not depend on " + FRAMEWORK_ARTIFACT
          + " with a <version>; the sample exists to demonstrate consuming it, and is standalone so "
          + "it has no parent to inherit one from");
    }
    return matched.group(1).trim();
  }

  /** Every disagreement; empty means the stated versions agree. */
  static List<String> check(Path repo, String tag) {
    List<String> failures = new ArrayList<>();
    String stated = frameworkVersion(repo);

    String pinned = samplePin(repo);
    if (!pinned.equals(stated)) {
      failures.add("the sample pins " + FRAMEWORK_ARTIFACT + " at " + pinned
          + ", but this project publishes " + stated + "."
          + "\n    " + ROOT_POM + " says " + stated
          + "\n    " + SAMPLE_POM + " says " + pinned
          + "\n  The sample is standalone on purpose, so nothing fails without this check: the older "
          + "release still resolves, and the sample would quietly demonstrate it. `mvn -Pbump "
          + "-Dnewversion=" + stated + " validate` moves both.");
    }

    if (tag != null) {
      String wanted = tag.startsWith("v") ? tag.substring(1) : tag;
      if (!wanted.equals(stated)) {
        failures.add("the release is tagged " + tag + " but " + ROOT_POM + " states " + stated
            + "; a published version number cannot be taken back, so the two must agree before "
            + "anything is deployed.");
      }
    }
    return failures;
  }

  /** Injects each drift this gate exists to catch, and insists the gate catches it. */
  private static int selfTest(Path repo) {
    String stated;
    try {
      stated = frameworkVersion(repo);
    } catch (GateException | UncheckedIOException unreadable) {
      System.out.println("::error::" + unreadable.getMessage());
      return 1;
    }
    System.out.println("self-test against the stated version " + stated);

    boolean ok = true;
    ok &= expectDetected("the sample's pin on the framework", repo, scratch -> {
      Path sample = scratch.resolve(SAMPLE_POM);
      String text = read(sample);
      Matcher matched = PINNED.matcher(text);
      if (!matched.find()) {
        return false;
      }
      write(sample, text.substring(0, matched.start(1)) + "0.0.0-drifted" + text.substring(matched.end(1)));
      return true;
    }, null);
    ok &= expectDetected("a tag that does not match the pom", repo, scratch -> true, "v0.0.0-drifted");

    if (!ok) {
      System.out.println("\na rule failed to detect its own injection; this gate is not guarding "
          + "what it claims");
      return 1;
    }
    System.out.println("\nevery rule detected its injection against the stated version " + stated);
    return 0;
  }

  private interface Injection {
    /** Mutates the copy; false when the file's shape has changed and the drift cannot be injected. */
    boolean into(Path scratch);
  }

  private static boolean expectDetected(String name, Path repo, Injection injection, String tag) {
    Path scratch = null;
    try {
      scratch = Files.createTempDirectory("version-gate");
      Path copy = scratch.resolve("repo");
      copyTree(repo, copy);
      if (!injection.into(copy)) {
        System.out.printf("  %-40s CANNOT INJECT (the pom's shape changed)%n", name);
        return false;
      }
      boolean detected = !check(copy, tag).isEmpty();
      System.out.printf("  %-40s %s%n", name, detected ? "ok" : "NOT DETECTED");
      return detected;
    } catch (IOException failure) {
      System.out.printf("  %-40s COULD NOT RUN (%s)%n", name, failure.getMessage());
      return false;
    } finally {
      deleteTree(scratch);
    }
  }

  // ---- files ------------------------------------------------------------------------------

  private static String read(Path file) {
    try {
      return Files.readString(file, StandardCharsets.UTF_8);
    } catch (IOException unreadable) {
      throw new UncheckedIOException("cannot read " + file, unreadable);
    }
  }

  private static void write(Path file, String text) {
    try {
      Files.writeString(file, text, StandardCharsets.UTF_8);
    } catch (IOException unwritable) {
      throw new UncheckedIOException("cannot write " + file, unwritable);
    }
  }

  /** Copies the two poms the gate reads; a full tree copy would drag target/ and .git with it. */
  private static void copyTree(Path from, Path to) throws IOException {
    for (Path relative : List.of(ROOT_POM, SAMPLE_POM)) {
      Path destination = to.resolve(relative);
      Files.createDirectories(destination.getParent());
      Files.copy(from.resolve(relative), destination);
    }
  }

  private static void deleteTree(Path root) {
    if (root == null) {
      return;
    }
    try (var walk = Files.walk(root)) {
      walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
        try {
          Files.deleteIfExists(path);
        } catch (IOException ignored) {
          // A temp directory left behind is not worth failing a version check over.
        }
      });
    } catch (IOException ignored) {
      // Likewise.
    }
  }

  /** A drift, or a pom that cannot be read as one. */
  static final class GateException extends RuntimeException {
    GateException(String message) {
      super(message);
    }
  }

  private VersionGate() {}
}
