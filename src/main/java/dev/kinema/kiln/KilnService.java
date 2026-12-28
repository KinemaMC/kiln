package dev.kinema.kiln;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.spm.core.api.*;
import dev.spm.core.format.bbmodel.BbmodelModelAdapter;
import dev.spm.core.format.cpm.CpmArchiveAdapter;
import dev.spm.core.format.cpm.CpmBinaryAdapter;
import dev.spm.core.format.cpm.CpmProjectAdapter;
import dev.spm.core.format.figura.FiguraAssetImporter;
import dev.spm.core.format.gltf.GltfModelImporter;
import dev.spm.core.format.mxc.AssetContainer;
import dev.spm.core.format.mxc.AssetContainerReader;
import dev.spm.core.format.mxc.ChunkInfo;
import dev.spm.core.format.mxc.MxcModelAdapter;
import dev.spm.core.format.ysm.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;

/** Shared service layer invoked identically by both KilnMain (CLI) and KilnWebServer (WebUI). */
public final class KilnService {
    private KilnService() {}

    public static final class BatchReport {
        public String kilnVersion = KilnOptions.VERSION;
        public String inputDir;
        public String outputDir;
        public String target;
        public int threads;
        public int total;
        public int succeeded;
        public int failed;
        public long durationMs;
        public List<KilnReport> results = new ArrayList<>();
        public List<String> errors = new ArrayList<>();

        public String toJson() {
            return KilnReport.GSON.toJson(this);
        }
    }

    public static KilnReport inspect(Path input) throws Exception {
        long t0 = System.nanoTime();
        KilnFormat fmt = KilnFormat.detect(input);
        KilnReport r = new KilnReport();
        r.inputFile = input.getFileName().toString();
        r.format = fmt.id();
        r.recommendedTarget = fmt.recommendedTarget();

        byte[] bytes = Files.readAllBytes(input);
        var policy = DecodePolicy.localModel();
        var budget = new ResourceBudget(2L << 30);
        var token = new CancellationToken();

        switch (fmt) {
            case YSM_V1, YSM_V2 -> {
                try (ModelArchive archive = YsmArchiveCodec.decode(bytes, policy, budget, token)) {
                    r.outerVersion = archive.outerVersion();
                    r.lossless = true;
                    r.assets.put("entries", archive.entries().size());
                }
            }
            case YSM_V3 -> {
                try (YsmWirePayload wire = YsmEnvelopeCodec.decode(bytes, policy, budget, token);
                     YsmImportResult imported = YsmModelImporter.importPayload(wire, policy, budget, token)) {
                    r.outerVersion = 3;
                    r.innerVersion = wire.innerVersion();
                    r.lossless = false;
                    fillYsmAssets(r, imported);
                    boolean sceneCounted = false;
                    for (var v : imported.variants()) {
                        if (v.document().isEmpty()) {
                            r.diagnostics.add("empty-variant: " + v.sourceType() + "/" + v.sourceKey() + " (" + v.limitation() + ")");
                            continue;
                        }
                        ModelDocument doc = v.document().get();
                        if (!sceneCounted) {
                            var scene = KilnJsonBridge.extractScene(doc);
                            if (scene.animationCount() > 0) r.assets.put("animations", scene.animationCount());
                            if (scene.controllerCount() > 0) r.assets.put("controllers", scene.controllerCount());
                            sceneCounted = true;
                        }
                        var restored = KilnRestore.restore(v.sourceType() + "/" + v.sourceKey(), doc);
                        r.variants.add(restored.stats());
                    }
                }
            }
            case MXC -> {
                try (AssetContainer container = AssetContainerReader.read(bytes, policy, budget, token)) {
                    r.diagnostics.add("mxc-version: " + container.rawVersion() + " schema=" + container.schema());
                    r.assets.put("chunks", container.chunksInOrder().size());
                }
                var adapter = new MxcModelAdapter();
                var req = new ImportRequest(singleSource(input, bytes), FormatHint.YSM_V3, policy, budget, token);
                try (ImportResult result = adapter.importModel(req)) {
                    fillGenericImportStats(r, result);
                    if (!result.models().isEmpty()) {
                        var scene = KilnJsonBridge.extractScene(result.models().get(0).asset().document());
                        if (scene.animationCount() > 0) r.assets.put("animations", scene.animationCount());
                        if (scene.controllerCount() > 0) r.assets.put("controllers", scene.controllerCount());
                    }
                } catch (Exception ex) {
                    r.diagnostics.add("mxc-inspect-note: " + ex.getMessage());
                }
                r.diagnostics.add("mxc is one-way only (export to unencrypted YSM zip or Blockbench .bbmodel; .bbmodel -> .mxc is intentionally unsupported)");
            }
            case BBMODEL -> {
                String json = new String(bytes, StandardCharsets.UTF_8);
                JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
                r.assets.put("elements", obj.has("elements") ? obj.getAsJsonArray("elements").size() : 0);
                r.assets.put("textures", obj.has("textures") ? obj.getAsJsonArray("textures").size() : 0);
                r.assets.put("animations", obj.has("animations") ? obj.getAsJsonArray("animations").size() : 0);
                r.lossless = true;
            }
            case CPM -> {
                try (ImportResult result = openCpmAdapter(input).importModel(
                        new ImportRequest(singleSource(input, bytes), FormatHint.AUTO, policy, budget, token))) {
                    fillGenericImportStats(r, result);
                }
            }
            case FIGURA -> {
                try (ImportResult result = new FiguraAssetImporter().importModel(
                        new ImportRequest(singleSource(input, bytes), FormatHint.FIGURA, policy, budget, token))) {
                    fillGenericImportStats(r, result);
                }
            }
            case GLTF -> {
                try (ImportResult result = new GltfModelImporter().importModel(
                        new ImportRequest(singleSource(input, bytes), FormatHint.AUTO, policy, budget, token))) {
                    r.assets.put("models", result.models().size());
                    int bones = 0, meshes = 0, mats = 0;
                    for (var m : result.models()) {
                        bones += m.asset().document().skeleton().boneCount();
                        meshes += m.asset().document().meshes().size();
                        mats += m.asset().document().materials().size();
                    }
                    r.assets.put("bones", bones);
                    r.assets.put("meshes", meshes);
                    r.assets.put("materials", mats);
                    r.diagnostics.add("glTF/GLB routes to Blender (.glb + build_scene.py + optional headless .blend)");
                }
            }
            default -> r.diagnostics.add("format detected as " + fmt.id() + "; recommended target=" + fmt.recommendedTarget());
        }
        r.durationMs = (System.nanoTime() - t0) / 1_000_000L;
        return r;
    }

