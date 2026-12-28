package dev.kinema.kiln;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.spm.core.api.CancellationToken;
import dev.spm.core.api.DecodePolicy;
import dev.spm.core.api.ResourceBudget;
import dev.spm.core.format.mxc.AssetContainer;
import dev.spm.core.format.mxc.MxcSchema;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.*;

/**
 * Extracts auxiliary assets directly from MXC containers via {@link MxcSchema} so Kiln can export
 * sounds, language tables, PBR normal/specular maps, GUI images, author avatars, thumbnails, and
 * manifest metadata even before {@code MxcModelAdapter} binds them upstream.
 */
final class KilnMxcExtractor {
    private KilnMxcExtractor() {}

    record Result(
            List<String> extraTexPaths,
            List<String> soundPaths,
            int languages,
            int pbrMaps,
            int guiImages,
            int avatars,
            JsonObject metadata,
            List<String> notes
    ) {}

    static Result extract(AssetContainer container, DecodePolicy policy, ResourceBudget budget,
                          CancellationToken token, Map<String, byte[]> files) {
        List<String> extraTexPaths = new ArrayList<>();
        List<String> soundPaths = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        JsonObject meta = new JsonObject();
        int languages = 0, pbrMaps = 0, guiImages = 0, avatars = 0;

        MxcSchema.Manifest manifest;
        try (var payload = container.readLogical("manifest", policy, budget, token)) {
            manifest = MxcSchema.decodeManifest(payload.bytes(), policy, token);
        } catch (Exception ex) {
            notes.add("mxc-manifest-extra-failed: " + ex.getMessage());
            return new Result(extraTexPaths, soundPaths, 0, 0, 0, 0, meta, notes);
        }

        // 1. Sounds from commonAssets.sounds()
        if (manifest.commonAssets() != null) {
            for (MxcSchema.Sound snd : manifest.commonAssets().sounds()) {
                try {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    if (!snd.chunkIds().isEmpty()) {
                        for (Long cid : snd.chunkIds()) {
                            try (var p = container.readLogical("blob-" + cid, policy, budget, token)) {
                                bos.writeBytes(p.bytes());
                            }
                        }
                    } else if (snd.firstPage().length > 0) {
                        bos.writeBytes(snd.firstPage());
                    }
                    byte[] audio = bos.toByteArray();
                    if (audio.length == 0) continue;
                    String safeName = sanitize(snd.name());
                    String ext = audioExt(safeName, snd.encoding(), audio);
                    String rel = "sounds/" + safeName + ext;
                    files.put(rel, audio);
                    soundPaths.add(rel);
                } catch (Exception ex) {
                    notes.add("mxc-sound-skip(" + snd.name() + "): " + ex.getMessage());
                }
            }
        }

        // 2. PBR normal & specular maps across render targets + record non-player targets
        Set<Long> seenBlobs = new HashSet<>();
        JsonArray targetsSummary = new JsonArray();
        for (MxcSchema.RenderTarget rt : manifest.renderTargets()) {
            JsonObject to = new JsonObject();
            to.addProperty("target_id", rt.targetId());
            to.addProperty("kind", rt.kind());
            targetsSummary.add(to);
            for (var te : rt.textures().entrySet()) {
                MxcSchema.PbrTextureSet set = te.getValue();
                if (set == null) continue;
                String base = sanitize(rt.targetId() + "_" + te.getKey());
                if (putImage(container, policy, budget, token, set.normal(), seenBlobs,
                        "textures/" + base + "_normal", files, extraTexPaths)) pbrMaps++;
                if (putImage(container, policy, budget, token, set.specular(), seenBlobs,
                        "textures/" + base + "_specular", files, extraTexPaths)) pbrMaps++;
            }
        }
        if (targetsSummary.size() > 0) meta.add("render_targets", targetsSummary);

        // 3. Language tables, GUI foreground/background, author avatars, manifest metadata
        if (manifest.info() != null) {
            for (MxcSchema.LanguageFile lf : manifest.info().languageFiles()) {
                if (lf.locale() == null || lf.locale().isBlank()) continue;
                KilnYsmWriter.putUtf8(files, "lang/" + sanitize(lf.locale()) + ".json",
                        KilnReport.GSON.toJson(lf.entries()));
                languages++;
            }
            if (manifest.info().settings() != null) {
                var st = manifest.info().settings();
                if (putImage(container, policy, budget, token, st.guiForeground(), seenBlobs,
                        "gui/gui_foreground", files, null)) guiImages++;
                if (putImage(container, policy, budget, token, st.guiBackground(), seenBlobs,
                        "gui/gui_background", files, null)) guiImages++;
            }
            if (manifest.info().properties() != null) {
                var pr = manifest.info().properties();
                JsonObject po = new JsonObject();
                if (pr.modelId() != null) po.addProperty("model_id", pr.modelId());
                po.addProperty("free", pr.free());
                if (pr.originVer() != null) po.addProperty("origin_ver", pr.originVer());
                meta.add("properties", po);
            }
            if (manifest.info().metadata() != null) {
                var md = manifest.info().metadata();
                JsonObject mo = new JsonObject();
                if (md.name() != null) mo.addProperty("name", md.name());
                if (md.tips() != null) mo.addProperty("tips", md.tips());
                if (md.license() != null) {
                    JsonObject lo = new JsonObject();
                    if (md.license().type() != null) lo.addProperty("type", md.license().type());
                    if (md.license().desc() != null) lo.addProperty("desc", md.license().desc());
                    mo.add("license", lo);
                }
                JsonArray authors = new JsonArray();
                for (MxcSchema.Author a : md.authors()) {
                    JsonObject ao = new JsonObject();
                    if (a.name() != null) ao.addProperty("name", a.name());
                    if (a.role() != null) ao.addProperty("role", a.role());
                    if (a.comment() != null) ao.addProperty("comment", a.comment());
                    authors.add(ao);
                    if (putImage(container, policy, budget, token, a.avatar(), seenBlobs,
                            "avatars/" + sanitize(a.name() == null ? ("author_" + avatars) : a.name()),
                            files, null)) avatars++;
                }
                if (authors.size() > 0) mo.add("authors", authors);
                meta.add("metadata", mo);
            }
            if (manifest.info().export() != null) {
                JsonObject eo = new JsonObject();
                eo.addProperty("timestamp", manifest.info().export().timestamp());
                if (manifest.info().export().extra() != null) eo.addProperty("extra", manifest.info().export().extra());
                meta.add("export", eo);
            }
        }

        // 4. Container-level thumbnail chunks
        for (String chunk : List.of("thumb-button", "thumb-icon")) {
            if (!container.hasChunk(chunk)) continue;
            try (var p = container.readLogical(chunk, policy, budget, token)) {
                byte[] img = p.bytes();
                String ext = KilnJsonBridge.detectImageExt(img, null);
                files.put("gui/" + chunk + ext, img);
                guiImages++;
            } catch (Exception ex) {
                notes.add("mxc-chunk-skip(" + chunk + "): " + ex.getMessage());
            }
        }

        return new Result(extraTexPaths, soundPaths, languages, pbrMaps, guiImages, avatars, meta, notes);
    }

