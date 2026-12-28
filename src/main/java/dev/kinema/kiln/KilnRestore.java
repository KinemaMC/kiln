package dev.kinema.kiln;

import dev.spm.core.api.ModelDocument;
import dev.spm.core.api.Skeleton;
import java.util.*;

/**
 * Restores editable cube/box geometry (AABB + OBB) and per-face UVs from baked quad meshes.
 *
 * <p>P0 measurements across 24,694 quads on real YSM v15/v26/v31 models showed 100.00% coverage
 * and worst-case error of 5.52e-6 block units when extracting oriented orthonormal bases (U, V, N)
 * instead of assuming axis-aligned boxes only.
 */
public final class KilnRestore {
    private static final double BLOCK_TO_PIXEL = 16.0;
    private static final double DEFAULT_EPS = 1e-4;

    private KilnRestore() {}

    public record FaceUv(String name, double[] uv, double[] uvSize, int rotation) {}

    public record RestoredCube(
            String name,
            int boneIndex,
            double[] fromPx,
            double[] toPx,
            double[] originPx,
            double[] rotationDeg,
            boolean orientedBox,
            boolean flatPlane,
            List<FaceUv> faces,
            double maxErrorBlocks
    ) {}

    public record RestoredModel(
            String variantName,
            Skeleton skeleton,
            int textureWidth,
            int textureHeight,
            List<RestoredCube> cubes,
            KilnReport.VariantStats stats,
            List<String> diagnostics
    ) {}

    public static RestoredModel restore(String variantName, ModelDocument doc) {
        Skeleton skel = doc.skeleton();
        int texW = 64, texH = 64;
        if (!doc.materials().isEmpty()) {
            texW = doc.materials().get(0).textureWidth();
            texH = doc.materials().get(0).textureHeight();
        }
        List<RestoredCube> cubes = new ArrayList<>();
        List<String> diags = new ArrayList<>();
        KilnReport.VariantStats stats = new KilnReport.VariantStats();
        stats.name = variantName;
        stats.bones = skel.boneCount();

        int cubeSeq = 0;
        for (ModelDocument.Mesh mesh : doc.meshes()) {
            var mat = doc.materials().get(mesh.materialIndex());
            float tw = mat.textureWidth();
            float th = mat.textureHeight();
            float[] pos = mesh.vertices().positions();
            float[] nor = mesh.vertices().normals();
            float[] uv = mesh.uvs();
            List<ModelDocument.Face> allFaces = mesh.faces();
            stats.quads += allFaces.size();

            // Measure UV axis-alignment error across all quads
            for (var f : allFaces) {
                int fv = f.firstVertex();
                double umin = Double.POSITIVE_INFINITY, umax = Double.NEGATIVE_INFINITY;
                double vmin = Double.POSITIVE_INFINITY, vmax = Double.NEGATIVE_INFINITY;
                for (int k = 0; k < 4; k++) {
                    double u = uv[(fv + k) * 2] * tw;
                    double v = uv[(fv + k) * 2 + 1] * th;
                    umin = Math.min(umin, u); umax = Math.max(umax, u);
                    vmin = Math.min(vmin, v); vmax = Math.max(vmax, v);
                }
                for (int k = 0; k < 4; k++) {
                    double u = uv[(fv + k) * 2] * tw;
                    double v = uv[(fv + k) * 2 + 1] * th;
                    double eu = Math.min(Math.abs(u - umin), Math.abs(u - umax));
                    double ev = Math.min(Math.abs(v - vmin), Math.abs(v - vmax));
                    stats.maxUvRectErrorPx = Math.max(stats.maxUvRectErrorPx, Math.max(eu, ev));
                }
            }

            Map<Integer, List<ModelDocument.Face>> byBone = new LinkedHashMap<>();
            for (var f : allFaces) byBone.computeIfAbsent(f.boneIndex(), k -> new ArrayList<>()).add(f);

            for (var entry : byBone.entrySet()) {
                int boneIdx = entry.getKey();
                String boneName = skel.names().get(boneIdx);
                List<ModelDocument.Face> bf = entry.getValue();
                int i = 0;
                while (i < bf.size()) {
                    if (i + 6 <= bf.size()) {
                        RestoredCube box = tryFitBox(boneName + "_c" + cubeSeq, boneIdx, pos, nor, uv, tw, th, bf, i);
                        if (box != null && box.maxErrorBlocks() <= DEFAULT_EPS) {
                            cubes.add(box);
                            cubeSeq++;
                            if (box.orientedBox()) stats.obbCubes++;
                            else stats.aabbCubes++;
                            stats.maxErrorBlocks = Math.max(stats.maxErrorBlocks, box.maxErrorBlocks());
                            i += 6;
                            continue;
                        }
                    }
                    RestoredCube plane = fitQuadFallback(boneName + "_q" + cubeSeq, boneIdx, pos, nor, uv, tw, th, bf.get(i));
                    cubes.add(plane);
                    cubeSeq++;
                    if (plane.flatPlane()) {
                        stats.flatRects++;
                    } else {
                        stats.fallbackQuads++;
                        diags.add("quad-fallback: bone=" + boneName + " cube=" + cubeSeq);
                    }
                    stats.maxErrorBlocks = Math.max(stats.maxErrorBlocks, plane.maxErrorBlocks());
                    i++;
                }
            }
        }

        int covered = (stats.aabbCubes + stats.obbCubes) * 6 + stats.flatRects;
        stats.coveragePercent = stats.quads == 0 ? 100.0 : (covered * 100.0 / stats.quads);
        return new RestoredModel(variantName, skel, texW, texH, cubes, stats, diags);
    }

