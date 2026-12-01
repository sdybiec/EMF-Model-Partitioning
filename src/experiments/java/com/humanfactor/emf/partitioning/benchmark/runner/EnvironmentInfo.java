// SPDX-License-Identifier: EPL-2.0

package com.humanfactor.emf.partitioning.benchmark.runner;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Facts about the machine and software a run measured, for environment.json. Deliberately never
 * records a host name, a user name or an absolute path.
 */
final class EnvironmentInfo {

    /** Classes whose jars identify the EMF artifacts on the classpath. */
    private static final List<String> EMF_PROBES = List.of(
            "org.eclipse.emf.common.util.URI",
            "org.eclipse.emf.ecore.EObject",
            "org.eclipse.emf.ecore.xmi.XMIResource");

    private EnvironmentInfo() {
    }

    static Map<String, Object> jdk() {
        Map<String, Object> jdk = Json.object();
        jdk.put("vendor", System.getProperty("java.vendor"));
        jdk.put("version", System.getProperty("java.version"));
        jdk.put("runtime_version", System.getProperty("java.runtime.version"));
        jdk.put("vm_name", System.getProperty("java.vm.name"));
        jdk.put("vm_version", System.getProperty("java.vm.version"));
        return jdk;
    }

    static Map<String, Object> host() {
        Map<String, Object> host = Json.object();
        host.put("cpu_model", cpuModel());
        host.put("logical_processors", Runtime.getRuntime().availableProcessors());
        host.put("total_memory_bytes", totalMemoryBytes());
        host.put("os_name", System.getProperty("os.name"));
        host.put("os_version", System.getProperty("os.version"));
        host.put("os_arch", System.getProperty("os.arch"));
        host.put("os_release", osRelease());
        return host;
    }

    /** The filesystem type of {@code directory} (e.g. ext4, xfs, apfs, tmpfs, overlay), or "unknown". */
    static String filesystemType(Path directory) {
        try {
            return Files.getFileStore(directory).type();
        } catch (IOException e) {
            return "unknown";
        }
    }

    /** Bundle symbolic name to bundle version, read from the manifests of the EMF jars in use. */
    static Map<String, Object> emfVersions() {
        Map<String, Object> versions = new LinkedHashMap<>();
        for (String className : EMF_PROBES) {
            try {
                Class<?> type = Class.forName(className);
                Optional<Manifest> manifest = manifestOf(type);
                String name = manifest.map(m -> m.getMainAttributes().getValue("Bundle-SymbolicName"))
                        .map(n -> n.split(";")[0].trim()).orElse(className);
                String version = manifest.map(m -> m.getMainAttributes().getValue("Bundle-Version"))
                        .orElse("unknown");
                versions.put(name, version);
            } catch (ClassNotFoundException e) {
                versions.put(className, "absent");
            }
        }
        return versions;
    }

    /** The Tessera version this code was built against, filled in from the pom at build time. */
    static String tesseraVersion() {
        try (InputStream in = EnvironmentInfo.class.getResourceAsStream("/tessera-experiments.properties")) {
            if (in == null) {
                return "unknown";
            }
            Properties properties = new Properties();
            properties.load(in);
            String version = properties.getProperty("tessera.version", "unknown");
            return version.startsWith("${") ? "unknown" : version;
        } catch (IOException e) {
            return "unknown";
        }
    }

    private static Optional<Manifest> manifestOf(Class<?> type) {
        CodeSource source = type.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return Optional.empty();
        }
        try {
            Path location = Path.of(source.getLocation().toURI());
            if (!Files.isRegularFile(location)) {
                return Optional.empty();
            }
            try (JarFile jar = new JarFile(location.toFile())) {
                return Optional.ofNullable(jar.getManifest());
            }
        } catch (IOException | URISyntaxException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private static long totalMemoryBytes() {
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
            return os.getTotalMemorySize();
        }
        return -1;
    }

    private static String cpuModel() {
        Path cpuinfo = Path.of("/proc/cpuinfo");
        if (Files.isReadable(cpuinfo)) {
            try {
                for (String line : Files.readAllLines(cpuinfo, StandardCharsets.UTF_8)) {
                    if (line.startsWith("model name") || line.startsWith("Model") || line.startsWith("cpu model")) {
                        int colon = line.indexOf(':');
                        if (colon > 0) {
                            return line.substring(colon + 1).trim();
                        }
                    }
                }
            } catch (IOException ignored) {
                // fall through
            }
        }
        if (System.getProperty("os.name", "").toLowerCase().contains("mac")) {
            Optional<String> brand = command("sysctl", "-n", "machdep.cpu.brand_string");
            if (brand.isPresent()) {
                return brand.get().trim();
            }
        }
        String windows = System.getenv("PROCESSOR_IDENTIFIER");
        return windows != null ? windows : "unknown";
    }

    private static String osRelease() {
        Path release = Path.of("/etc/os-release");
        if (Files.isReadable(release)) {
            try {
                for (String line : Files.readAllLines(release, StandardCharsets.UTF_8)) {
                    if (line.startsWith("PRETTY_NAME=")) {
                        return line.substring("PRETTY_NAME=".length()).replace("\"", "");
                    }
                }
            } catch (IOException ignored) {
                // fall through
            }
        }
        return System.getProperty("os.name") + " " + System.getProperty("os.version");
    }

    private static Optional<String> command(String... command) {
        try {
            Process process = new ProcessBuilder(command).start();
            process.getOutputStream().close();
            byte[] out = process.getInputStream().readAllBytes();
            if (!process.waitFor(10, TimeUnit.SECONDS) || process.exitValue() != 0) {
                return Optional.empty();
            }
            return Optional.of(new String(out, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
