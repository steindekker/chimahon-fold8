package chimahon.build;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Repacks allowlisted library jars keeping only classes reachable from the
 * application (root classes/jars) plus META-INF/services providers, computed over
 * the union graph of every shipped jar. Edges are extracted from each classfile's
 * JVM constant pool (CONSTANT_Utf8 entries covering CONSTANT_Class, descriptors,
 * signatures, and CONSTANT_String reflection names), which over-approximates real
 * linkage (string literals count too) — the safe direction for a trimmer. Non-class
 * entries (resources, natives, kotlin_module, ...) are copied verbatim.
 * This is the deterministic desktop analogue of release shrinking for the
 * big leaf jars (e.g. material-icons-extended: 11105 classes, ~235 used);
 * it replaces the need for R8 on those jars. Duplicated classes across
 * jars merge their edges (union), again the safe direction.
 */
@CacheableTask
public abstract class ClosureTrimJarsTask extends DefaultTask {

    /** Jars or class directories whose classes are reachability roots (app classes + shims + patched lib-first jars). */
    @InputFiles
    @Classpath
    public abstract ConfigurableFileCollection getRootJars();

    /** Every jar that will ship in lib/ (graph + services + trim candidates). */
    @InputFiles
    @Classpath
    public abstract ConfigurableFileCollection getAllJars();

    /** Ant-style filename globs of jars to actually repack trimmed. */
    @Input
    public abstract ListProperty<String> getTrimPatterns();

    @OutputDirectory
    public abstract DirectoryProperty getOutputDir();

    private static final class ScanResult {
        final String sourceKey;
        final Set<String> classes = new HashSet<>();
        final Set<String> serviceRoots = new HashSet<>();
        final Map<String, Set<String>> edges = new HashMap<>();

        ScanResult(String sourceKey) {
            this.sourceKey = sourceKey;
        }
    }

    private static final class RepackResult {
        final String fileName;
        final int kept;
        final int total;
        final long inKb;
        final long outKb;

        RepackResult(String fileName, int kept, int total, long inKb, long outKb) {
            this.fileName = fileName;
            this.kept = kept;
            this.total = total;
            this.inKb = inKb;
            this.outKb = outKb;
        }
    }

