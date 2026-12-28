package dev.kinema.kiln;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Manages the bundled MIT-licensed {@code ysm-utils.js} Blockbench plugin with independent updates.
 *
 * <p>Resolution order: user override directory first ({@code $KILN_HOME/plugins/ysm-utils} or
 * {@code %APPDATA%/kiln/plugins/ysm-utils} / {@code ~/.local/share/kiln/plugins/ysm-utils}),
 * falling back to the version bundled inside Kiln resources. Updating writes only to the user
 * override directory so Kiln itself never needs to be rebuilt or upgraded.
 */
public final class KilnPluginManager {
    public static final String REPO = "YesSteveModel/YSM-Utils-Plugins";
    public static final String REPO_URL = "https://github.com/" + REPO;
    public static final String LATEST_RELEASE_API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    public static final String RELEASE_BY_TAG_API = "https://api.github.com/repos/" + REPO + "/releases/tags/";
    private static final String BUNDLED_BASE = "/plugins/ysm-utils/";

    private KilnPluginManager() {}

    public static final class PluginInfo {
        public String name = "ysm-utils";
        public String tag;
        public String publishedAt;
        public String repository = REPO_URL;
        public String releaseUrl;
        public String downloadUrl;
        public String license = "MIT";
        public String copyright = "Copyright (c) 2020 tartaric_acid";
        public String file = "ysm-utils.js";
        public long size;
        public String sha256;
    }

    public static final class Status {
        public String name = "ysm-utils";
        public String activeSource; // "override" or "bundled"
        public String activeTag;
        public String activeSha256;
        public long activeSize;
        public String overrideDir;
        public PluginInfo bundled;
        public PluginInfo override;
        public String license = "MIT";
        public String copyright = "Copyright (c) 2020 tartaric_acid";
        public String repository = REPO_URL;
    }

    public static final class CheckResult {
        public String activeTag;
        public String activeSource;
        public String latestTag;
        public String latestPublishedAt;
        public String releaseUrl;
        public String downloadUrl;
        public long downloadSize;
        public boolean updateAvailable;
    }

