package dev.kinema.kiln;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.spm.core.api.BonePose;
import dev.spm.core.api.Skeleton;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Writes Blockbench 4.10+ .bbmodel JSON projects from a restored model. */
public final class KilnBbmodelWriter {
    private static final double BLOCK_TO_PIXEL = 16.0;
    private static final String[] ALL_FACES = {"north", "east", "south", "west", "up", "down"};

    private KilnBbmodelWriter() {}

    public static String toBbmodelJson(String modelName, KilnRestore.RestoredModel model, BonePose bindPose,
                                       String textureFileName, byte[] texturePngBytes) {
        return toBbmodelJson(modelName, model, bindPose, textureFileName, texturePngBytes, null);
    }

    public static String toBbmodelJson(String modelName, KilnRestore.RestoredModel model, BonePose bindPose,
                                       String textureFileName, byte[] texturePngBytes,
                                       JsonObject bedrockFlatAnimations) {
        JsonObject root = new JsonObject();

        JsonObject meta = new JsonObject();
        meta.addProperty("format_version", "4.10");
        meta.addProperty("model_format", "bedrock");
        meta.addProperty("box_uv", false);
        root.add("meta", meta);

        root.addProperty("name", modelName);
        root.addProperty("model_identifier", "geometry." + sanitizeId(modelName));
        root.addProperty("visible_box", 1);

        JsonObject resolution = new JsonObject();
        resolution.addProperty("width", model.textureWidth());
        resolution.addProperty("height", model.textureHeight());
        root.add("resolution", resolution);

        String texUuid = deterministicUuid("tex:" + modelName);
        JsonArray elements = new JsonArray();
        Map<Integer, List<String>> cubeUuidsByBone = new LinkedHashMap<>();

        int seq = 0;
        for (KilnRestore.RestoredCube c : model.cubes()) {
            String uuid = deterministicUuid("cube:" + model.variantName() + ":" + (seq++) + ":" + c.name());
            JsonObject el = new JsonObject();
            el.addProperty("name", c.name());
            el.addProperty("box_uv", false);
            el.addProperty("type", "cube");
            el.add("from", KilnBedrockWriter.vec3(c.fromPx()[0], c.fromPx()[1], c.fromPx()[2]));
            el.add("to", KilnBedrockWriter.vec3(c.toPx()[0], c.toPx()[1], c.toPx()[2]));
            el.add("origin", KilnBedrockWriter.vec3(c.originPx()[0], c.originPx()[1], c.originPx()[2]));
            if (c.orientedBox()) {
                el.add("rotation", KilnBedrockWriter.vec3(c.rotationDeg()[0], c.rotationDeg()[1], c.rotationDeg()[2]));
            } else {
                el.add("rotation", KilnBedrockWriter.vec3(0, 0, 0));
            }
            el.addProperty("uuid", uuid);

            Map<String, KilnRestore.FaceUv> byName = new HashMap<>();
            for (KilnRestore.FaceUv f : c.faces()) byName.put(f.name(), f);
            JsonObject facesObj = new JsonObject();
            for (String fn : ALL_FACES) {
                KilnRestore.FaceUv f = byName.get(fn);
                JsonObject fj = new JsonObject();
                JsonArray uv = new JsonArray();
                if (f != null) {
                    uv.add(KilnBedrockWriter.num(f.uv()[0]));
                    uv.add(KilnBedrockWriter.num(f.uv()[1]));
                    uv.add(KilnBedrockWriter.num(f.uv()[0] + f.uvSize()[0]));
                    uv.add(KilnBedrockWriter.num(f.uv()[1] + f.uvSize()[1]));
                    fj.addProperty("texture", 0);
                } else {
                    uv.add(0); uv.add(0); uv.add(0); uv.add(0);
                    fj.add("texture", null);
                }
                fj.add("uv", uv);
                facesObj.add(fn, fj);
            }
            el.add("faces", facesObj);
            elements.add(el);
            cubeUuidsByBone.computeIfAbsent(c.boneIndex(), k -> new ArrayList<>()).add(uuid);
        }
        root.add("elements", elements);

        // Build nested outliner hierarchy matching Skeleton parent links
        Skeleton skel = model.skeleton();
        Map<String, String> boneUuidByName = new LinkedHashMap<>();
        for (int b = 0; b < skel.boneCount(); b++) {
            String name = skel.names().get(b);
            boneUuidByName.putIfAbsent(name, deterministicUuid("bone:" + b + ":" + name));
        }
        Map<Integer, List<Integer>> childrenByParent = new LinkedHashMap<>();
        List<Integer> roots = new ArrayList<>();
        for (int b = 0; b < skel.boneCount(); b++) {
            int p = skel.parent(b);
            if (p < 0) roots.add(b);
            else childrenByParent.computeIfAbsent(p, k -> new ArrayList<>()).add(b);
        }
        JsonArray outliner = new JsonArray();
        for (int r : roots) {
            outliner.add(buildGroup(r, skel, bindPose, childrenByParent, cubeUuidsByBone));
        }
        root.add("outliner", outliner);

        JsonArray textures = new JsonArray();
        if (texturePngBytes != null && texturePngBytes.length > 0) {
            JsonObject tx = new JsonObject();
            String mime = detectImageMime(textureFileName, texturePngBytes);
            tx.addProperty("name", textureFileName == null ? "default.png" : textureFileName);
            tx.addProperty("relative_path", "textures/" + (textureFileName == null ? "default.png" : textureFileName));
            tx.addProperty("id", "0");
            tx.addProperty("uuid", texUuid);
            tx.addProperty("source", "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(texturePngBytes));
            textures.add(tx);
        }
        root.add("textures", textures);
        root.add("animations", convertBedrockAnimations(modelName, bedrockFlatAnimations, boneUuidByName));
        return KilnReport.GSON.toJson(root);
    }

    private static JsonArray convertBedrockAnimations(String modelName, JsonObject flatAnims,
                                                      Map<String, String> boneUuidByName) {
        JsonArray out = new JsonArray();
        if (flatAnims == null || flatAnims.size() == 0) return out;
        for (var entry : flatAnims.entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            JsonObject src = entry.getValue().getAsJsonObject();
            String animName = entry.getKey();
            JsonObject anim = new JsonObject();
            anim.addProperty("uuid", deterministicUuid("anim:" + modelName + ":" + animName));
            anim.addProperty("name", animName);
            String loopStr = "once";
            if (src.has("loop") && src.get("loop").isJsonPrimitive()) {
                var lp = src.get("loop").getAsJsonPrimitive();
                if (lp.isBoolean()) loopStr = lp.getAsBoolean() ? "loop" : "once";
                else if (lp.isString()) {
                    String s = lp.getAsString();
                    if ("hold_on_last_frame".equals(s)) loopStr = "hold";
                    else if ("true".equalsIgnoreCase(s) || "loop".equalsIgnoreCase(s)) loopStr = "loop";
                }
            }
            anim.addProperty("loop", loopStr);
            if (src.has("animation_length") && src.get("animation_length").isJsonPrimitive()
                    && src.get("animation_length").getAsJsonPrimitive().isNumber()) {
                anim.addProperty("length", src.get("animation_length").getAsDouble());
            } else {
                anim.addProperty("length", 0);
            }
            anim.addProperty("snapping", 24);
            anim.addProperty("selected", false);
            JsonObject animators = new JsonObject();
            if (src.has("bones") && src.get("bones").isJsonObject()) {
                for (var be : src.getAsJsonObject("bones").entrySet()) {
                    if (!be.getValue().isJsonObject()) continue;
                    String boneName = be.getKey();
                    String boneUuid = boneUuidByName.getOrDefault(boneName, deterministicUuid("ext-bone:" + boneName));
                    JsonObject animator = new JsonObject();
                    animator.addProperty("name", boneName);
                    animator.addProperty("type", "bone");
                    JsonArray keyframes = new JsonArray();
                    JsonObject channels = be.getValue().getAsJsonObject();
                    for (String ch : new String[]{"rotation", "position", "scale"}) {
                        if (!channels.has(ch)) continue;
                        var chVal = channels.get(ch);
                        if (chVal.isJsonArray()) {
                            keyframes.add(makeKeyframe(animName, boneName, ch, 0.0, chVal.getAsJsonArray(), "linear"));
                        } else if (chVal.isJsonObject()) {
                            for (var ke : chVal.getAsJsonObject().entrySet()) {
                                double time;
                                try { time = Double.parseDouble(ke.getKey()); } catch (NumberFormatException ignored) { continue; }
                                var kv = ke.getValue();
                                if (kv.isJsonArray()) {
                                    keyframes.add(makeKeyframe(animName, boneName, ch, time, kv.getAsJsonArray(), "linear"));
                                } else if (kv.isJsonObject()) {
                                    JsonObject ko = kv.getAsJsonObject();
                                    String interp = ko.has("lerp_mode") && ko.get("lerp_mode").isJsonPrimitive()
                                            ? ko.get("lerp_mode").getAsString() : "linear";
                                    var pre = ko.has("pre") && ko.get("pre").isJsonArray() ? ko.getAsJsonArray("pre") : null;
                                    var post = ko.has("post") && ko.get("post").isJsonArray() ? ko.getAsJsonArray("post") : null;
                                    if (pre != null || post != null) {
                                        keyframes.add(makeKeyframe(animName, boneName, ch, time, pre != null ? pre : post, post, interp));
                                    }
                                }
                            }
                        }
                    }
                    animator.add("keyframes", keyframes);
                    animators.add(boneUuid, animator);
                }
            }
            anim.add("animators", animators);
            out.add(anim);
        }
        return out;
    }

    private static JsonObject makeKeyframe(String anim, String bone, String channel, double time,
                                           JsonArray vec, String interp) {
        return makeKeyframe(anim, bone, channel, time, vec, null, interp);
    }

    private static JsonObject makeKeyframe(String anim, String bone, String channel, double time,
                                           JsonArray pre, JsonArray post, String interp) {
        JsonObject kf = new JsonObject();
        kf.addProperty("channel", channel);
        kf.addProperty("time", KilnBedrockWriter.num(time));
        kf.addProperty("interpolation", interp);
        kf.addProperty("uuid", deterministicUuid("kf:" + anim + ":" + bone + ":" + channel + ":" + time));
        JsonArray dataPoints = new JsonArray();
        dataPoints.add(vecToDataPoint(pre));
        if (post != null && !post.equals(pre)) dataPoints.add(vecToDataPoint(post));
        kf.add("data_points", dataPoints);
        return kf;
    }

    private static JsonObject vecToDataPoint(JsonArray arr) {
        JsonObject dp = new JsonObject();
        dp.add("x", arr.size() > 0 ? arr.get(0) : new com.google.gson.JsonPrimitive(0));
        dp.add("y", arr.size() > 1 ? arr.get(1) : new com.google.gson.JsonPrimitive(0));
        dp.add("z", arr.size() > 2 ? arr.get(2) : new com.google.gson.JsonPrimitive(0));
        return dp;
    }

    private static JsonObject buildGroup(int b, Skeleton skel, BonePose bindPose,
                                         Map<Integer, List<Integer>> childrenByParent,
                                         Map<Integer, List<String>> cubeUuidsByBone) {
        JsonObject g = new JsonObject();
        String name = skel.names().get(b);
        g.addProperty("name", name);
        g.add("origin", KilnBedrockWriter.vec3(
                skel.pivot(b, 0) * BLOCK_TO_PIXEL,
                skel.pivot(b, 1) * BLOCK_TO_PIXEL,
                skel.pivot(b, 2) * BLOCK_TO_PIXEL));
        if (bindPose != null) {
            double rx = Math.toDegrees(bindPose.rotationAt(b, 0));
            double ry = Math.toDegrees(bindPose.rotationAt(b, 1));
            double rz = Math.toDegrees(bindPose.rotationAt(b, 2));
            if (Math.abs(rx) > 1e-6 || Math.abs(ry) > 1e-6 || Math.abs(rz) > 1e-6) {
                g.add("rotation", KilnBedrockWriter.vec3(rx, ry, rz));
            }
        }
        g.addProperty("uuid", deterministicUuid("bone:" + b + ":" + name));
        g.addProperty("export", true);
        g.addProperty("isOpen", false);
        JsonArray children = new JsonArray();
        for (String cu : cubeUuidsByBone.getOrDefault(b, List.of())) children.add(cu);
        for (int cb : childrenByParent.getOrDefault(b, List.of())) {
            children.add(buildGroup(cb, skel, bindPose, childrenByParent, cubeUuidsByBone));
        }
        g.add("children", children);
        return g;
    }

    static String sanitizeId(String name) {
        String s = name == null ? "model" : name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]+", "_");
        return s.isBlank() ? "model" : s;
    }

    private static String detectImageMime(String fileName, byte[] b) {
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        if (b.length >= 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) return "image/jpeg";
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".avif")) return "image/avif";
        return "image/png";
    }

    private static String deterministicUuid(String seed) {
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
