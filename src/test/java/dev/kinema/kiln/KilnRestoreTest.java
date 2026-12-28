package dev.kinema.kiln;

import dev.spm.core.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class KilnRestoreTest {
    @Test void restoresAxisAlignedAndRotatedBoxesWithSubMicroError() {
        var skel = new Skeleton(List.of("root"), new int[]{-1}, new float[]{0, 0, 0});
        var pose = BonePose.identity(1);
        float[] pos = new float[24 * 3];
        float[] nor = new float[24 * 3];
        float[] uv = new float[24 * 2];
        int[] boneIdx = new int[24];
        int[] idx = new int[36];
        List<ModelDocument.Face> faces = new ArrayList<>();

        // Unit cube [0..1] on all axes, rotated 30 deg around Y
        double ang = Math.toRadians(30.0);
        double c = Math.cos(ang), s = Math.sin(ang);
        double[][] localNormals = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
        double[][][] localQuads = {
                {{1,0,0},{1,1,0},{1,1,1},{1,0,1}},
                {{0,0,1},{0,1,1},{0,1,0},{0,0,0}},
                {{0,1,0},{0,1,1},{1,1,1},{1,1,0}},
                {{0,0,1},{0,0,0},{1,0,0},{1,0,1}},
                {{0,0,1},{1,0,1},{1,1,1},{0,1,1}},
                {{1,0,0},{0,0,0},{0,1,0},{1,1,0}}
        };
        for (int f = 0; f < 6; f++) {
            double[] n = localNormals[f];
            float rnx = (float) (n[0] * c + n[2] * s);
            float rny = (float) n[1];
            float rnz = (float) (-n[0] * s + n[2] * c);
            int fv = f * 4;
            for (int k = 0; k < 4; k++) {
                double[] p = localQuads[f][k];
                pos[(fv + k) * 3] = (float) (p[0] * c + p[2] * s);
                pos[(fv + k) * 3 + 1] = (float) p[1];
                pos[(fv + k) * 3 + 2] = (float) (-p[0] * s + p[2] * c);
                nor[(fv + k) * 3] = rnx;
                nor[(fv + k) * 3 + 1] = rny;
                nor[(fv + k) * 3 + 2] = rnz;
                uv[(fv + k) * 2] = (k == 1 || k == 2) ? 0.5f : 0f;
                uv[(fv + k) * 2 + 1] = (k >= 2) ? 0.5f : 0f;
                boneIdx[fv + k] = 0;
            }
            idx[f * 6] = fv; idx[f * 6 + 1] = fv + 1; idx[f * 6 + 2] = fv + 2;
            idx[f * 6 + 3] = fv; idx[f * 6 + 4] = fv + 2; idx[f * 6 + 5] = fv + 3;
            faces.add(new ModelDocument.Face(0, f, fv, "dir" + f, false));
        }
        var mesh = new ModelDocument.Mesh("m", new VertexBatch(pos, nor, boneIdx), uv, idx, faces,
                new ModelDocument.Bounds(-1, 0, -1, 2, 1, 2), 0);
        var doc = new ModelDocument("test", "ysm", skel, List.of(mesh), pose,
                List.of(new ModelDocument.Material("default", 64, 64, List.of())), List.of(),
                new ModelDocument.JsonObject(Map.of()));

        var restored = KilnRestore.restore("player/main", doc);
        assertEquals(1, restored.stats().obbCubes);
        assertEquals(0, restored.stats().fallbackQuads);
        assertEquals(100.0, restored.stats().coveragePercent, 1e-6);
        assertTrue(restored.stats().maxErrorBlocks <= 1e-5);
        assertEquals(0.0, restored.stats().maxUvRectErrorPx, 1e-5);

        String geo = KilnBedrockWriter.toGeoJson("geometry.test", restored, pose);
        assertTrue(geo.contains("\"format_version\": \"1.12.0\""));
        String bb = KilnBbmodelWriter.toBbmodelJson("test", restored, pose, "default.png", null);
        assertTrue(bb.contains("\"model_format\": \"bedrock\""));
    }

    @Test void detectsFormatsAndValidatesBundledMitPlugin() throws Exception {
        assertEquals(KilnFormat.YSM_V2, KilnFormat.detect("a.ysm", new byte[]{'Y', 'S', 'G', 'P', 0, 0, 0, 2}));
        assertEquals(KilnFormat.YSM_V3, KilnFormat.detect("a.ysm", new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'Y', 'S', 'G', 'P'}));
        assertEquals(KilnFormat.MXC, KilnFormat.detect("a.mxc", new byte[]{'Y', 'S', 'G', 'P', '2'}));
        assertEquals(KilnFormat.CPM, KilnFormat.detect("a.cpmmodel", new byte[0]));
        assertEquals(KilnFormat.GLTF, KilnFormat.detect("a.glb", new byte[]{'g', 'l', 'T', 'F'}));
        var st = KilnPluginManager.status();
        assertNotNull(st.bundled);
        assertEquals("MIT", st.bundled.license);
        assertEquals("v2.5.2", st.bundled.tag);
        byte[] js = KilnPluginManager.readActiveScript();
        assertEquals(st.bundled.size, js.length);
        String lic = new String(KilnPluginManager.readActiveLicense(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(lic.contains("MIT License") && lic.contains("tartaric_acid"));
    }
}