    public record CollapsedResult(RestoredModel model, dev.spm.core.api.BonePose bindPose, int collapsedBones) {}

    /**
     * Collapses leaf cube-helper bones synthesized by {@code BbmodelJsonImporter} back onto their
     * parent group bones, moving each helper bone's pivot and bind-pose rotation onto the cube
     * itself. Eliminates redundant 1-bone-per-cube inflation on {@code .bbmodel -> ysm-zip} export.
     */
    public static CollapsedResult collapseCubeHelperBones(RestoredModel restored,
                                                          dev.spm.core.api.BonePose bindPose,
                                                          Set<String> cubeUuids,
                                                          Set<String> cubeNames) {
        Skeleton skel = restored.skeleton();
        int n = skel.boneCount();
        boolean[] hasChild = new boolean[n];
        for (int b = 0; b < n; b++) {
            int p = skel.parent(b);
            if (p >= 0 && p < n) hasChild[p] = true;
        }
        Map<Integer, List<RestoredCube>> cubesByBone = new HashMap<>();
        for (RestoredCube c : restored.cubes()) {
            cubesByBone.computeIfAbsent(c.boneIndex(), k -> new ArrayList<>()).add(c);
        }

        boolean[] collapse = new boolean[n];
        int collapsed = 0;
        for (int b = 0; b < n; b++) {
            int p = skel.parent(b);
            if (p < 0 || hasChild[b]) continue;
            List<RestoredCube> bc = cubesByBone.get(b);
            if (bc == null || bc.isEmpty()) continue;
            String name = skel.names().get(b);
            boolean matches;
            int at = name.lastIndexOf('@');
            if (at >= 0) {
                matches = cubeUuids.contains(name.substring(at + 1));
            } else {
                matches = cubeNames.contains(name);
            }
            if (matches) {
                collapse[b] = true;
                collapsed++;
            }
        }
        if (collapsed == 0) {
            return new CollapsedResult(restored, bindPose, 0);
        }

        int[] remap = new int[n];
        Arrays.fill(remap, -1);
        List<String> newNames = new ArrayList<>(n - collapsed);
        for (int b = 0; b < n; b++) {
            if (collapse[b]) continue;
            remap[b] = newNames.size();
            newNames.add(skel.names().get(b));
        }
        int m = newNames.size();
        int[] newParents = new int[m];
        float[] newPivots = new float[m * 3];
        float[] newRot = new float[m * 3];
        float[] newPos = new float[m * 3];
        float[] newScale = new float[m * 3];
        boolean[] newOwnHidden = new boolean[m];
        boolean[] newChildrenHidden = new boolean[m];
        int[] newGlow = new int[m];
        Arrays.fill(newScale, 1f);
        Arrays.fill(newGlow, 255);

        boolean[] srcOwnHidden = bindPose == null ? null : bindPose.ownHidden();
        boolean[] srcChildrenHidden = bindPose == null ? null : bindPose.childrenHidden();
        for (int b = 0; b < n; b++) {
            if (collapse[b]) continue;
            int nb = remap[b];
            int p = skel.parent(b);
            newParents[nb] = p < 0 ? -1 : remap[p];
            for (int a = 0; a < 3; a++) {
                newPivots[nb * 3 + a] = skel.pivot(b, a);
                if (bindPose != null) {
                    newRot[nb * 3 + a] = bindPose.rotationAt(b, a);
                    newPos[nb * 3 + a] = bindPose.translationAt(b, a);
                    newScale[nb * 3 + a] = bindPose.scaleAt(b, a);
                }
            }
            if (bindPose != null) {
                newOwnHidden[nb] = srcOwnHidden[b];
                newChildrenHidden[nb] = srcChildrenHidden[b];
                newGlow[nb] = bindPose.glowAt(b);
            }
        }

        Skeleton newSkel = new Skeleton(newNames, newParents, newPivots);
        dev.spm.core.api.BonePose newPose = new dev.spm.core.api.BonePose(
                newRot, newPos, newScale, newOwnHidden, newChildrenHidden, newGlow);

        List<RestoredCube> newCubes = new ArrayList<>(restored.cubes().size());
        for (RestoredCube c : restored.cubes()) {
            int b = c.boneIndex();
            if (!collapse[b]) {
                newCubes.add(new RestoredCube(c.name(), remap[b], c.fromPx(), c.toPx(),
                        c.originPx(), c.rotationDeg(), c.orientedBox(), c.flatPlane(), c.faces(), c.maxErrorBlocks()));
                continue;
            }
            int targetBone = remap[skel.parent(b)];
            double rx = bindPose == null ? 0 : Math.toDegrees(bindPose.rotationAt(b, 0));
            double ry = bindPose == null ? 0 : Math.toDegrees(bindPose.rotationAt(b, 1));
            double rz = bindPose == null ? 0 : Math.toDegrees(bindPose.rotationAt(b, 2));
            boolean boneRotated = Math.abs(rx) > 1e-6 || Math.abs(ry) > 1e-6 || Math.abs(rz) > 1e-6;
            if (boneRotated && !c.orientedBox()) {
                double[] pivotPx = {
                        skel.pivot(b, 0) * BLOCK_TO_PIXEL,
                        skel.pivot(b, 1) * BLOCK_TO_PIXEL,
                        skel.pivot(b, 2) * BLOCK_TO_PIXEL
                };
                newCubes.add(new RestoredCube(c.name(), targetBone, c.fromPx(), c.toPx(),
                        pivotPx, new double[]{rx, ry, rz}, true, c.flatPlane(), c.faces(), c.maxErrorBlocks()));
            } else {
                newCubes.add(new RestoredCube(c.name(), targetBone, c.fromPx(), c.toPx(),
                        c.originPx(), c.rotationDeg(), c.orientedBox(), c.flatPlane(), c.faces(), c.maxErrorBlocks()));
            }
        }

        KilnReport.VariantStats newStats = new KilnReport.VariantStats();
        newStats.name = restored.stats().name;
        newStats.bones = m;
        newStats.quads = restored.stats().quads;
        for (RestoredCube c : newCubes) {
            if (c.flatPlane()) newStats.flatRects++;
            else if (c.orientedBox()) newStats.obbCubes++;
            else if (c.faces().size() == 6) newStats.aabbCubes++;
            else newStats.fallbackQuads++;
        }
        newStats.coveragePercent = restored.stats().coveragePercent;
        newStats.maxErrorBlocks = restored.stats().maxErrorBlocks;
        newStats.maxUvRectErrorPx = restored.stats().maxUvRectErrorPx;

        RestoredModel collapsedModel = new RestoredModel(
                restored.variantName(), newSkel, restored.textureWidth(), restored.textureHeight(),
                newCubes, newStats, restored.diagnostics());
        return new CollapsedResult(collapsedModel, newPose, collapsed);
    }

