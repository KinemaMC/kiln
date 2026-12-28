package dev.kinema.kiln;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.spm.core.api.BonePose;
import dev.spm.core.api.Skeleton;
import java.util.*;

/** Writes Bedrock 1.12.0 geometry JSON from a restored model. */
public final class KilnBedrockWriter {
    private static final double BLOCK_TO_PIXEL = 16.0;

    private KilnBedrockWriter() {}

    public static String toGeoJson(String identifier, KilnRestore.RestoredModel model, BonePose bindPose) {
        JsonObject root = new JsonObject();
        root.addProperty("format_version", "1.12.0");

        JsonArray geos = new JsonArray();
        JsonObject geo = new JsonObject();
        JsonObject desc = new JsonObject();
        desc.addProperty("identifier", identifier);
        desc.addProperty("texture_width", model.textureWidth());
        desc.addProperty("texture_height", model.textureHeight());
        desc.addProperty("visible_bounds_width", 2.0);
        desc.addProperty("visible_bounds_height", 3.0);
        desc.add("visible_bounds_offset", vec3(0, 1, 0));
        geo.add("description", desc);

        Map<Integer, List<KilnRestore.RestoredCube>> cubesByBone = new LinkedHashMap<>();
        for (KilnRestore.RestoredCube c : model.cubes()) {
            cubesByBone.computeIfAbsent(c.boneIndex(), k -> new ArrayList<>()).add(c);
        }

        Skeleton skel = model.skeleton();
        JsonArray bones = new JsonArray();
        for (int b = 0; b < skel.boneCount(); b++) {
            JsonObject bone = new JsonObject();
            bone.addProperty("name", skel.names().get(b));
            int parent = skel.parent(b);
            if (parent >= 0) {
                bone.addProperty("parent", skel.names().get(parent));
            }
            bone.add("pivot", vec3(
                    skel.pivot(b, 0) * BLOCK_TO_PIXEL,
                    skel.pivot(b, 1) * BLOCK_TO_PIXEL,
                    skel.pivot(b, 2) * BLOCK_TO_PIXEL));
            if (bindPose != null) {
                double rx = Math.toDegrees(bindPose.rotationAt(b, 0));
                double ry = Math.toDegrees(bindPose.rotationAt(b, 1));
                double rz = Math.toDegrees(bindPose.rotationAt(b, 2));
                if (Math.abs(rx) > 1e-6 || Math.abs(ry) > 1e-6 || Math.abs(rz) > 1e-6) {
                    bone.add("rotation", vec3(rx, ry, rz));
                }
            }
            List<KilnRestore.RestoredCube> bc = cubesByBone.getOrDefault(b, List.of());
            if (!bc.isEmpty()) {
                JsonArray cubesArr = new JsonArray();
                for (KilnRestore.RestoredCube c : bc) {
                    JsonObject cj = new JsonObject();
                    cj.add("origin", vec3(c.fromPx()[0], c.fromPx()[1], c.fromPx()[2]));
                    cj.add("size", vec3(
                            c.toPx()[0] - c.fromPx()[0],
                            c.toPx()[1] - c.fromPx()[1],
                            c.toPx()[2] - c.fromPx()[2]));
                    if (c.orientedBox()) {
                        cj.add("pivot", vec3(c.originPx()[0], c.originPx()[1], c.originPx()[2]));
                        cj.add("rotation", vec3(c.rotationDeg()[0], c.rotationDeg()[1], c.rotationDeg()[2]));
                    }
                    JsonObject uvObj = new JsonObject();
                    for (KilnRestore.FaceUv f : c.faces()) {
                        JsonObject fObj = new JsonObject();
                        JsonArray uv = new JsonArray();
                        uv.add(num(f.uv()[0]));
                        uv.add(num(f.uv()[1]));
                        JsonArray sz = new JsonArray();
                        sz.add(num(f.uvSize()[0]));
                        sz.add(num(f.uvSize()[1]));
                        fObj.add("uv", uv);
                        fObj.add("uv_size", sz);
                        uvObj.add(f.name(), fObj);
                    }
                    cj.add("uv", uvObj);
                    cubesArr.add(cj);
                }
                bone.add("cubes", cubesArr);
            }
            bones.add(bone);
        }
        geo.add("bones", bones);
        geos.add(geo);
        root.add("minecraft:geometry", geos);
        return KilnReport.GSON.toJson(root);
    }

    static JsonArray vec3(double x, double y, double z) {
        JsonArray a = new JsonArray();
        a.add(num(x));
        a.add(num(y));
        a.add(num(z));
        return a;
    }

    /** Plain fixed-precision decimal number (never emits uppercase scientific notation like 7.0E-4). */
    static java.math.BigDecimal num(double v) {
        double r = round4(v);
        if (r == 0.0) return java.math.BigDecimal.ZERO;
        var bd = java.math.BigDecimal.valueOf(r).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.scale() < 0 ? bd.setScale(0) : bd;
    }

    static double round4(double v) {
        if (!Double.isFinite(v)) return 0.0;
        double r = Math.rint(v * 10000.0) / 10000.0;
        return r == 0.0 ? 0.0 : r;
    }
}