    @TaskAction
    public void trim() throws Exception {
        File outDir = getOutputDir().get().getAsFile();
        deleteRecursively(outDir);
        Files.createDirectories(outDir.toPath());

        List<File> roots = new ArrayList<>(getRootJars().getFiles());
        List<File> all = new ArrayList<>(getAllJars().getFiles());
        List<Pattern> trimGlobs = new ArrayList<>();
        for (String g : getTrimPatterns().get()) trimGlobs.add(globToPattern(g));

        // Union of every jar or class directory scanned for the graph.
        Map<String, File> scanSet = new LinkedHashMap<>();
        for (File f : all) {
            if (f.exists()) scanSet.put(f.getAbsolutePath(), f);
        }
        for (File f : roots) {
            if (f.exists()) scanSet.put(f.getAbsolutePath(), f);
        }

        // Scan all jars and class directories in parallel.
        List<File> scanInputs = new ArrayList<>(scanSet.values());
        List<ScanResult> scanResults = scanInputs.parallelStream()
            .map(ClosureTrimJarsTask::scanInput)
            .toList();

        Set<String> allClasses = new HashSet<>(65536);
        Set<String> serviceRoots = new HashSet<>();
        Map<String, Set<String>> edges = new HashMap<>(65536);
        Map<String, Set<String>> classesByPath = new HashMap<>(scanResults.size() * 2);

        for (ScanResult sr : scanResults) {
            allClasses.addAll(sr.classes);
            serviceRoots.addAll(sr.serviceRoots);
            classesByPath.put(sr.sourceKey, sr.classes);
            for (Map.Entry<String, Set<String>> e : sr.edges.entrySet()) {
                Set<String> existing = edges.get(e.getKey());
                if (existing == null) {
                    edges.put(e.getKey(), e.getValue());
                } else {
                    existing.addAll(e.getValue());
                }
            }
        }

        // Precompute inner-class adjacency by every '$'-prefix so fixpoint closure
        // runs in O(V + E) visiting each kept class at most once.
        Map<String, List<String>> innersByPrefix = new HashMap<>(allClasses.size() / 2);
        for (String cls : allClasses) {
            int idx = cls.indexOf('$');
            while (idx > 0) {
                String prefix = cls.substring(0, idx);
                innersByPrefix.computeIfAbsent(prefix, k -> new ArrayList<>(2)).add(cls);
                idx = cls.indexOf('$', idx + 1);
            }
        }

        Set<String> rootClasses = new HashSet<>();
        for (File r : roots) {
            Set<String> cs = classesByPath.get(r.getAbsolutePath());
            if (cs != null) rootClasses.addAll(cs);
        }
        rootClasses.addAll(serviceRoots);
        rootClasses.retainAll(allClasses);

        Set<String> keep = new HashSet<>(rootClasses);
        ArrayDeque<String> frontier = new ArrayDeque<>(rootClasses);

        // Single-pass frontier fixpoint of (a) constant-pool edges and (b) inner/outer
        // name closure. Each kept class is popped and expanded exactly once.
        while (!frontier.isEmpty()) {
            String k = frontier.pop();

            // (a) Direct constant-pool references
            Set<String> refs = edges.get(k);
            if (refs != null) {
                for (String t : refs) {
                    if (allClasses.contains(t) && keep.add(t)) {
                        frontier.push(t);
                    }
                }
            }

            // (b) Enclosing outer classes
            int idx = k.lastIndexOf('$');
            while (idx > 0) {
                String outer = k.substring(0, idx);
                if (allClasses.contains(outer) && keep.add(outer)) {
                    frontier.push(outer);
                }
                idx = outer.lastIndexOf('$');
            }

            // (c) Nested inner classes (lambdas, companions, anonymous classes, etc.)
            List<String> inners = innersByPrefix.get(k);
            if (inners != null) {
                for (String inner : inners) {
                    if (keep.add(inner)) {
                        frontier.push(inner);
                    }
                }
            }
        }

        // Collect jars to repack in deterministic order, then repack in parallel.
        List<File> jarsToRepack = new ArrayList<>();
        for (File jar : all) {
            if (!jar.isFile()) continue;
            String fileName = jar.getName();
            for (Pattern p : trimGlobs) {
                if (p.matcher(fileName).matches()) {
                    jarsToRepack.add(jar);
                    break;
                }
            }
        }

        List<RepackResult> repackResults = jarsToRepack.parallelStream()
            .map(jar -> repackJar(jar, outDir, keep))
            .toList();

        for (RepackResult r : repackResults) {
            getLogger().lifecycle("trimLibJars: {} kept {}/{} classes ({} -> {} KB)",
                r.fileName, r.kept, r.total, r.inKb, r.outKb);
        }
    }

    private static ScanResult scanInput(File input) {
        ScanResult result = new ScanResult(input.getAbsolutePath());
        try {
            if (input.isDirectory()) {
                scanDirectory(input.toPath(), result);
            } else if (input.isFile() && input.getName().endsWith(".jar")) {
                scanJar(input, result);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to scan " + input, e);
        }
        return result;
    }

    private static void scanDirectory(Path rootDir, ScanResult result) throws IOException {
        List<Path> classFiles = new ArrayList<>();
        List<Path> serviceFiles = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(rootDir)) {
            walk.filter(Files::isRegularFile).forEach(p -> {
                String rel = rootDir.relativize(p).toString().replace(File.separatorChar, '/');
                if (rel.endsWith(".class")) {
                    classFiles.add(p);
                } else if (rel.startsWith("META-INF/services/") && rel.indexOf('/', 18) < 0) {
                    serviceFiles.add(p);
                }
            });
        }

        // Large class directories (e.g. main.output.classesDirs with ~15k classes)
        // benefit from parallel classfile parsing.
        record ClassScan(String className, Set<String> refs) {}
        List<ClassScan> parsed = classFiles.parallelStream().map(p -> {
            String rel = rootDir.relativize(p).toString().replace(File.separatorChar, '/');
            String className = rel.substring(0, rel.length() - 6);
            try {
                byte[] bytes = Files.readAllBytes(p);
                Set<String> refs = new HashSet<>();
                extractConstantPoolRefs(bytes, refs);
                return new ClassScan(className, refs);
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to read " + p, e);
            }
        }).toList();

        for (ClassScan cs : parsed) {
            result.classes.add(cs.className());
            result.edges.computeIfAbsent(cs.className(), k -> new HashSet<>()).addAll(cs.refs());
        }

        for (Path sf : serviceFiles) {
            String body = Files.readString(sf, StandardCharsets.UTF_8);
            parseServiceProviders(body, result.serviceRoots);
        }
    }