    public static List<KilnReport> list(Path dir) throws IOException {
        return list(dir, true);
    }

    public static List<KilnReport> list(Path dir, boolean recursive) throws IOException {
        List<KilnReport> out = new ArrayList<>();
        try (Stream<Path> s = recursive ? Files.walk(dir) : Files.list(dir)) {
            for (Path p : s.filter(Files::isRegularFile).sorted().toList()) {
                KilnFormat fmt = KilnFormat.detect(p);
                if (fmt == KilnFormat.UNKNOWN) continue;
                KilnReport r = new KilnReport();
                r.inputFile = p.toString();
                r.format = fmt.id();
                r.recommendedTarget = fmt.recommendedTarget();
                out.add(r);
            }
        }
        return out;
    }

    public static BatchReport unpackBatch(Path inputDir, Path outputDir, KilnOptions.Target target,
                                          boolean noRestore, int requestedThreads) throws IOException {
        long t0 = System.nanoTime();
        int threads = requestedThreads > 0
                ? Math.min(requestedThreads, 32)
                : Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), 8));
        List<Path> files;
        try (Stream<Path> s = Files.walk(inputDir)) {
            files = s.filter(Files::isRegularFile)
                    .filter(p -> {
                        try {
                            KilnFormat fmt = KilnFormat.detect(p);
                            return fmt == KilnFormat.YSM_V1 || fmt == KilnFormat.YSM_V2
                                    || fmt == KilnFormat.YSM_V3 || fmt == KilnFormat.MXC
                                    || fmt == KilnFormat.CPM || fmt == KilnFormat.FIGURA
                                    || fmt == KilnFormat.GLTF;
                        } catch (IOException e) {
                            return false;
                        }
                    })
                    .sorted()
                    .toList();
        }
        BatchReport batch = new BatchReport();
        batch.inputDir = inputDir.toString();
        batch.outputDir = outputDir.toString();
        batch.target = target.id();
        batch.threads = threads;
        batch.total = files.size();
        Files.createDirectories(outputDir);

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<KilnReport>> futures = new ArrayList<>(files.size());
            Path normIn = inputDir.toAbsolutePath().normalize();
            for (Path file : files) {
                Path rel = normIn.relativize(file.toAbsolutePath().normalize());
                Path relParent = rel.getParent();
                Path destDir = relParent == null ? outputDir : outputDir.resolve(relParent);
                futures.add(pool.submit(() -> {
                    try {
                        return unpack(file, destDir, target, noRestore);
                    } catch (Exception ex) {
                        KilnReport err = new KilnReport();
                        err.inputFile = file.toString();
                        err.target = target.id();
                        err.diagnostics.add("error: " + ex.getMessage());
                        return err;
                    }
                }));
            }
            for (int i = 0; i < futures.size(); i++) {
                try {
                    KilnReport rep = futures.get(i).get();
                    batch.results.add(rep);
                    if (rep.outputPath != null) batch.succeeded++;
                    else {
                        batch.failed++;
                        batch.errors.add(rep.inputFile + ": " + String.join("; ", rep.diagnostics));
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    batch.failed++;
                    batch.errors.add(files.get(i) + ": interrupted");
                } catch (ExecutionException ee) {
                    batch.failed++;
                    batch.errors.add(files.get(i) + ": " + ee.getCause().getMessage());
                }
            }
        } finally {
            pool.shutdownNow();
        }
        batch.durationMs = (System.nanoTime() - t0) / 1_000_000L;
        Path batchReportPath = ensureParent(outputDir.resolve("_kiln").resolve("batch-report.json"));
        Files.writeString(batchReportPath, batch.toJson() + "\n", StandardCharsets.UTF_8);
        return batch;
    }

    private static Path ensureParent(Path p) throws IOException {
        if (p.getParent() != null) Files.createDirectories(p.getParent());
        return p;
    }

    public static KilnReport unpack(Path input, Path output, KilnOptions.Target target, boolean noRestore) throws Exception {
        long t0 = System.nanoTime();
        KilnFormat fmt = KilnFormat.detect(input);
        String baseName = stripExt(input.getFileName().toString());
        KilnReport r = new KilnReport();
        r.inputFile = input.toString();
        r.format = fmt.id();
        r.target = target.id();
        r.recommendedTarget = fmt.recommendedTarget();

        byte[] bytes = Files.readAllBytes(input);
        var policy = DecodePolicy.localModel();
        var budget = new ResourceBudget(2L << 30);
        var token = new CancellationToken();

        switch (fmt) {
            case YSM_V1, YSM_V2 -> unpackV12(bytes, baseName, output, target, r, policy, budget, token);
            case YSM_V3 -> unpackV3(bytes, baseName, output, target, noRestore, r, policy, budget, token);
            case MXC -> unpackMxc(bytes, baseName, output, target, noRestore, r, policy, budget, token);
            case CPM -> unpackGenericImport(openCpmAdapter(input), FormatHint.AUTO, input, bytes, baseName, output, target, noRestore, r, policy, budget, token);
            case FIGURA -> unpackGenericImport(new FiguraAssetImporter(), FormatHint.FIGURA, input, bytes, baseName, output, target, noRestore, r, policy, budget, token);
            case GLTF -> unpackGltfToBlender(input, bytes, baseName, output, r, policy, budget, token);
            default -> throw new IllegalArgumentException(
                    "Format " + fmt.id() + " is not supported for unpack (recommended target: " + fmt.recommendedTarget() + ")");
        }
        r.durationMs = (System.nanoTime() - t0) / 1_000_000L;
        return r;
    }

    public static KilnReport exportFromBbmodel(Path bbmodelPath, Path output, KilnOptions.Target target) throws Exception {
        long t0 = System.nanoTime();
        String baseName = stripExt(bbmodelPath.getFileName().toString());
        byte[] bytes = Files.readAllBytes(bbmodelPath);
        String rawJson = new String(bytes, StandardCharsets.UTF_8);

        KilnReport r = new KilnReport();
        r.inputFile = bbmodelPath.toString();
        r.format = KilnFormat.BBMODEL.id();
        r.target = target.id();
        r.recommendedTarget = KilnFormat.BBMODEL.recommendedTarget();
        r.lossless = false;
        r.restorePerformed = false;

        var policy = DecodePolicy.localModel();
        var budget = new ResourceBudget(512L << 20);
        var token = new CancellationToken();
        var adapter = new BbmodelModelAdapter();
        var req = new ImportRequest(singleSource(bbmodelPath, bytes), FormatHint.BBMODEL, policy, budget, token);

        Map<String, byte[]> files = new LinkedHashMap<>();
        List<String> texturePaths = new ArrayList<>();
        Set<String> cubeUuids = new HashSet<>();
        Set<String> cubeNames = new HashSet<>();
        JsonObject rootObj = JsonParser.parseString(rawJson).getAsJsonObject();

        // Collect cube element identifiers so BbmodelJsonImporter's helper leaf bones can be folded back
        if (rootObj.has("elements") && rootObj.get("elements").isJsonArray()) {
            for (JsonElement el : rootObj.getAsJsonArray("elements")) {
                if (!el.isJsonObject()) continue;
                JsonObject eo = el.getAsJsonObject();
                String type = eo.has("type") && eo.get("type").isJsonPrimitive() ? eo.get("type").getAsString() : "cube";
                if (!"cube".equals(type)) continue;
                if (eo.has("uuid") && eo.get("uuid").isJsonPrimitive()) {
                    cubeUuids.add(eo.get("uuid").getAsString());
                }
                if (eo.has("name") && eo.get("name").isJsonPrimitive()) {
                    String n = eo.get("name").getAsString();
                    cubeNames.add(n.isBlank() ? "cube" : n);
                } else {
                    cubeNames.add("cube");
                }
            }
        }

        // Extract embedded textures from the .bbmodel JSON so exported YSM stays self-contained
        if (rootObj.has("textures") && rootObj.get("textures").isJsonArray()) {
            int ti = 0;
            for (JsonElement el : rootObj.getAsJsonArray("textures")) {
                if (!el.isJsonObject()) continue;
                JsonObject tx = el.getAsJsonObject();
                if (!tx.has("source") || !tx.get("source").isJsonPrimitive()) continue;
                String src = tx.get("source").getAsString();
                if (src.startsWith("data:image/") && src.contains(";base64,")) {
                    int comma = src.indexOf(";base64,");
                    String mime = src.substring("data:".length(), comma);
                    String ext = mime.equals("image/webp") ? ".webp" : mime.equals("image/jpeg") ? ".jpg" : mime.equals("image/avif") ? ".avif" : ".png";
                    byte[] imgBytes = Base64.getDecoder().decode(src.substring(comma + ";base64,".length()));
                    String name = tx.has("name") ? sanitizeFileName(tx.get("name").getAsString()) : ("texture_" + ti + ext);
                    if (!name.contains(".")) name = name + ext;
                    String path = "textures/" + name;
                    files.put(path, imgBytes);
                    texturePaths.add(path);
                    ti++;
                }
            }
        }

        if (rootObj.has("animations") && rootObj.get("animations").isJsonArray()) {
            r.assets.put("animations", rootObj.getAsJsonArray("animations").size());
        }

        try (ImportResult result = adapter.importModel(req)) {
            ModelDocument doc = result.models().get(0).asset().document();
            var restored = KilnRestore.restore("player/main", doc);
            int bonesBefore = restored.skeleton().boneCount();
            var collapsed = KilnRestore.collapseCubeHelperBones(restored, doc.bindPose(), cubeUuids, cubeNames);
            restored = collapsed.model();
            if (collapsed.collapsedBones() > 0) {
                r.diagnostics.add("folded-cube-bones: collapsed " + collapsed.collapsedBones()
                        + " helper bones (" + bonesBefore + " -> " + restored.skeleton().boneCount() + " bones)");
            }
            r.variants.add(restored.stats());
            String geoJson = KilnBedrockWriter.toGeoJson(
                    "geometry." + KilnBbmodelWriter.sanitizeId(baseName), restored, collapsed.bindPose());
            KilnYsmWriter.putUtf8(files, "models/main.json", geoJson);
            String manifest = KilnYsmWriter.buildYsmManifest(
                    KilnBbmodelWriter.sanitizeId(baseName), baseName,
                    "models/main.json", null, texturePaths, Map.of(), List.of(), List.of());
            KilnYsmWriter.putUtf8(files, "ysm.json", manifest);
        }
        r.assets.put("textures", texturePaths.size());
        r.diagnostics.add("Exported public unencrypted YSM layout. Bundled MIT ysm-utils is updatable via `kiln plugin update`.");
        r.durationMs = (System.nanoTime() - t0) / 1_000_000L;
        writePackage(output, baseName, target, files, r);
        return r;
    }

    private static void unpackV12(byte[] bytes, String baseName, Path output, KilnOptions.Target target,
                                    KilnReport r, DecodePolicy policy, ResourceBudget budget, CancellationToken token) throws Exception {
        try (ModelArchive archive = YsmArchiveCodec.decode(bytes, policy, budget, token)) {
            r.outerVersion = archive.outerVersion();
            r.lossless = (target == KilnOptions.Target.YSM_ZIP || target == KilnOptions.Target.YSM_DIR);
            Map<String, byte[]> files = new LinkedHashMap<>();
            for (ResourceKey key : archive.entries()) {
                files.put(key.path(), archive.read(key));
            }
            r.assets.put("entries", files.size());
            if (target == KilnOptions.Target.BBMODEL || target == KilnOptions.Target.BEDROCK) {
                r.diagnostics.add("v1/v2 archive decrypted losslessly; raw model files preserved under models/. Use ysm-zip or ysm-dir for byte-identical repack.");
            }
            writePackage(output, baseName, target, files, r);
        }
    }

    private static void unpackV3(byte[] bytes, String baseName, Path output, KilnOptions.Target target,
                                   boolean noRestore, KilnReport r, DecodePolicy policy, ResourceBudget budget,
                                   CancellationToken token) throws Exception {
        try (YsmWirePayload wire = YsmEnvelopeCodec.decode(bytes, policy, budget, token);
             YsmImportResult imported = YsmModelImporter.importPayload(wire, policy, budget, token)) {
            r.outerVersion = 3;
            r.innerVersion = wire.innerVersion();
            r.lossless = false;
            r.restorePerformed = !noRestore;
            fillYsmAssets(r, imported);
            Map<String, byte[]> files = new LinkedHashMap<>();

            // Track keys already exported as sound/avatar/gui so we don't duplicate them into textures/
            Set<ResourceKey> classifiedKeys = new HashSet<>();
            var assets = imported.assets();

            List<String> soundPaths = new ArrayList<>();
            for (var snd : assets.sounds().entrySet()) {
                ResourceKey sk = snd.getValue().bytes();
                classifiedKeys.add(sk);
                byte[] sndBytes = imported.read(sk);
                String name = sanitizeFileName(snd.getKey());
                String ext = KilnJsonBridge.detectAudioExt(name, sndBytes);
                String rel = "sounds/" + name + ext;
                files.put(rel, sndBytes);
                soundPaths.add(rel);
            }
            if (!assets.soundHashes().isEmpty()) {
                Map<String, String> hashes = new LinkedHashMap<>();
                assets.soundHashes().forEach((k, v) -> hashes.put(k, HexFormat.of().formatHex(v)));
                KilnYsmWriter.putUtf8(files, "sounds/_hashes.json", KilnReport.GSON.toJson(hashes));
            }
            for (var ap : assets.audioPages().entrySet()) {
                classifiedKeys.add(ap.getValue().raw());
            }

            for (var lang : assets.languages().entries().entrySet()) {
                KilnYsmWriter.putUtf8(files, "lang/" + sanitizeFileName(lang.getKey()) + ".json",
                        KilnReport.GSON.toJson(lang.getValue()));
            }
            if (!assets.languages().hashes().isEmpty()) {
                Map<String, String> hashes = new LinkedHashMap<>();
                assets.languages().hashes().forEach((k, v) -> hashes.put(k, HexFormat.of().formatHex(v)));
                KilnYsmWriter.putUtf8(files, "lang/_hashes.json", KilnReport.GSON.toJson(hashes));
            }

            for (var av : assets.avatars().entrySet()) {
                ResourceKey ak = av.getValue().bytes();
                classifiedKeys.add(ak);
                byte[] imgBytes = imported.read(ak);
                String ext = KilnJsonBridge.detectImageExt(imgBytes, av.getValue().encoding());
                String name = sanitizeFileName(av.getKey());
                if (!name.toLowerCase(Locale.ROOT).endsWith(ext)) name += ext;
                files.put("avatars/" + name, imgBytes);
            }
            for (var g : assets.gui().entrySet()) {
                ResourceKey gk = g.getValue().bytes();
                classifiedKeys.add(gk);
                byte[] imgBytes = imported.read(gk);
                String ext = KilnJsonBridge.detectImageExt(imgBytes, g.getValue().encoding());
                String name = sanitizeFileName(g.getKey());
                if (!name.toLowerCase(Locale.ROOT).endsWith(ext)) name += ext;
                files.put("gui/" + name, imgBytes);
            }

            // Remaining resources are model textures
            List<String> texPaths = new ArrayList<>();
            for (ResourceKey key : imported.resources()) {
                if (classifiedKeys.contains(key)) continue;
                byte[] resBytes = imported.read(key);
                String name = sanitizeFileName(key.path().replace('/', '_'));
                String ext = KilnJsonBridge.detectImageExt(resBytes, null);
                if (!name.toLowerCase(Locale.ROOT).endsWith(ext)
                        && !name.toLowerCase(Locale.ROOT).endsWith(".png")
                        && !name.toLowerCase(Locale.ROOT).endsWith(".webp")
                        && !name.toLowerCase(Locale.ROOT).endsWith(".jpg")
                        && !name.toLowerCase(Locale.ROOT).endsWith(".avif")) {
                    name += ext;
                }
                String rel = "textures/" + name;
                files.put(rel, resBytes);
                texPaths.add(rel);
            }

            // Extract animations & animation controllers once from the shared scene projection
            Map<String, String> animMap = new LinkedHashMap<>();
            List<String> ctrlPaths = new ArrayList<>();
            JsonObject flatAnimations = null;
            for (var v : imported.variants()) {
                if (v.document().isEmpty()) continue;
                KilnJsonBridge.ExtractedScene scene = KilnJsonBridge.extractScene(v.document().get());
                flatAnimations = scene.flatAnimations();
                for (var e : scene.animationFiles().entrySet()) {
                    String safeSet = sanitizeFileName(e.getKey());
                    String rel = "animations/" + safeSet + ".animation.json";
                    KilnYsmWriter.putUtf8(files, rel, KilnReport.GSON.toJson(e.getValue()));
                    animMap.put(safeSet, rel);
                }
                for (var e : scene.controllerFiles().entrySet()) {
                    String safeSet = sanitizeFileName(e.getKey());
                    String rel = "controller/" + safeSet + ".json";
                    KilnYsmWriter.putUtf8(files, rel, KilnReport.GSON.toJson(e.getValue()));
                    ctrlPaths.add(rel);
                }
                if (scene.animationCount() > 0) r.assets.put("animations", scene.animationCount());
                if (scene.controllerCount() > 0) r.assets.put("controllers", scene.controllerCount());
                int limLimit = Math.min(scene.limitations().size(), 10);
                for (int i = 0; i < limLimit; i++) {
                    r.diagnostics.add("scene-note: " + scene.limitations().get(i));
                }
                if (scene.limitations().size() > limLimit) {
                    r.diagnostics.add("scene-note: ... and " + (scene.limitations().size() - limLimit) + " more limitations");
                }
                break;
            }

            if (noRestore) {
                r.diagnostics.add("no-restore: skipped geometry restoration; extracted assets, animations & controllers only");
                writePackage(output, baseName, target, files, r);
                return;
            }

            String primaryTexName = texPaths.isEmpty() ? null : Path.of(texPaths.get(0)).getFileName().toString();
            byte[] primaryTexBytes = texPaths.isEmpty() ? null : files.get(texPaths.get(0));
            String mainModelPath = null, armModelPath = null;
            for (var v : imported.variants()) {
                if (v.document().isEmpty()) {
                    r.diagnostics.add("empty-variant: " + v.sourceType() + "/" + v.sourceKey() + " (" + v.limitation() + ")");
                    continue;
                }
                ModelDocument doc = v.document().get();
                String vLabel = v.sourceType() + "/" + v.sourceKey();
                KilnRestore.RestoredModel restored = KilnRestore.restore(vLabel, doc);
                r.variants.add(restored.stats());
                r.diagnostics.addAll(restored.diagnostics());

                String safeVar = sanitizeFileName(v.sourceKey());
                if (target == KilnOptions.Target.BBMODEL) {
                    String bbJson = KilnBbmodelWriter.toBbmodelJson(baseName + "_" + safeVar, restored, doc.bindPose(),
                            primaryTexName, primaryTexBytes, "main".equals(v.sourceKey()) ? flatAnimations : null);
                    KilnYsmWriter.putUtf8(files, "models/" + safeVar + ".bbmodel", bbJson);
                } else {
                    String geoPath = "models/" + safeVar + ".json";
                    String geoJson = KilnBedrockWriter.toGeoJson("geometry." + KilnBbmodelWriter.sanitizeId(baseName + "_" + safeVar),
                            restored, doc.bindPose());
                    KilnYsmWriter.putUtf8(files, geoPath, geoJson);
                    if ("main".equals(v.sourceKey())) mainModelPath = geoPath;
                    else if ("arm".equals(v.sourceKey())) armModelPath = geoPath;
                }
            }
            if (target == KilnOptions.Target.YSM_ZIP || target == KilnOptions.Target.YSM_DIR) {
                KilnYsmWriter.putUtf8(files, "ysm.json",
                        KilnYsmWriter.buildYsmManifest(KilnBbmodelWriter.sanitizeId(baseName), baseName,
                                mainModelPath, armModelPath, texPaths, animMap, ctrlPaths, soundPaths));
            }
            writePackage(output, baseName, target, files, r);
        }
    }

    private static void unpackMxc(byte[] bytes, String baseName, Path output, KilnOptions.Target target,
                                    boolean noRestore, KilnReport r, DecodePolicy policy, ResourceBudget budget,
                                    CancellationToken token) throws Exception {
        r.lossless = false;
        r.restorePerformed = !noRestore;
        Map<String, byte[]> files = new LinkedHashMap<>();
        KilnMxcExtractor.Result extra;
        try (AssetContainer container = AssetContainerReader.read(bytes, policy, budget, token)) {
            r.diagnostics.add("mxc-version: " + container.rawVersion() + " schema=" + container.schema());
            List<String> chunkNames = new ArrayList<>();
            for (ChunkInfo ci : container.chunksInOrder()) chunkNames.add(ci.type());
            r.diagnostics.add("mxc-chunks: " + String.join(", ", chunkNames));
            extra = KilnMxcExtractor.extract(container, policy, budget, token, files);
        }
        r.diagnostics.addAll(extra.notes());
        if (!extra.soundPaths().isEmpty()) r.assets.put("sounds", extra.soundPaths().size());
        if (extra.languages() > 0) r.assets.put("languages", extra.languages());
        if (extra.pbrMaps() > 0) r.assets.put("pbrMaps", extra.pbrMaps());
        if (extra.guiImages() > 0) r.assets.put("gui", extra.guiImages());
        if (extra.avatars() > 0) r.assets.put("avatars", extra.avatars());
        var adapter = new MxcModelAdapter();
        var req = new ImportRequest(
                new ModelSource(baseName, new ResourceKey(baseName + ".mxc"), k -> new ByteArrayInputStream(bytes)),
                FormatHint.YSM_V3, policy, budget, token);
        try (ImportResult result = adapter.importModel(req)) {
            for (ImportDiagnostic d : result.diagnostics()) {
                r.diagnostics.add("mxc-diag: " + d.message());
            }
            List<String> texPaths = new ArrayList<>();
            if (result.resources() instanceof ResourceCatalog catalog) {
                for (ResourceKey key : catalog.entries()) {
                    try (var in = catalog.open(key)) {
                        byte[] data = in.readAllBytes();
                        String name = sanitizeFileName(key.path().replace('/', '_'));
                        String ext = KilnJsonBridge.detectImageExt(data, null);
                        if (!name.toLowerCase(Locale.ROOT).endsWith(ext)
                                && !name.toLowerCase(Locale.ROOT).endsWith(".png")
                                && !name.toLowerCase(Locale.ROOT).endsWith(".webp")
                                && !name.toLowerCase(Locale.ROOT).endsWith(".jpg")
                                && !name.toLowerCase(Locale.ROOT).endsWith(".avif")) {
                            name += ext;
                        }
                        String rel = "textures/" + name;
                        files.put(rel, data);
                        texPaths.add(rel);
                    }
                }
            }
            texPaths.addAll(extra.extraTexPaths());
            if (!texPaths.isEmpty()) r.assets.put("textures", texPaths.size());

            // Extract MXC animations, controllers, and archival settings/user_functions metadata
            Map<String, String> animMap = new LinkedHashMap<>();
            List<String> ctrlPaths = new ArrayList<>();
            JsonObject flatAnimations = null;
            if (!result.models().isEmpty()) {
                ModelDocument firstDoc = result.models().get(0).asset().document();
                KilnJsonBridge.ExtractedScene scene = KilnJsonBridge.extractScene(firstDoc);
                flatAnimations = scene.flatAnimations();
                for (var e : scene.animationFiles().entrySet()) {
                    String safeSet = sanitizeFileName(e.getKey());
                    String rel = "animations/" + safeSet + ".animation.json";
                    KilnYsmWriter.putUtf8(files, rel, KilnReport.GSON.toJson(e.getValue()));
                    animMap.put(safeSet, rel);
                }
                for (var e : scene.controllerFiles().entrySet()) {
                    String safeSet = sanitizeFileName(e.getKey());
                    String rel = "controller/" + safeSet + ".json";
                    KilnYsmWriter.putUtf8(files, rel, KilnReport.GSON.toJson(e.getValue()));
                    ctrlPaths.add(rel);
                }
                if (scene.animationCount() > 0) r.assets.put("animations", scene.animationCount());
                if (scene.controllerCount() > 0) r.assets.put("controllers", scene.controllerCount());

                JsonObject mxcMeta = extra.metadata().deepCopy();
                if (firstDoc.metadata().get("settings") != null) {
                    mxcMeta.add("settings", KilnJsonBridge.toGson(firstDoc.metadata().get("settings")));
                }
                if (firstDoc.metadata().get("user_functions") != null) {
                    mxcMeta.add("user_functions", KilnJsonBridge.toGson(firstDoc.metadata().get("user_functions")));
                }
                if (mxcMeta.size() > 0) {
                    KilnYsmWriter.putUtf8(files, "_kiln/mxc-metadata.json", KilnReport.GSON.toJson(mxcMeta));
                }
            }

            if (!noRestore) {
                String primaryTexName = texPaths.isEmpty() ? null : Path.of(texPaths.get(0)).getFileName().toString();
                byte[] primaryTexBytes = texPaths.isEmpty() ? null : files.get(texPaths.get(0));
                String mainModelPath = null;
                boolean first = true;
                for (ImportResult.Model model : result.models()) {
                    ModelDocument doc = model.asset().document();
                    var restored = KilnRestore.restore(model.key(), doc);
                    r.variants.add(restored.stats());
                    r.diagnostics.addAll(restored.diagnostics());
                    String safe = sanitizeFileName(model.key());
                    if (target == KilnOptions.Target.BBMODEL) {
                        KilnYsmWriter.putUtf8(files, "models/" + safe + ".bbmodel",
                                KilnBbmodelWriter.toBbmodelJson(baseName + "_" + safe, restored, doc.bindPose(),
                                        primaryTexName, primaryTexBytes, first ? flatAnimations : null));
                    } else {
                        String geoPath = "models/" + safe + ".json";
                        KilnYsmWriter.putUtf8(files, geoPath,
                                KilnBedrockWriter.toGeoJson("geometry." + KilnBbmodelWriter.sanitizeId(baseName), restored, doc.bindPose()));
                        if (mainModelPath == null) mainModelPath = geoPath;
                    }
                    first = false;
                }
                if (target == KilnOptions.Target.YSM_ZIP || target == KilnOptions.Target.YSM_DIR) {
                    KilnYsmWriter.putUtf8(files, "ysm.json",
                            KilnYsmWriter.buildYsmManifest(KilnBbmodelWriter.sanitizeId(baseName), baseName,
                                    mainModelPath, null, texPaths, animMap, ctrlPaths, extra.soundPaths()));
                }
            }
        }
        writePackage(output, baseName, target, files, r);
    }

    private static void unpackGenericImport(ModelFormatAdapter adapter, FormatHint hint, Path input, byte[] bytes,
                                            String baseName, Path output, KilnOptions.Target target, boolean noRestore,
                                            KilnReport r, DecodePolicy policy, ResourceBudget budget,
                                            CancellationToken token) throws Exception {
        r.lossless = false;
        r.restorePerformed = !noRestore;
        Map<String, byte[]> files = new LinkedHashMap<>();
        var req = new ImportRequest(singleSource(input, bytes), hint, policy, budget, token);
        try (ImportResult result = adapter.importModel(req)) {
            for (ImportDiagnostic d : result.diagnostics()) {
                r.diagnostics.add(adapter.formatId() + "-diag: " + d.message());
            }
            List<String> texPaths = new ArrayList<>();
            List<String> soundPaths = new ArrayList<>();
            int scripts = 0;
            if (result.resources() instanceof ResourceCatalog catalog) {
                for (ResourceKey key : catalog.entries()) {
                    try (var in = catalog.open(key)) {
                        byte[] data = in.readAllBytes();
                        String lower = key.path().toLowerCase(Locale.ROOT);
                        if (lower.endsWith(".bbmodel")) {
                            files.put("models/" + sanitizeFileName(Path.of(key.path()).getFileName().toString()), data);
                        } else if (lower.endsWith(".lua")) {
                            files.put("scripts/" + key.path().replace('\\', '/'), data);
                            scripts++;
                        } else if (lower.endsWith(".ogg") || lower.endsWith(".wav")) {
                            String rel = "sounds/" + sanitizeFileName(Path.of(key.path()).getFileName().toString());
                            files.put(rel, data);
                            soundPaths.add(rel);
                        } else if (lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".jpg")) {
                            String rel = "textures/" + sanitizeFileName(key.path().replace('/', '_'));
                            files.put(rel, data);
                            texPaths.add(rel);
                        } else {
                            files.put("assets/" + key.path().replace('\\', '/'), data);
                        }
                    }
                }
            }
            r.assets.put("textures", texPaths.size());
            if (!soundPaths.isEmpty()) r.assets.put("sounds", soundPaths.size());
            if (scripts > 0) r.assets.put("scripts", scripts);
            r.assets.put("models", result.models().size());

            if (!noRestore && files.keySet().stream().noneMatch(k -> k.endsWith(".bbmodel") && target == KilnOptions.Target.BBMODEL)) {
                String primaryTexName = texPaths.isEmpty() ? null : Path.of(texPaths.get(0)).getFileName().toString();
                byte[] primaryTexBytes = texPaths.isEmpty() ? null : files.get(texPaths.get(0));
                String mainModelPath = null;
                for (ImportResult.Model model : result.models()) {
                    ModelDocument doc = model.asset().document();
                    var restored = KilnRestore.restore(model.key(), doc);
                    r.variants.add(restored.stats());
                    r.diagnostics.addAll(restored.diagnostics());
                    String safe = sanitizeFileName(model.key());
                    if (target == KilnOptions.Target.BBMODEL) {
                        KilnYsmWriter.putUtf8(files, "models/" + safe + ".bbmodel",
                                KilnBbmodelWriter.toBbmodelJson(baseName + "_" + safe, restored, doc.bindPose(),
                                        primaryTexName, primaryTexBytes));
                    } else {
                        String geoPath = "models/" + safe + ".json";
                        KilnYsmWriter.putUtf8(files, geoPath,
                                KilnBedrockWriter.toGeoJson("geometry." + KilnBbmodelWriter.sanitizeId(baseName + "_" + safe),
                                        restored, doc.bindPose()));
                        if (mainModelPath == null) mainModelPath = geoPath;
                    }
                }
                if (target == KilnOptions.Target.YSM_ZIP || target == KilnOptions.Target.YSM_DIR) {
                    KilnYsmWriter.putUtf8(files, "ysm.json",
                            KilnYsmWriter.buildYsmManifest(KilnBbmodelWriter.sanitizeId(baseName), baseName,
                                    mainModelPath, null, texPaths, Map.of(), List.of(), soundPaths));
                }
            }
        }
        writePackage(output, baseName, target, files, r);
    }

    private static void unpackGltfToBlender(Path input, byte[] bytes, String baseName, Path output,
                                            KilnReport r, DecodePolicy policy, ResourceBudget budget,
                                            CancellationToken token) throws Exception {
        r.target = KilnOptions.Target.BLENDER.id();
        r.lossless = false;
        r.restorePerformed = false;
        String ext = input.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".gltf") ? ".gltf" : ".glb";
        String glbName = "scene" + ext;
        String safeId = KilnBbmodelWriter.sanitizeId(baseName);
        String blendName = safeId + ".blend";

        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(glbName, bytes);

        try (ImportResult result = new GltfModelImporter().importModel(
                new ImportRequest(singleSource(input, bytes), FormatHint.AUTO, policy, budget, token))) {
            r.assets.put("models", result.models().size());
            int bones = 0, meshes = 0, mats = 0;
            for (var m : result.models()) {
                bones += m.asset().document().skeleton().boneCount();
                meshes += m.asset().document().meshes().size();
                mats += m.asset().document().materials().size();
            }
            r.assets.put("bones", bones);
            r.assets.put("meshes", meshes);
            r.assets.put("materials", mats);
            if (result.resources() instanceof ResourceCatalog catalog) {
                int tex = 0;
                for (ResourceKey key : catalog.entries()) {
                    try (var in = catalog.open(key)) {
                        files.put("textures/" + sanitizeFileName(key.path().replace('/', '_')), in.readAllBytes());
                        tex++;
                    }
                }
                r.assets.put("textures", tex);
            }
            for (ImportDiagnostic d : result.diagnostics()) {
                r.diagnostics.add("gltf-diag: " + d.message());
            }
        }

        KilnYsmWriter.putUtf8(files, "build_scene.py", KilnBlenderWriter.buildSceneScript(safeId, glbName, blendName));
        Path projectDir = output.resolve(baseName);
        r.outputPath = projectDir.toString();
        KilnYsmWriter.putUtf8(files, "_kiln/report.json", r.toJson());
        KilnYsmWriter.writeDirectory(projectDir, files);

        Optional<Path> blender = KilnBlenderWriter.detectBlender();
        if (blender.isPresent()) {
            boolean ok = KilnBlenderWriter.tryBuildBlend(blender.get(), projectDir, r.diagnostics);
            if (ok) r.outputPath = projectDir.resolve(blendName).toString();
        } else {
            r.diagnostics.add("blender-not-found: run `blender --background --python build_scene.py` inside " + projectDir);
        }
        r.writeTo(projectDir.resolve("_kiln").resolve("report.json"));
    }

    private static ModelFormatAdapter openCpmAdapter(Path input) {
        String lower = input.getFileName().toString().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".cpmproject")) return new CpmProjectAdapter();
        if (lower.endsWith(".zip")) return new CpmArchiveAdapter();
        return new CpmBinaryAdapter();
    }

    private static ModelSource singleSource(Path input, byte[] bytes) {
        String fileName = input.getFileName().toString();
        return new ModelSource(stripExt(fileName), new ResourceKey(fileName), k -> new ByteArrayInputStream(bytes));
    }

    private static void fillGenericImportStats(KilnReport r, ImportResult result) {
        r.assets.put("models", result.models().size());
        for (var m : result.models()) {
            var restored = KilnRestore.restore(m.key(), m.asset().document());
            r.variants.add(restored.stats());
        }
        for (ImportDiagnostic d : result.diagnostics()) {
            r.diagnostics.add(d.message());
        }
    }

    private static void writePackage(Path output, String baseName, KilnOptions.Target target,
                                     Map<String, byte[]> files, KilnReport report) throws IOException {
        KilnYsmWriter.putUtf8(files, "_kiln/report.json", report.toJson());
        if (target == KilnOptions.Target.YSM_ZIP) {
            Path zipPath = output.toString().toLowerCase(Locale.ROOT).endsWith(".zip")
                    ? output : output.resolve(baseName + ".unencrypted.zip");
            report.outputPath = zipPath.toString();
            KilnYsmWriter.putUtf8(files, "_kiln/report.json", report.toJson());
            KilnYsmWriter.writeZip(zipPath, files);
        } else if (target == KilnOptions.Target.BBMODEL) {
            List<String> bbEntries = files.keySet().stream().filter(k -> k.endsWith(".bbmodel")).toList();
            if (bbEntries.size() == 1 && output.toString().toLowerCase(Locale.ROOT).endsWith(".bbmodel")) {
                if (output.getParent() != null) Files.createDirectories(output.getParent());
                Files.write(output, files.get(bbEntries.get(0)));
                report.outputPath = output.toString();
                report.writeTo(output.resolveSibling("_kiln").resolve("report.json"));
            } else if (bbEntries.size() == 1) {
                Path bbFile = output.resolve(baseName + ".bbmodel");
                if (bbFile.getParent() != null) Files.createDirectories(bbFile.getParent());
                Files.write(bbFile, files.get(bbEntries.get(0)));
                report.outputPath = bbFile.toString();
                report.writeTo(output.resolve("_kiln").resolve("report.json"));
            } else {
                Path dir = output.resolve(baseName);
                report.outputPath = dir.toString();
                KilnYsmWriter.putUtf8(files, "_kiln/report.json", report.toJson());
                KilnYsmWriter.writeDirectory(dir, files);
            }
        } else {
            Path dir = output.resolve(baseName);
            report.outputPath = dir.toString();
            KilnYsmWriter.putUtf8(files, "_kiln/report.json", report.toJson());
            KilnYsmWriter.writeDirectory(dir, files);
        }
    }

    private static void fillYsmAssets(KilnReport r, YsmImportResult imported) {
        var assets = imported.assets();
        r.assets.put("resources", imported.resources().size());
        r.assets.put("sounds", assets.sounds().size());
        r.assets.put("languages", assets.languages().entries().size());
        r.assets.put("avatars", assets.avatars().size());
        r.assets.put("gui", assets.gui().size());
    }

    private static String stripExt(String name) {
        int i = name.lastIndexOf('.');
        return i > 0 ? name.substring(0, i) : name;
    }

    private static String sanitizeFileName(String raw) {
        String s = raw.replaceAll("[^\\p{L}\\p{N}._() -]", "_");
        return s.isBlank() ? "item" : s;
    }
}
