package dev.kinema.kiln;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Writes standard unencrypted YSM folder or .zip layouts (never encrypted containers). */
public final class KilnYsmWriter {
    private KilnYsmWriter() {}

    public static String buildYsmManifest(String modelId, String displayName,
                                          String mainModelPath, String armModelPath,
                                          List<String> texturePaths, List<String> animationPaths) {
        Map<String, String> animMap = new LinkedHashMap<>();
        for (int i = 0; i < animationPaths.size(); i++) {
            animMap.put(i == 0 ? "main" : ("extra_" + i), animationPaths.get(i));
        }
        return buildYsmManifest(modelId, displayName, mainModelPath, armModelPath, texturePaths, animMap, List.of(), List.of());
    }

    public static String buildYsmManifest(String modelId, String displayName,
                                          String mainModelPath, String armModelPath,
                                          List<String> texturePaths,
                                          Map<String, String> animationMap,
                                          List<String> controllerPaths,
                                          List<String> soundPaths) {
        JsonObject root = new JsonObject();
        root.addProperty("spec", 2);

        JsonObject metadata = new JsonObject();
        metadata.addProperty("name", displayName);
        metadata.addProperty("tips", "Exported as unencrypted YSM layout by Kiln " + KilnOptions.VERSION);
        metadata.addProperty("license", "All Rights Reserved");
        root.add("metadata", metadata);

        JsonObject properties = new JsonObject();
        properties.addProperty("height_scale", 1.0);
        properties.addProperty("width_scale", 1.0);
        if (!texturePaths.isEmpty()) {
            properties.addProperty("default_texture", texturePaths.get(0));
        }
        properties.addProperty("free", true);
        root.add("properties", properties);

        JsonObject files = new JsonObject();
        JsonObject player = new JsonObject();
        JsonObject model = new JsonObject();
        if (mainModelPath != null) model.addProperty("main", mainModelPath);
        if (armModelPath != null) model.addProperty("arm", armModelPath);
        player.add("model", model);

        JsonArray textures = new JsonArray();
        for (String t : texturePaths) textures.add(t);
        player.add("texture", textures);

        if (animationMap != null && !animationMap.isEmpty()) {
            JsonObject anim = new JsonObject();
            for (var e : animationMap.entrySet()) {
                anim.addProperty(e.getKey(), e.getValue());
            }
            player.add("animation", anim);
        }
        if (controllerPaths != null && !controllerPaths.isEmpty()) {
            JsonArray ctrls = new JsonArray();
            for (String cp : controllerPaths) ctrls.add(cp);
            player.add("animation_controllers", ctrls);
        }
        files.add("player", player);
        if (soundPaths != null && !soundPaths.isEmpty()) {
            JsonArray snds = new JsonArray();
            for (String sp : soundPaths) snds.add(sp);
            files.add("sounds", snds);
        }
        root.add("files", files);

        // Preserve stable ID hint for downstream tools
        JsonObject kilnMeta = new JsonObject();
        kilnMeta.addProperty("generator", "Kiln/" + KilnOptions.VERSION);
        kilnMeta.addProperty("model_id", modelId);
        root.add("_kiln_meta", kilnMeta);
        return KilnReport.GSON.toJson(root);
    }

    public static void writeZip(Path zipPath, Map<String, byte[]> files) throws IOException {
        if (zipPath.getParent() != null) Files.createDirectories(zipPath.getParent());
        try (var zos = new ZipOutputStream(Files.newOutputStream(zipPath))) {
            for (var entry : files.entrySet()) {
                ZipEntry ze = new ZipEntry(normalizeEntry(entry.getKey()));
                zos.putNextEntry(ze);
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
    }

    public static void writeDirectory(Path dirPath, Map<String, byte[]> files) throws IOException {
        Files.createDirectories(dirPath);
        for (var entry : files.entrySet()) {
            Path target = dirPath.resolve(normalizeEntry(entry.getKey())).normalize();
            if (!target.startsWith(dirPath.normalize())) {
                throw new IOException("Refusing unsafe output path: " + entry.getKey());
            }
            if (target.getParent() != null) Files.createDirectories(target.getParent());
            Files.write(target, entry.getValue());
        }
    }

    public static void putUtf8(Map<String, byte[]> files, String path, String content) {
        files.put(normalizeEntry(path), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String normalizeEntry(String path) {
        String p = path.replace('\\', '/');
        while (p.startsWith("/")) p = p.substring(1);
        return p;
    }
}
