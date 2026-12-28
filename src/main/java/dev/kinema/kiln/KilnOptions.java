package dev.kinema.kiln;

import java.util.List;
import java.util.Locale;

/** Shared constants, output targets, and official ysm-utils metadata (MIT bundled + independently updatable). */
public final class KilnOptions {
    public static final String VERSION = "0.1.0";
    public static final String YSM_UTILS_REPO = "https://github.com/YesSteveModel/YSM-Utils-Plugins";

    private KilnOptions() {}

    public enum Target {
        YSM_ZIP("ysm-zip"),
        YSM_DIR("ysm-dir"),
        BBMODEL("bbmodel"),
        BEDROCK("bedrock"),
        BLENDER("blender");

        private final String id;
        Target(String id) { this.id = id; }
        public String id() { return id; }

        public static Target parse(String raw) {
            if (raw == null || raw.isBlank()) return YSM_ZIP;
            String norm = raw.trim().toLowerCase(Locale.ROOT);
            for (Target t : values()) {
                if (t.id.equals(norm)) return t;
            }
            throw new IllegalArgumentException("Unsupported target: " + raw + " (expected ysm-zip, ysm-dir, bbmodel, bedrock, blender)");
        }
    }

    /** Official upstream reference links for the MIT-licensed Blockbench YSM plugin. */
    public record PluginLink(String targetYsmVersion, String blockbenchSupport, String url, String note) {}

    public static List<PluginLink> officialYsmUtilsLinks() {
        return List.of(
                new PluginLink("YSM 2.5.2+", "Blockbench 4.x / 5.x",
                        YSM_UTILS_REPO + "/releases",
                        "Bundled by Kiln (MIT, Copyright (c) 2020 tartaric_acid) and independently updatable via `kiln plugin update`."),
                new PluginLink("YSM 2.2.1 – 2.5.1", "Blockbench 4.x / 5.x",
                        YSM_UTILS_REPO + "/releases/tag/v2.5.1",
                        "Pin a specific version separately with `kiln plugin update --tag v2.5.1` without updating Kiln."),
                new PluginLink("YSM <= 1.2.0 (Legacy)", "Blockbench 4.x",
                        YSM_UTILS_REPO,
                        "Legacy builds remain available upstream on GitHub.")
        );
    }
}
