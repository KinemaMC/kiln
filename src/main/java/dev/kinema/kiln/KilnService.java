package dev.kinema.kiln;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.spm.core.api.*;
import dev.spm.core.format.bbmodel.BbmodelModelAdapter;
import dev.spm.core.format.mxc.AssetContainer;
import dev.spm.core.format.mxc.AssetContainerReader;
import dev.spm.core.format.mxc.ChunkInfo;
import dev.spm.core.format.mxc.MxcModelAdapter;
import dev.spm.core.format.ysm.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Shared service layer invoked identically by both KilnMain (CLI) and KilnWebServer (WebUI). */
public final class KilnService {
    private KilnService() {}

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
                    for (var v : imported.variants()) {
                        if (v.document().isEmpty()) {
                            r.diagnostics.add("empty-variant: " + v.sourceType() + "/" + v.sourceKey() + " (" + v.limitation() + ")");
                            continue;
                        }
                        var restored = KilnRestore.restore(v.sourceType() + "/" + v.sourceKey(), v.document().get());
                        r.variants.add(restored.stats());
                    }
                }
            }
            case MXC -> {
                try (AssetContainer container = AssetContainerReader.read(bytes, policy, budget, token)) {
                    r.diagnostics.add("mxc-version: " + container.rawVersion() + " schema=" + container.schema());
                    r.assets.put("chunks", container.chunksInOrder().size());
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
            default -> r.diagnostics.add("format detected as " + fmt.id() + "; recommended target=" + fmt.recommendedTarget());
        }
        r.durationMs = (System.nanoTime() - t0) / 1_000_000L;
        return r;
    }

    public static List<KilnReport> list(Path dir) throws IOException {
        List<KilnReport> out = new ArrayList<>();
        try (var s = Files.list(dir)) {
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
            default -> throw new IllegalArgumentException(
                    "Format " + fmt.id() + " is not yet implemented in MVP unpack (recommended target: " + fmt.recommendedTarget() + ")");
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
        var req = new ImportRequest(
                new ModelSource(baseName, new ResourceKey(bbmodelPath.getFileName().toString()),
                        k -> new ByteArrayInputStream(bytes)),
                FormatHint.BBMODEL, policy, budget, token);

        Map<String, byte[]> files = new LinkedHashMap<>();
        List<String> texturePaths = new ArrayList<>();
        // Extract embedded PNG textures from the .bbmodel JSON so exported YSM stays self-contained
        JsonObject rootObj = JsonParser.parseString(rawJson).getAsJsonObject();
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

        try (ImportResult result = adapter.importModel(req)) {
            ModelDocument doc = result.models().get(0).asset().document();
            var restored = KilnRestore.restore("player/main", doc);
            r.variants.add(restored.stats());
            String geoJson = KilnBedrockWriter.toGeoJson("geometry." + KilnBbmodelWriter.sanitizeId(baseName), restored, doc.bindPose());
            KilnYsmWriter.putUtf8(files, "models/main.json", geoJson);
            String manifest = KilnYsmWriter.buildYsmManifest(
                    KilnBbmodelWriter.sanitizeId(baseName), baseName,
                    "models/main.json", null, texturePaths, List.of());
            KilnYsmWriter.putUtf8(files, "ysm.json", manifest);
        }
        r.assets.put("textures", texturePaths.size());
        r.diagnostics.add("Exported public unencrypted YSM layout. For official Blockbench ysm-utils workflow, download from " + KilnOptions.YSM_UTILS_REPO);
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

            // Extract raw textures, sounds, avatars, gui, and language tables
            List<String> texPaths = new ArrayList<>();
            int ti = 0;
            for (ResourceKey key : imported.resources()) {
                byte[] resBytes = imported.read(key);
                String name = sanitizeFileName(key.path().replace('/', '_'));
                if (isPng(resBytes) && !name.toLowerCase(Locale.ROOT).endsWith(".png")) name += ".png";
                String rel = "textures/" + name;
                files.put(rel, resBytes);
                if (name.toLowerCase(Locale.ROOT).endsWith(".png") || name.toLowerCase(Locale.ROOT).endsWith(".webp") || ti == 0) {
                    texPaths.add(rel);
                }
                ti++;
            }
            var assets = imported.assets();
            for (var snd : assets.sounds().entrySet()) {
                String path = "sounds/" + sanitizeFileName(snd.getKey());
                files.put(path, imported.read(snd.getValue().bytes()));
            }
            for (var lang : assets.languages().entries().entrySet()) {
                KilnYsmWriter.putUtf8(files, "lang/" + sanitizeFileName(lang.getKey()) + ".json", KilnReport.GSON.toJson(lang.getValue()));
            }

            if (noRestore) {
                r.diagnostics.add("no-restore: skipped geometry restoration; extracted assets only");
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
                            primaryTexName, primaryTexBytes);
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
                                mainModelPath, armModelPath, texPaths, List.of()));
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
        try (AssetContainer container = AssetContainerReader.read(bytes, policy, budget, token)) {
            r.diagnostics.add("mxc-version: " + container.rawVersion() + " schema=" + container.schema());
            List<String> chunkNames = new ArrayList<>();
            for (ChunkInfo ci : container.chunksInOrder()) chunkNames.add(ci.type());
            r.diagnostics.add("mxc-chunks: " + String.join(", ", chunkNames));
        }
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
                        String rel = "textures/" + sanitizeFileName(key.path().replace('/', '_'));
                        files.put(rel, data);
                        texPaths.add(rel);
                    }
                }
            }
            if (!noRestore) {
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
                                KilnBedrockWriter.toGeoJson("geometry." + KilnBbmodelWriter.sanitizeId(baseName), restored, doc.bindPose()));
                        if (mainModelPath == null) mainModelPath = geoPath;
                    }
                }
                if (target == KilnOptions.Target.YSM_ZIP || target == KilnOptions.Target.YSM_DIR) {
                    KilnYsmWriter.putUtf8(files, "ysm.json",
                            KilnYsmWriter.buildYsmManifest(KilnBbmodelWriter.sanitizeId(baseName), baseName,
                                    mainModelPath, null, texPaths, List.of()));
                }
            }
        }
        writePackage(output, baseName, target, files, r);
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
            // Write single .bbmodel directly if only one model exists, else directory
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

    private static boolean isPng(byte[] b) {
        return b.length >= 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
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