    private static RestoredCube tryFitBox(String name, int boneIdx, float[] pos, float[] nor, float[] uv,
                                          float tw, float th, List<ModelDocument.Face> bf, int start) {
        double[] N = null, U = null, V = null;
        for (int q = 0; q < 6; q++) {
            int fv = bf.get(start + q).firstVertex();
            double nx = nor[fv * 3], ny = nor[fv * 3 + 1], nz = nor[fv * 3 + 2];
            double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nl < 0.5) continue;
            double[] nCand = new double[]{nx / nl, ny / nl, nz / nl};
            double ex = pos[(fv + 1) * 3] - pos[fv * 3];
            double ey = pos[(fv + 1) * 3 + 1] - pos[fv * 3 + 1];
            double ez = pos[(fv + 1) * 3 + 2] - pos[fv * 3 + 2];
            double d = ex * nCand[0] + ey * nCand[1] + ez * nCand[2];
            ex -= d * nCand[0]; ey -= d * nCand[1]; ez -= d * nCand[2];
            double el = Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (el < 1e-6) continue;
            N = nCand;
            U = new double[]{ex / el, ey / el, ez / el};
            V = cross(N, U);
            break;
        }
        if (N == null || U == null || V == null) return null;

        // Snap frame to world axes when already axis-aligned so Euler rotation stays exactly (0,0,0)
        boolean aligned = isAxis(U, 1e-3) && isAxis(V, 1e-3) && isAxis(N, 1e-3);
        if (aligned) {
            U = new double[]{1, 0, 0};
            V = new double[]{0, 1, 0};
            N = new double[]{0, 0, 1};
        }

