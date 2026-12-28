package dev.kinema.kiln;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Structured diagnostic report written to _kiln/report.json and stdout (--json). */
public final class KilnReport {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public String kilnVersion = KilnOptions.VERSION;
    public String inputFile;
    public String outputPath;
    public String format;
    public Integer outerVersion;
    public Integer innerVersion;
    public String target;
    public String recommendedTarget;
    public boolean lossless;
    public boolean restorePerformed;
    public long durationMs;
    public Map<String, Integer> assets = new LinkedHashMap<>();
    public List<VariantStats> variants = new ArrayList<>();
    public List<String> diagnostics = new ArrayList<>();
    public List<KilnOptions.PluginLink> officialYsmUtilsLinks = KilnOptions.officialYsmUtilsLinks();

    public static final class VariantStats {
        public String name;
        public int bones;
        public int quads;
        public int aabbCubes;
        public int obbCubes;
        public int flatRects;
        public int fallbackQuads;
        public double coveragePercent;
        public double maxErrorBlocks;
        public double maxUvRectErrorPx;
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public void writeTo(Path path) throws IOException {
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        Files.writeString(path, toJson() + "\n", StandardCharsets.UTF_8);
    }
}
