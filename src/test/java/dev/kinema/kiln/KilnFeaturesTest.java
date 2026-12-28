package dev.kinema.kiln;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.spm.core.api.*;
import dev.spm.core.format.ysm.YsmAssetBundle;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class KilnFeaturesTest {
    @Test void bridgesJsonTimelineAndVectorWithoutScientificNotation() {
        var tl = new ModelDocument.JsonTimeline(
                new float[]{0f, 10f, 20f},
                new float[]{0f, 0f, 0f, 0f, 45f, 0f, 0f, 90f, 0f},
                new int[]{1, 2},
                new float[]{0f, 50f, 0f, 0f, 90f, 0f},
                new byte[]{ModelDocument.JsonTimeline.CATMULL_ROM, ModelDocument.JsonTimeline.STEP}
        );
        JsonObject out = KilnJsonBridge.toGson(tl).getAsJsonObject();
        assertEquals(3, out.size());
        assertTrue(out.get("0").isJsonArray());
        JsonObject kf1 = out.getAsJsonObject("0.5");
        assertEquals("catmullrom", kf1.get("lerp_mode").getAsString());
        assertTrue(kf1.has("post"));
        JsonObject kf2 = out.getAsJsonObject("1");
        assertEquals("step", kf2.get("lerp_mode").getAsString());
        assertFalse(kf2.has("post"));

        // Ensure tiny decimals emit plain decimal text, never E-notation
        String small = KilnJsonBridge.toGson(new ModelDocument.JsonNumber(0.0005)).toString();
        assertFalse(small.contains("E") || small.contains("e"));
        assertEquals("0.0005", small);

        // Media extension sniffing
        assertEquals(".ogg", KilnJsonBridge.detectAudioExt("voice", new byte[]{'O', 'g', 'g', 'S', 0}));
        assertEquals(".wav", KilnJsonBridge.detectAudioExt("voice", new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E'}));
        assertEquals(".webp", KilnJsonBridge.detectImageExt(new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'}, null));
        assertEquals(".avif", KilnJsonBridge.detectImageExt(new byte[0], YsmAssetBundle.ImageEncoding.AVIF));
    }

    @Test void collapsesCubeHelperBonesBackOntoParentGroup() {
        var skel = new Skeleton(List.of("body", "cube_a"), new int[]{-1, 0}, new float[]{0, 0.5f, 0, 0.1f, 0.6f, 0.2f});
        var pose = new BonePose(
                new float[]{0, 0, 0, (float) Math.toRadians(15), (float) Math.toRadians(30), 0},
                new float[6],
                new float[]{1, 1, 1, 1, 1, 1},
                new boolean[2], new boolean[2], new int[]{255, 255});
        var cube = new KilnRestore.RestoredCube(
                "cube_a_c0", 1,
                new double[]{0, 0, 0}, new double[]{4, 4, 4},
                new double[]{2, 2, 2}, new double[]{0, 0, 0},
                false, false, List.of(), 0.0);
        var stats = new KilnReport.VariantStats();
        stats.name = "player/main";
        stats.bones = 2;
        var model = new KilnRestore.RestoredModel("player/main", skel, 64, 64, List.of(cube), stats, List.of());

        var res = KilnRestore.collapseCubeHelperBones(model, pose, Set.of("u-1"), Set.of("cube_a"));
        assertEquals(1, res.collapsedBones());
        assertEquals(1, res.model().skeleton().boneCount());
        assertEquals("body", res.model().skeleton().names().get(0));
        assertEquals(1, res.model().stats().obbCubes);
        assertEquals(0, res.model().stats().aabbCubes);
        var folded = res.model().cubes().get(0);
        assertEquals(0, folded.boneIndex());
        assertTrue(folded.orientedBox());
        assertEquals(15.0, folded.rotationDeg()[0], 1e-4);
        assertEquals(30.0, folded.rotationDeg()[1], 1e-4);
        assertEquals(1.6, folded.originPx()[0], 1e-4);

        String geo = KilnBedrockWriter.toGeoJson("geometry.test", res.model(), res.bindPose());
        assertTrue(geo.contains("\"rotation\""));
        assertTrue(geo.contains("\"pivot\""));
    }

    @Test void extractsAnimationsIntoBbmodelFormat() {
        var bone = new ModelDocument.JsonObject(Map.of(
                "rotation", new ModelDocument.JsonVector3(0, 15, 0)
        ));
        var clip = new ModelDocument.JsonObject(Map.of(
                "loop", new ModelDocument.JsonBoolean(true),
                "animation_length", new ModelDocument.JsonNumber(1.5),
                "bones", new ModelDocument.JsonObject(Map.of("head", bone))
        ));
        var meta = new ModelDocument.JsonObject(Map.of(
                "animations", new ModelDocument.JsonObject(Map.of("idle", clip)),
                "animation_controllers", new ModelDocument.JsonObject(Map.of())
        ));
        var skel = new Skeleton(List.of("head"), new int[]{-1}, new float[]{0, 0, 0});
        var doc = new ModelDocument("m", "ysm", skel, List.of(), BonePose.identity(1), List.of(), List.of(), meta);

        var scene = KilnJsonBridge.extractScene(doc);
        assertEquals(1, scene.animationCount());
        assertEquals(0, scene.controllerCount());

        var restored = KilnRestore.restore("player/main", doc);
        String bb = KilnBbmodelWriter.toBbmodelJson("m", restored, BonePose.identity(1), null, null, scene.flatAnimations());
        assertTrue(bb.contains("\"name\": \"idle\""));
        assertTrue(bb.contains("\"loop\": \"loop\""));
        assertTrue(bb.contains("\"channel\": \"rotation\""));
    }

    @Test void detectsPhase2AndPhase3FormatsAndGeneratesBlenderScript(@TempDir Path tmp) throws Exception {
        assertEquals(KilnFormat.MXC, KilnFormat.detect("model.ysm.mxc", new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'Y', 'S', 'G', 'P', '2', 0x0A, 0x0A}));
        assertEquals(KilnFormat.MXC, KilnFormat.detect("unknown.bin", new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'Y', 'S', 'G', 'P', '2'}));
        assertEquals(KilnFormat.CPM, KilnFormat.detect("a.cpmproject", new byte[]{'P', 'K', 3, 4}));
        assertEquals(KilnFormat.FIGURA, KilnFormat.detect("a.figura", new byte[]{'P', 'K', 3, 4}));
        assertEquals(KilnFormat.FIGURA, KilnFormat.detect("a.figura.zip", new byte[]{'P', 'K', 3, 4}));
        assertEquals(KilnFormat.FIGURA, KilnFormat.detect("a.nbt", new byte[]{0x0A, 0x00}));
        assertEquals(KilnFormat.GLTF, KilnFormat.detect("a.gltf", new byte[]{'{'}));
        assertEquals(KilnOptions.Target.BLENDER, KilnOptions.Target.parse("blender"));

        String py = KilnBlenderWriter.buildSceneScript("demo_model", "scene.glb", "demo_model.blend");
        assertTrue(py.contains("import_scene.gltf"));
        assertTrue(py.contains("scene.glb"));
        assertTrue(py.contains("demo_model.blend"));

        // Ensure recursive list sees nested assets
        Path sub = tmp.resolve("nested");
        Files.createDirectories(sub);
        Files.writeString(sub.resolve("sample.bbmodel"), "{\"meta\":{\"format_version\":\"4.10\",\"model_format\":\"bedrock\"}}", StandardCharsets.UTF_8);
        assertEquals(1, KilnService.list(tmp, true).size());
        assertEquals(0, KilnService.list(tmp, false).size());
    }

    @Test void endToEndFiguraZipAndGltfBlenderBundle(@TempDir Path tmp) throws Exception {
        // 1. Minimal valid .figura.zip containing one .bbmodel and one Lua script
        Path figZip = tmp.resolve("sample.figura.zip");
        String bbJson = """
                {
                  "meta": {"format_version": "4.10", "model_format": "bedrock", "box_uv": false},
                  "name": "sample",
                  "resolution": {"width": 16, "height": 16},
                  "elements": [{
                    "name": "cube",
                    "type": "cube",
                    "from": [0, 0, 0],
                    "to": [1, 1, 1],
                    "origin": [0, 0, 0],
                    "rotation": [0, 0, 0],
                    "uuid": "00000000-0000-0000-0000-000000000001",
                    "faces": {
                      "north": {"uv": [0, 0, 1, 1], "texture": null},
                      "east":  {"uv": [0, 0, 1, 1], "texture": null},
                      "south": {"uv": [0, 0, 1, 1], "texture": null},
                      "west":  {"uv": [0, 0, 1, 1], "texture": null},
                      "up":    {"uv": [0, 0, 1, 1], "texture": null},
                      "down":  {"uv": [0, 0, 1, 1], "texture": null}
                    }
                  }],
                  "outliner": ["00000000-0000-0000-0000-000000000001"],
                  "textures": [],
                  "animations": []
                }
                """;
        KilnYsmWriter.writeZip(figZip, Map.of(
                "avatar.json", "{\"name\":\"sample\"}".getBytes(StandardCharsets.UTF_8),
                "model.bbmodel", bbJson.getBytes(StandardCharsets.UTF_8),
                "script.lua", "function events.tick() end\n".getBytes(StandardCharsets.UTF_8)
        ));
        KilnReport figRep = KilnService.unpack(figZip, tmp.resolve("fig-out"), KilnOptions.Target.BBMODEL, false);
        assertEquals("figura", figRep.format);
        assertTrue(figRep.outputPath.endsWith(".bbmodel"), () -> "expected .bbmodel output, got " + figRep.outputPath);
        assertTrue(Files.isRegularFile(Path.of(figRep.outputPath)));
        assertEquals(1, figRep.assets.getOrDefault("scripts", 0));

        // 2. Minimal valid single-triangle .glb -> Blender project bundle
        byte[] binData = new byte[36]; // 3 float3 positions
        java.nio.ByteBuffer binBuf = java.nio.ByteBuffer.wrap(binData).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        binBuf.putFloat(0f).putFloat(0f).putFloat(0f)
              .putFloat(1f).putFloat(0f).putFloat(0f)
              .putFloat(0f).putFloat(1f).putFloat(0f);
        String gltfJson = "{\"asset\":{\"version\":\"2.0\"},\"buffers\":[{\"byteLength\":36}],"
                + "\"bufferViews\":[{\"buffer\":0,\"byteOffset\":0,\"byteLength\":36}],"
                + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\",\"min\":[0,0,0],\"max\":[1,1,0]}],"
                + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0}}]}]}";
        byte[] jsonBytes = gltfJson.getBytes(StandardCharsets.UTF_8);
        int jsonPad = (4 - (jsonBytes.length % 4)) % 4;
        byte[] paddedJson = Arrays.copyOf(jsonBytes, jsonBytes.length + jsonPad);
        Arrays.fill(paddedJson, jsonBytes.length, paddedJson.length, (byte) ' ');
        int totalLen = 12 + 8 + paddedJson.length + 8 + binData.length;
        java.nio.ByteBuffer glb = java.nio.ByteBuffer.allocate(totalLen).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        glb.putInt(0x46546C67).putInt(2).putInt(totalLen);
        glb.putInt(paddedJson.length).putInt(0x4E4F534A).put(paddedJson);
        glb.putInt(binData.length).putInt(0x004E4942).put(binData);
        Path glbPath = tmp.resolve("tri.glb");
        Files.write(glbPath, glb.array());

        KilnReport gltfRep = KilnService.unpack(glbPath, tmp.resolve("gltf-out"), KilnOptions.Target.BLENDER, false);
        assertEquals("gltf", gltfRep.format);
        assertEquals("blender", gltfRep.target);
        assertTrue(Files.isRegularFile(tmp.resolve("gltf-out").resolve("tri").resolve("scene.glb")));
        assertTrue(Files.isRegularFile(tmp.resolve("gltf-out").resolve("tri").resolve("build_scene.py")));
        assertTrue(Files.isRegularFile(tmp.resolve("gltf-out").resolve("tri").resolve("_kiln").resolve("report.json")));
    }
}
