#!/usr/bin/env bash
set -euo pipefail

extension_version="1.0.0-SNAPSHOT"
extension_jar="$HOME/.m2/repository/eu/munier/maven/extensions/incremental-compiler-maven-extension/${extension_version}/incremental-compiler-maven-extension-${extension_version}.jar"
patch_marker="${extension_jar}.dspace-jvm-args-v3"

if [[ -f "$extension_jar" && -f "$patch_marker" ]]; then
  exit 0
fi

tmp_dir="/tmp/incremental-compiler-extension"
rm -rf "$tmp_dir"
git clone --depth 1 https://github.com/cmunier/incremental-compiler-maven-extension "$tmp_dir"

# The extension compiles in-process with ToolProvider.getSystemJavaCompiler(), which rejects
# javac launcher-only -J flags (used by DSpace Error Prone configuration). The JVM exports are
# supplied by .mvn/jvm.config instead.
compiler_file="$tmp_dir/src/main/java/eu/munier/maven/incremental/engine/JavacBackendCompiler.java"
sed -i '/^                if ("-sourcepath"\.equals(key)/i\
                if (key.startsWith("-J")) {\
                    continue;\
                }' "$compiler_file"
grep -q 'key.startsWith("-J")' "$compiler_file"

# CI caches/artifacts (and tar archives) do not preserve sub-second mtimes, so the
# exact-mtime class fingerprint invalidates every restored output and forces a full rebuild.
# Class outputs are already validated by existence and size; do not require identical mtimes.
engine_file="$tmp_dir/src/main/java/eu/munier/maven/incremental/engine/IncrementalCompilationEngine.java"
sed -i '/attrs\.lastModifiedTime()\.toMillis() != expected\.lastModifiedMillis()/d' "$engine_file"
! grep -q 'attrs.lastModifiedTime().toMillis() != expected.lastModifiedMillis()' "$engine_file"

# External reactor classes are directories during `mvn install` but JARs when a later
# Maven invocation selects a subset of modules with -pl. The extension hashes directory
# dependencies including their supertypes, but hashed JAR dependencies without them,
# causing unchanged test sources to be recompiled in every shard. Mirror the directory
# supertype traversal for classes resolved from a JAR.
python3 - "$tmp_dir/src/main/java/eu/munier/maven/incremental/state/ReactorAbiCache.java" <<'PY'
import sys
from pathlib import Path

path = Path(sys.argv[1])
source = path.read_text()

if "import java.util.HashMap;" not in source:
    source = source.replace(
        "import java.util.LinkedHashMap;\n",
        "import java.util.HashMap;\nimport java.util.LinkedHashMap;\n",
        1,
    )

old_jar_loop = '''            if (Files.isRegularFile(entry) && entry.toString().endsWith(".jar")) {
                try (JarFile jarFile = new JarFile(entry.toFile())) {
                    var iterator = remaining.iterator();
                    while (iterator.hasNext()) {
                        String binaryName = iterator.next();
                        String entryName = binaryName.replace('.', '/') + ".class";
                        JarEntry jarEntry = jarFile.getJarEntry(entryName);
                        if (jarEntry != null) {
                            try (InputStream in = jarFile.getInputStream(jarEntry)) {
                                byte[] bytes = in.readAllBytes();
                                ClassFileSummary summary = analyzer.analyze(bytes);
                                resolved.put(binaryName, combineAbiAndConstantsHash(summary));
                                iterator.remove();
                            }
                        }
                    }
                } catch (IOException ignored) {
                    // Ignore unreadable JAR
                }
            }'''
new_jar_loop = '''            if (Files.isRegularFile(entry) && entry.toString().endsWith(".jar")) {
                try (JarFile jarFile = new JarFile(entry.toFile())) {
                    Map<String, ClassFileSummary> jarSummaryCache = new HashMap<>();
                    var iterator = remaining.iterator();
                    while (iterator.hasNext()) {
                        String binaryName = iterator.next();
                        String entryName = binaryName.replace('.', '/') + ".class";
                        JarEntry jarEntry = jarFile.getJarEntry(entryName);
                        if (jarEntry != null) {
                            try (InputStream in = jarFile.getInputStream(jarEntry)) {
                                byte[] bytes = in.readAllBytes();
                                ClassFileSummary summary = analyzer.analyze(bytes);
                                jarSummaryCache.put(binaryName, summary);
                                resolved.put(binaryName, combineAbiAndConstantsHashWithSupertypes(
                                        summary, jarFile, jarSummaryCache));
                                iterator.remove();
                            }
                        }
                    }
                } catch (IOException ignored) {
                    // Ignore unreadable JAR
                }
            }'''
if old_jar_loop not in source:
    raise SystemExit("ReactorAbiCache JAR loop pattern not found")
source = source.replace(old_jar_loop, new_jar_loop, 1)

anchor = '''    private byte[] combineAbiAndConstantsHashWithSupertypes(
            ClassFileSummary rootSummary,
            Path moduleOutputDir,
            Map<String, ClassFileSummary> inMemoryModuleMap) {'''
helpers = '''    private byte[] combineAbiAndConstantsHashWithSupertypes(
            ClassFileSummary rootSummary,
            JarFile jarFile,
            Map<String, ClassFileSummary> jarSummaryCache) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            Set<String> visited = new java.util.LinkedHashSet<>();
            java.util.Deque<ClassFileSummary> queue = new java.util.ArrayDeque<>();
            queue.add(rootSummary);
            visited.add(rootSummary.getBinaryClassName());

            while (!queue.isEmpty()) {
                ClassFileSummary current = queue.poll();
                md.update(current.getAbiHash());
                md.update(current.getConstantsHash());

                if (current.getSuperClassName() != null
                        && !current.getSuperClassName().startsWith("java.")
                        && visited.add(current.getSuperClassName())) {
                    ClassFileSummary superSum = resolveFromJar(
                            jarFile, jarSummaryCache, current.getSuperClassName());
                    if (superSum != null) {
                        queue.add(superSum);
                    }
                }
                for (String iface : current.getInterfaceNames()) {
                    if (!iface.startsWith("java.") && visited.add(iface)) {
                        ClassFileSummary ifaceSum = resolveFromJar(jarFile, jarSummaryCache, iface);
                        if (ifaceSum != null) {
                            queue.add(ifaceSum);
                        }
                    }
                }
            }
            return md.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private ClassFileSummary resolveFromJar(
            JarFile jarFile,
            Map<String, ClassFileSummary> jarSummaryCache,
            String binaryName) {
        if (jarSummaryCache.containsKey(binaryName)) {
            return jarSummaryCache.get(binaryName);
        }
        ClassFileSummary summary = null;
        String entryName = binaryName.replace('.', '/') + ".class";
        JarEntry jarEntry = jarFile.getJarEntry(entryName);
        if (jarEntry != null) {
            try (InputStream in = jarFile.getInputStream(jarEntry)) {
                summary = analyzer.analyze(in.readAllBytes());
            } catch (IOException ignored) {
                // Ignore unreadable JAR entry
            }
        }
        jarSummaryCache.put(binaryName, summary);
        return summary;
    }

'''
if anchor not in source:
    raise SystemExit("ReactorAbiCache supertype method pattern not found")
source = source.replace(anchor, helpers + anchor, 1)
path.write_text(source)
PY
grep -q 'resolveFromJar' "$tmp_dir/src/main/java/eu/munier/maven/incremental/state/ReactorAbiCache.java"

(
  cd "$tmp_dir"
  mvn -q -DskipTests install
)
test -f "$extension_jar"
touch "$patch_marker"