    public static Path userOverrideDir() {
        String envHome = System.getenv("KILN_HOME");
        if (envHome != null && !envHome.isBlank()) {
            return Path.of(envHome, "plugins", "ysm-utils");
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String userHome = System.getProperty("user.home", ".");
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.isBlank()) {
                return Path.of(appData, "kiln", "plugins", "ysm-utils");
            }
            return Path.of(userHome, "AppData", "Roaming", "kiln", "plugins", "ysm-utils");
        }
        if (os.contains("mac")) {
            return Path.of(userHome, "Library", "Application Support", "kiln", "plugins", "ysm-utils");
        }
        String xdg = System.getenv("XDG_DATA_HOME");
        if (xdg != null && !xdg.isBlank()) {
            return Path.of(xdg, "kiln", "plugins", "ysm-utils");
        }
        return Path.of(userHome, ".local", "share", "kiln", "plugins", "ysm-utils");
    }

    public static Status status() throws IOException {
        Status st = new Status();
        st.overrideDir = userOverrideDir().toString();
        st.bundled = readBundledManifest();
        st.override = readOverrideManifest();
        if (st.override != null && Files.isRegularFile(userOverrideDir().resolve("ysm-utils.js"))) {
            st.activeSource = "override";
            st.activeTag = st.override.tag;
            st.activeSha256 = st.override.sha256;
            st.activeSize = st.override.size;
        } else if (st.bundled != null) {
            st.activeSource = "bundled";
            st.activeTag = st.bundled.tag;
            st.activeSha256 = st.bundled.sha256;
            st.activeSize = st.bundled.size;
        } else {
            st.activeSource = "missing";
        }
        return st;
    }

    public static byte[] readActiveScript() throws IOException {
        Path ov = userOverrideDir().resolve("ysm-utils.js");
        if (Files.isRegularFile(ov)) return Files.readAllBytes(ov);
        try (var in = KilnPluginManager.class.getResourceAsStream(BUNDLED_BASE + "ysm-utils.js")) {
            if (in == null) throw new FileNotFoundException("Bundled ysm-utils.js not found");
            return in.readAllBytes();
        }
    }

    public static byte[] readActiveLicense() throws IOException {
        Path ov = userOverrideDir().resolve("LICENSE");
        if (Files.isRegularFile(ov)) return Files.readAllBytes(ov);
        try (var in = KilnPluginManager.class.getResourceAsStream(BUNDLED_BASE + "LICENSE")) {
            if (in == null) throw new FileNotFoundException("Bundled MIT LICENSE for ysm-utils not found");
            return in.readAllBytes();
        }
    }

    public static Path exportActive(Path output) throws IOException {
        Path jsPath = output.toString().toLowerCase(Locale.ROOT).endsWith(".js")
                ? output : output.resolve("ysm-utils.js");
        if (jsPath.getParent() != null) Files.createDirectories(jsPath.getParent());
        Files.write(jsPath, readActiveScript());
        // Preserve MIT copyright & license notice alongside the exported script
        Path licensePath = jsPath.resolveSibling("ysm-utils-LICENSE.txt");
        Files.write(licensePath, readActiveLicense());
        return jsPath;
    }

    public static CheckResult checkLatest() throws IOException, InterruptedException {
        Status st = status();
        HttpClient client = httpClient();
        JsonObject rel = fetchJson(client, LATEST_RELEASE_API);
        CheckResult res = new CheckResult();
        res.activeTag = st.activeTag;
        res.activeSource = st.activeSource;
        res.latestTag = str(rel, "tag_name");
        res.latestPublishedAt = str(rel, "published_at");
        res.releaseUrl = str(rel, "html_url");
        JsonObject asset = findYsmUtilsAsset(rel);
        if (asset != null) {
            res.downloadUrl = str(asset, "browser_download_url");
            res.downloadSize = asset.has("size") ? asset.get("size").getAsLong() : 0L;
        }
        res.updateAvailable = res.latestTag != null && !res.latestTag.equals(res.activeTag);
        return res;
    }

    public static Status update(String tagOrNull) throws IOException, InterruptedException {
        HttpClient client = httpClient();
        String apiUrl = (tagOrNull == null || tagOrNull.isBlank() || "latest".equalsIgnoreCase(tagOrNull))
                ? LATEST_RELEASE_API
                : RELEASE_BY_TAG_API + tagOrNull.trim();
        JsonObject rel = fetchJson(client, apiUrl);
        JsonObject asset = findYsmUtilsAsset(rel);
        if (asset == null) {
            throw new IOException("Release " + str(rel, "tag_name") + " contains no ysm-utils.js asset");
        }
        String url = str(asset, "browser_download_url");
        byte[] jsBytes = downloadBytes(client, url);
        if (jsBytes.length < 1024) {
            throw new IOException("Downloaded ysm-utils.js looks unexpectedly small (" + jsBytes.length + " bytes)");
        }
        String sha = sha256(jsBytes);
        Path dir = userOverrideDir();
        Files.createDirectories(dir);

        Path tmp = dir.resolve("ysm-utils.js.tmp");
        Files.write(tmp, jsBytes);
        Files.move(tmp, dir.resolve("ysm-utils.js"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        Files.write(dir.resolve("LICENSE"), readActiveLicense());

        PluginInfo info = new PluginInfo();
        info.tag = str(rel, "tag_name");
        info.publishedAt = str(rel, "published_at");
        info.releaseUrl = str(rel, "html_url");
        info.downloadUrl = url;
        info.size = jsBytes.length;
        info.sha256 = sha;
        Files.writeString(dir.resolve("manifest.json"), KilnReport.GSON.toJson(info) + "\n", StandardCharsets.UTF_8);
        return status();
    }

    public static Status resetToBundled() throws IOException {
        Path dir = userOverrideDir();
        Files.deleteIfExists(dir.resolve("ysm-utils.js"));
        Files.deleteIfExists(dir.resolve("manifest.json"));
        Files.deleteIfExists(dir.resolve("LICENSE"));
        return status();
    }

    private static PluginInfo readBundledManifest() throws IOException {
        try (var in = KilnPluginManager.class.getResourceAsStream(BUNDLED_BASE + "manifest.json")) {
            if (in == null) return null;
            return KilnReport.GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), PluginInfo.class);
        }
    }

    private static PluginInfo readOverrideManifest() throws IOException {
        Path p = userOverrideDir().resolve("manifest.json");
        if (!Files.isRegularFile(p)) return null;
        return KilnReport.GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), PluginInfo.class);
    }

    private static HttpClient httpClient() {
        return HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    private static JsonObject fetchJson(HttpClient client, String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Kiln/" + KilnOptions.VERSION)
                .GET()
                .build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() != 200) {
            throw new IOException("GitHub API returned HTTP " + resp.statusCode() + " for " + url);
        }
        return JsonParser.parseString(resp.body()).getAsJsonObject();
    }

    private static byte[] downloadBytes(HttpClient client, String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "Kiln/" + KilnOptions.VERSION)
                .GET()
                .build();
        HttpResponse<byte[]> resp = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() != 200) {
            throw new IOException("Download failed with HTTP " + resp.statusCode() + " for " + url);
        }
        return resp.body();
    }

    private static JsonObject findYsmUtilsAsset(JsonObject release) {
        if (!release.has("assets") || !release.get("assets").isJsonArray()) return null;
        JsonArray assets = release.getAsJsonArray("assets");
        for (JsonElement el : assets) {
            if (!el.isJsonObject()) continue;
            JsonObject a = el.getAsJsonObject();
            String name = str(a, "name");
            if ("ysm-utils.js".equals(name)) return a;
        }
        return null;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
    }

    private static String sha256(byte[] data) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            throw new IOException("SHA-256 unavailable", e);
        }
    }
}