    private static void scanJar(File jar, ScanResult result) throws IOException {
        try (ZipFile zip = new ZipFile(jar)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (e.isDirectory()) continue;
                String name = e.getName();
                if (name.endsWith(".class")) {
                    String className = name.substring(0, name.length() - 6);
                    result.classes.add(className);
                    byte[] bytes;
                    try (InputStream is = zip.getInputStream(e)) {
                        bytes = is.readAllBytes();
                    }
                    Set<String> refs = result.edges.computeIfAbsent(className, k -> new HashSet<>());
                    extractConstantPoolRefs(bytes, refs);
                } else if (name.startsWith("META-INF/services/") && name.indexOf('/', 18) < 0) {
                    byte[] bytes;
                    try (InputStream is = zip.getInputStream(e)) {
                        bytes = is.readAllBytes();
                    }
                    parseServiceProviders(new String(bytes, StandardCharsets.UTF_8), result.serviceRoots);
                }
            }
        }
    }

    private static void parseServiceProviders(String body, Set<String> serviceRoots) {
        for (String line : body.split("\\R")) {
            int comment = line.indexOf('#');
            String provider = (comment >= 0 ? line.substring(0, comment) : line).trim();
            if (!provider.isEmpty()) {
                serviceRoots.add(provider.replace('.', '/'));
            }
        }
    }

    /**
     * Parses only the JVM classfile constant pool (JVMS §4.4) and extracts
     * slash internal names, descriptor class names (Lfoo/bar/Baz;), and dotted
     * reflection names from CONSTANT_Utf8 entries.
     */
    private static void extractConstantPoolRefs(byte[] bytes, Set<String> refs) {
        int len = bytes.length;
        if (len < 10) return;
        if ((bytes[0] & 0xFF) != 0xCA || (bytes[1] & 0xFF) != 0xFE
                || (bytes[2] & 0xFF) != 0xBA || (bytes[3] & 0xFF) != 0xBE) {
            return;
        }
        int cpCount = ((bytes[8] & 0xFF) << 8) | (bytes[9] & 0xFF);
        int pos = 10;
        for (int i = 1; i < cpCount && pos < len; i++) {
            int tag = bytes[pos++] & 0xFF;
            switch (tag) {
                case 1: { // CONSTANT_Utf8
                    if (pos + 2 > len) return;
                    int utfLen = ((bytes[pos] & 0xFF) << 8) | (bytes[pos + 1] & 0xFF);
                    pos += 2;
                    if (pos + utfLen > len) return;
                    scanUtf8Entry(bytes, pos, pos + utfLen, refs);
                    pos += utfLen;
                    break;
                }
                case 3:  // CONSTANT_Integer
                case 4:  // CONSTANT_Float
                case 9:  // CONSTANT_Fieldref
                case 10: // CONSTANT_Methodref
                case 11: // CONSTANT_InterfaceMethodref
                case 12: // CONSTANT_NameAndType
                case 17: // CONSTANT_Dynamic
                case 18: // CONSTANT_InvokeDynamic
                    pos += 4;
                    break;
                case 5: // CONSTANT_Long
                case 6: // CONSTANT_Double
                    pos += 8;
                    i++; // occupies two constant pool slots
                    break;
                case 7:  // CONSTANT_Class
                case 8:  // CONSTANT_String
                case 16: // CONSTANT_MethodType
                case 19: // CONSTANT_Module
                case 20: // CONSTANT_Package
                    pos += 2;
                    break;
                case 15: // CONSTANT_MethodHandle
                    pos += 3;
                    break;
                default:
                    return;
            }
        }
    }

    private static void scanUtf8Entry(byte[] b, int start, int end, Set<String> refs) {
        boolean hasSlash = false;
        boolean hasDot = false;
        for (int i = start; i < end; i++) {
            byte c = b[i];
            if (c == '/') hasSlash = true;
            else if (c == '.') hasDot = true;
        }
        if (!hasSlash && !hasDot) return;

        if (hasSlash) {
            int i = start;
            while (i < end) {
                if (!isIdentStart(b[i])) {
                    i++;
                    continue;
                }
                int runStart = i;
                boolean sawSlash = false;
                i++;
                while (i < end) {
                    byte c = b[i];
                    if (isIdentPart(c)) {
                        i++;
                    } else if (c == '/' && i + 1 < end && isIdentStart(b[i + 1])) {
                        sawSlash = true;
                        i += 2;
                    } else {
                        break;
                    }
                }
                if (sawSlash) {
                    int runLen = i - runStart;
                    String token = new String(b, runStart, runLen, StandardCharsets.ISO_8859_1);
                    refs.add(token);
                    // Descriptor form Lfoo/bar/Baz; — also add without leading 'L'
                    if (b[runStart] == 'L' && runLen > 2) {
                        refs.add(token.substring(1));
                    }
                }
            }
        }

        if (hasDot) {
            int i = start;
            while (i < end) {
                if (!isIdentStart(b[i])) {
                    i++;
                    continue;
                }
                int runStart = i;
                boolean sawDot = false;
                i++;
                while (i < end) {
                    byte c = b[i];
                    if (isIdentPart(c)) {
                        i++;
                    } else if (c == '.' && i + 1 < end && isIdentStart(b[i + 1])) {
                        sawDot = true;
                        i += 2;
                    } else {
                        break;
                    }
                }
                if (sawDot) {
                    int runLen = i - runStart;
                    char[] chars = new char[runLen];
                    for (int j = 0; j < runLen; j++) {
                        byte c = b[runStart + j];
                        chars[j] = (c == '.') ? '/' : (char) c;
                    }
                    refs.add(new String(chars));
                }
            }
        }
    }

    private static boolean isIdentStart(byte c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_' || c == '$';
    }

    private static boolean isIdentPart(byte c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '$';
    }

    private static RepackResult repackJar(File jar, File outDir, Set<String> keep) {
        String fileName = jar.getName();
        File out = new File(outDir, fileName);
        int total = 0;
        int kept = 0;
        try (ZipFile zip = new ZipFile(jar);
             OutputStream fos = Files.newOutputStream(out.toPath());
             ZipOutputStream zos = new ZipOutputStream(fos)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName();
                boolean isClass = name.endsWith(".class");
                if (isClass) {
                    total++;
                    String className = name.substring(0, name.length() - 6);
                    if (!keep.contains(className)) continue;
                    kept++;
                }
                ZipEntry copy = new ZipEntry(name);
                copy.setTime(e.getTime());
                copy.setMethod(ZipEntry.DEFLATED);
                zos.putNextEntry(copy);
                try (InputStream is = zip.getInputStream(e)) {
                    is.transferTo(zos);
                }
                zos.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to repack " + jar, e);
        }
        return new RepackResult(fileName, kept, total, jar.length() / 1024, out.length() / 1024);
    }

    private static Pattern globToPattern(String glob) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') sb.append(".*");
            else if (c == '?') sb.append(".");
            else sb.append(Pattern.quote(String.valueOf(c)));
        }
        return Pattern.compile(sb.toString());
    }

    private static void deleteRecursively(File dir) throws IOException {
        if (!dir.exists()) return;
        try (var stream = Files.walk(dir.toPath())) {
            stream.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
        }
    }
}