    private static boolean putImage(AssetContainer container, DecodePolicy policy, ResourceBudget budget,
                                    CancellationToken token, MxcSchema.Image img, Set<Long> seenBlobs,
                                    String relWithoutExt, Map<String, byte[]> files, List<String> trackPaths) {
        if (img == null || img.blobId() == 0 || !seenBlobs.add(img.blobId())) return false;
        try (var p = container.readLogical("blob-" + img.blobId(), policy, budget, token)) {
            byte[] data = p.bytes();
            String ext = KilnJsonBridge.detectImageExt(data, null);
            if (ext.equals(".png") && img.format() != null && !img.format().isBlank()) {
                String fmt = img.format().toLowerCase(Locale.ROOT);
                if (fmt.contains("webp")) ext = ".webp";
                else if (fmt.contains("jpg") || fmt.contains("jpeg")) ext = ".jpg";
                else if (fmt.contains("avif")) ext = ".avif";
            }
            String rel = relWithoutExt + ext;
            files.put(rel, data);
            if (trackPaths != null) trackPaths.add(rel);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String audioExt(String name, String encoding, byte[] data) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String e : new String[]{".ogg", ".wav", ".flac", ".mp3"}) {
            if (lower.endsWith(e)) return "";
        }
        String sniffed = KilnJsonBridge.detectAudioExt(name, data);
        if (encoding != null && !encoding.isBlank() && sniffed.equals(".ogg")) {
            String enc = encoding.toLowerCase(Locale.ROOT);
            if (enc.contains("wav")) return ".wav";
            if (enc.contains("flac")) return ".flac";
            if (enc.contains("mp3") || enc.contains("mpeg")) return ".mp3";
        }
        return sniffed;
    }

    private static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) return "item";
        String base = Path.of(raw.replace('\\', '/')).getFileName().toString();
        String s = base.replaceAll("[^\\p{L}\\p{N}._() -]", "_");
        return s.isBlank() ? "item" : s;
    }
}