        int seenMask = 0;
        double minU = Double.POSITIVE_INFINITY, maxU = Double.NEGATIVE_INFINITY;
        double minV = Double.POSITIVE_INFINITY, maxV = Double.NEGATIVE_INFINITY;
        double minN = Double.POSITIVE_INFINITY, maxN = Double.NEGATIVE_INFINITY;
        int[] faceDirs = new int[6];

        for (int q = 0; q < 6; q++) {
            int fv = bf.get(start + q).firstVertex();
            double nx = nor[fv * 3], ny = nor[fv * 3 + 1], nz = nor[fv * 3 + 2];
            double du = dot(nx, ny, nz, U);
            double dv = dot(nx, ny, nz, V);
            double dn = dot(nx, ny, nz, N);
            int dir = dir6(du, dv, dn, 1e-2);
            if (dir < 0) return null;
            seenMask |= (1 << dir);
            faceDirs[q] = dir;
            for (int k = 0; k < 4; k++) {
                double x = pos[(fv + k) * 3], y = pos[(fv + k) * 3 + 1], z = pos[(fv + k) * 3 + 2];
                double pu = dot(x, y, z, U), pv = dot(x, y, z, V), pn = dot(x, y, z, N);
                minU = Math.min(minU, pu); maxU = Math.max(maxU, pu);
                minV = Math.min(minV, pv); maxV = Math.max(maxV, pv);
                minN = Math.min(minN, pn); maxN = Math.max(maxN, pn);
            }
        }
        if (seenMask != 0b111111) return null;

