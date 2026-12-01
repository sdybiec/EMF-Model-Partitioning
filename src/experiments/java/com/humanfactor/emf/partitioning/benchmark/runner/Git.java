// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * The commit a run measured, and whether the working tree differed from it.
 *
 * <p><b>Dirty</b> means any change to a tracked file, or any untracked file, outside
 * {@code docs/research/results/} (where runs write their results) and {@code target/}. Without git,
 * or outside a repository, both are unknown and the full profile treats the tree as dirty.
 */
record Git(String commit, String shortCommit, Boolean dirty, List<String> dirtyPaths) {

    private static final List<String> IGNORED_PREFIXES = List.of("docs/research/results/", "target/");

    static Git unknown() {
        return new Git(null, null, null, List.of());
    }

    /** The repository containing {@code directory}, if git is available and it is one. */
    static Optional<Path> topLevel(Path directory) {
        return run(directory, "rev-parse", "--show-toplevel").map(out -> Path.of(out.trim()));
    }

    static Git describe(Path repository) {
        Optional<String> commit = run(repository, "rev-parse", "HEAD");
        Optional<String> shortCommit = run(repository, "rev-parse", "--short=7", "HEAD");
        Optional<String> status = run(repository, "status", "--porcelain=v1", "--untracked-files=all");
        if (commit.isEmpty() || shortCommit.isEmpty() || status.isEmpty()) {
            return unknown();
        }
        List<String> dirtyPaths = new ArrayList<>();
        for (String line : status.get().split("\n")) {
            if (line.length() < 4) {
                continue;
            }
            String path = line.substring(3);
            int arrow = path.indexOf(" -> ");
            if (arrow >= 0) {
                path = path.substring(arrow + 4); // a rename: the new path is what matters
            }
            if (path.startsWith("\"") && path.endsWith("\"")) {
                path = path.substring(1, path.length() - 1);
            }
            String candidate = path;
            if (IGNORED_PREFIXES.stream().noneMatch(candidate::startsWith)) {
                dirtyPaths.add(candidate);
            }
        }
        return new Git(commit.get().trim(), shortCommit.get().trim(), !dirtyPaths.isEmpty(), List.copyOf(dirtyPaths));
    }

    private static Optional<String> run(Path directory, String... args) {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("-C");
        command.add(directory.toString());
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(false).start();
            process.getOutputStream().close();
            byte[] out = process.getInputStream().readAllBytes();
            process.getErrorStream().readAllBytes();
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return Optional.empty();
            }
            return process.exitValue() == 0 ? Optional.of(new String(out, StandardCharsets.UTF_8)) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty(); // no git on this machine
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
