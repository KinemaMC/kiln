package dev.kinema.kiln;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Format detection and paradigm-based target recommendation. */
public enum KilnFormat {
    YSM_V1("ysm-v1", "ysm-zip", true),
    YSM_V2("ysm-v2", "ysm-zip", true),
    YSM_V3("ysm-v3", "bbmodel", true),
    MXC("mxc", "bbmodel", false),
    RAW_YSM_ZIP("raw-ysm-zip", "bbmodel", true),
    BBMODEL("bbmodel", "ysm-zip", true),
    BEDROCK_GEO("bedrock-geo", "bbmodel", true),
    CPM("cpm", "bbmodel", false),
    FIGURA("figura", "bbmodel", false),
    GLTF("gltf", "blender", false),
    UNKNOWN("unknown", "unknown", false);

    private final String id;
    private final String recommendedTarget;
    private final boolean bidirectionalYsm;

    KilnFormat(String id, String recommendedTarget, boolean bidirectionalYsm) {
        this.id = id;
        this.recommendedTarget = recommendedTarget;
        this.bidirectionalYsm = bidirectionalYsm;
    }

    public String id() { return id; }
    public String recommendedTarget() { return recommendedTarget; }
    public boolean isBidirectionalYsm() { return bidirectionalYsm; }

    public static KilnFormat detect(Path path) throws IOException {
        byte[] head = readHead(path, 64);
        String name = path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase(Locale.ROOT);
        return detect(name, head);
    }

    public static KilnFormat detect(String fileName, byte[] head) {
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (head.length >= 8
                && (head[0] & 0xFF) == 0xEF && (head[1] & 0xFF) == 0xBB && (head[2] & 0xFF) == 0xBF
                && head[3] == 'Y' && head[4] == 'S' && head[5] == 'G' && head[6] == 'P' && head[7] == '2') {
            return MXC;
        }
        if (head.length >= 5 && head[0] == 'Y' && head[1] == 'S' && head[2] == 'G' && head[3] == 'P' && head[4] == '2') {
            return MXC;
        }
        if (head.length >= 7
                && (head[0] & 0xFF) == 0xEF && (head[1] & 0xFF) == 0xBB && (head[2] & 0xFF) == 0xBF
                && head[3] == 'Y' && head[4] == 'S' && head[5] == 'G' && head[6] == 'P') {
            return YSM_V3;
        }
        if (head.length >= 8 && head[0] == 'Y' && head[1] == 'S' && head[2] == 'G' && head[3] == 'P') {
            int ver = ((head[4] & 0xFF) << 24) | ((head[5] & 0xFF) << 16) | ((head[6] & 0xFF) << 8) | (head[7] & 0xFF);
            if (ver == 1) return YSM_V1;
            if (ver == 2) return YSM_V2;
        }
        if (lower.endsWith(".mxc")) return MXC;
        if (lower.endsWith(".bbmodel")) return BBMODEL;
        if (lower.endsWith(".geo.json")) return BEDROCK_GEO;
        if (lower.endsWith(".cpmmodel") || lower.endsWith(".cpmproject") || lower.endsWith(".cpm")) return CPM;
        if (lower.endsWith(".figura") || lower.endsWith(".figura.zip") || lower.endsWith(".nbt")) return FIGURA;
        if (head.length >= 2 && (head[0] & 0xFF) == 0x1F && (head[1] & 0xFF) == 0x8B && lower.endsWith(".nbt")) return FIGURA;
        if (lower.endsWith(".glb") || lower.endsWith(".gltf")) return GLTF;
        if (head.length >= 4 && head[0] == 'g' && head[1] == 'l' && head[2] == 'T' && head[3] == 'F') return GLTF;
        if (head.length >= 2 && head[0] == 'P' && head[1] == 'K') {
            if (lower.endsWith(".zip")) return RAW_YSM_ZIP;
        }
        if (lower.endsWith(".ysm")) return YSM_V3;
        return UNKNOWN;
    }

    private static byte[] readHead(Path path, int maxBytes) throws IOException {
        try (var in = Files.newInputStream(path)) {
            return in.readNBytes(maxBytes);
        }
    }
}