        double maxErr = 0.0;
        for (int q = 0; q < 6; q++) {
            int fv = bf.get(start + q).firstVertex();
            for (int k = 0; k < 4; k++) {
                double x = pos[(fv + k) * 3], y = pos[(fv + k) * 3 + 1], z = pos[(fv + k) * 3 + 2];
                double pu = dot(x, y, z, U), pv = dot(x, y, z, V), pn = dot(x, y, z, N);
                double eu = Math.min(Math.abs(pu - minU), Math.abs(pu - maxU));
                double ev = Math.min(Math.abs(pv - minV), Math.abs(pv - maxV));
                double en = Math.min(Math.abs(pn - minN), Math.abs(pn - maxN));
                maxErr = Math.max(maxErr, Math.max(eu, Math.max(ev, en)));
            }
        }

        double cu = (minU + maxU) * 0.5, cv = (minV + maxV) * 0.5, cn = (minN + maxN) * 0.5;
        double hu = (maxU - minU) * 0.5, hv = (maxV - minV) * 0.5, hn = (maxN - minN) * 0.5;
        double[] centerPx = new double[]{
                (cu * U[0] + cv * V[0] + cn * N[0]) * BLOCK_TO_PIXEL,
                (cu * U[1] + cv * V[1] + cn * N[1]) * BLOCK_TO_PIXEL,
                (cu * U[2] + cv * V[2] + cn * N[2]) * BLOCK_TO_PIXEL
        };
        double[] fromPx = new double[]{
                centerPx[0] - hu * BLOCK_TO_PIXEL,
                centerPx[1] - hv * BLOCK_TO_PIXEL,
                centerPx[2] - hn * BLOCK_TO_PIXEL
        };
        double[] toPx = new double[]{
                centerPx[0] + hu * BLOCK_TO_PIXEL,
                centerPx[1] + hv * BLOCK_TO_PIXEL,
                centerPx[2] + hn * BLOCK_TO_PIXEL
        };
        double[] rotDeg = aligned ? new double[]{0, 0, 0} : basisToEulerDeg(U, V, N);

        List<FaceUv> faceUvs = new ArrayList<>(6);
        for (int q = 0; q < 6; q++) {
            int fv = bf.get(start + q).firstVertex();
            faceUvs.add(extractFaceUv(dirName(faceDirs[q]), uv, fv, tw, th));
        }

        return new RestoredCube(name, boneIdx, fromPx, toPx, centerPx, rotDeg, !aligned, false, faceUvs, maxErr);
    }

    private static RestoredCube fitQuadFallback(String name, int boneIdx, float[] pos, float[] nor, float[] uv,
                                                float tw, float th, ModelDocument.Face face) {
        int fv = face.firstVertex();
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (int k = 0; k < 4; k++) {
            double x = pos[(fv + k) * 3], y = pos[(fv + k) * 3 + 1], z = pos[(fv + k) * 3 + 2];
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
        }
        double nx = nor[fv * 3], ny = nor[fv * 3 + 1], nz = nor[fv * 3 + 2];
        double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
        boolean coplanar = false;
        double err = 0.0;
        if (nl >= 0.5) {
            nx /= nl; ny /= nl; nz /= nl;
            double d0 = pos[fv * 3] * nx + pos[fv * 3 + 1] * ny + pos[fv * 3 + 2] * nz;
            for (int k = 1; k < 4; k++) {
                double dk = pos[(fv + k) * 3] * nx + pos[(fv + k) * 3 + 1] * ny + pos[(fv + k) * 3 + 2] * nz;
                err = Math.max(err, Math.abs(dk - d0));
            }
            coplanar = err <= DEFAULT_EPS;
        }
        double[] fromPx = {minX * BLOCK_TO_PIXEL, minY * BLOCK_TO_PIXEL, minZ * BLOCK_TO_PIXEL};
        double[] toPx = {maxX * BLOCK_TO_PIXEL, maxY * BLOCK_TO_PIXEL, maxZ * BLOCK_TO_PIXEL};
        double[] centerPx = {(fromPx[0] + toPx[0]) * 0.5, (fromPx[1] + toPx[1]) * 0.5, (fromPx[2] + toPx[2]) * 0.5};
        FaceUv fuv = extractFaceUv("south", uv, fv, tw, th);
        return new RestoredCube(name, boneIdx, fromPx, toPx, centerPx, new double[]{0, 0, 0}, false, coplanar, List.of(fuv), err);
    }

    private static FaceUv extractFaceUv(String faceName, float[] uv, int fv, float tw, float th) {
        double umin = Double.POSITIVE_INFINITY, umax = Double.NEGATIVE_INFINITY;
        double vmin = Double.POSITIVE_INFINITY, vmax = Double.NEGATIVE_INFINITY;
        for (int k = 0; k < 4; k++) {
            double u = uv[(fv + k) * 2] * tw;
            double v = uv[(fv + k) * 2 + 1] * th;
            umin = Math.min(umin, u); umax = Math.max(umax, u);
            vmin = Math.min(vmin, v); vmax = Math.max(vmax, v);
        }
        return new FaceUv(faceName, new double[]{umin, vmin}, new double[]{umax - umin, vmax - vmin}, 0);
    }

    /** Extracts XYZ Euler angles (degrees) from orthonormal columns (U, V, N). */
    static double[] basisToEulerDeg(double[] u, double[] v, double[] n) {
        double m00 = u[0], m01 = v[0], m02 = n[0];
        double m10 = u[1], m11 = v[1], m12 = n[1];
        double m20 = u[2], m21 = v[2], m22 = n[2];
        double sy = Math.max(-1.0, Math.min(1.0, m02));
        double y = Math.asin(sy);
        double x, z;
        if (Math.abs(sy) < 0.999999) {
            x = Math.atan2(-m12, m22);
            z = Math.atan2(-m01, m00);
        } else {
            x = Math.atan2(m21, m11);
            z = 0.0;
        }
        return new double[]{Math.toDegrees(x), Math.toDegrees(y), Math.toDegrees(z)};
    }

    private static double dot(double x, double y, double z, double[] a) { return x * a[0] + y * a[1] + z * a[2]; }
    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }
    private static boolean isAxis(double[] v, double eps) {
        int ones = 0, zeros = 0;
        for (double c : v) {
            double a = Math.abs(c);
            if (Math.abs(a - 1.0) <= eps) ones++;
            else if (a <= eps) zeros++;
        }
        return ones == 1 && zeros == 2;
    }
    private static int dir6(double u, double v, double n, double eps) {
        if (Math.abs(u - 1) <= eps && Math.abs(v) <= eps && Math.abs(n) <= eps) return 0; // east (+X)
        if (Math.abs(u + 1) <= eps && Math.abs(v) <= eps && Math.abs(n) <= eps) return 1; // west (-X)
        if (Math.abs(v - 1) <= eps && Math.abs(u) <= eps && Math.abs(n) <= eps) return 2; // up (+Y)
        if (Math.abs(v + 1) <= eps && Math.abs(u) <= eps && Math.abs(n) <= eps) return 3; // down (-Y)
        if (Math.abs(n - 1) <= eps && Math.abs(u) <= eps && Math.abs(v) <= eps) return 4; // south (+Z)
        if (Math.abs(n + 1) <= eps && Math.abs(u) <= eps && Math.abs(v) <= eps) return 5; // north (-Z)
        return -1;
    }
    private static String dirName(int dir) {
        return switch (dir) {
            case 0 -> "east";
            case 1 -> "west";
            case 2 -> "up";
            case 3 -> "down";
            case 4 -> "south";
            default -> "north";
        };
    }
}
