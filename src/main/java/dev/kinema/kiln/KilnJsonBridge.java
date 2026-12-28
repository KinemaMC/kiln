package dev.kinema.kiln;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.spm.core.api.ModelDocument;
import dev.spm.core.format.ysm.YsmAssetBundle;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Bridges spm-core's immutable {@link ModelDocument.JsonValue} (including compact
 * {@link ModelDocument.JsonVector3} and {@link ModelDocument.JsonTimeline}) to Bedrock-compatible Gson JSON,
 * and provides media extension sniffing for exported YSM / Blockbench assets.
 */
public final class KilnJsonBridge {
    private KilnJsonBridge() {}

    public static JsonElement toGson(ModelDocument.JsonValue value) {
        if (value == null || value instanceof ModelDocument.JsonNull) {
            return JsonNull.INSTANCE;
        }
        if (value instanceof ModelDocument.JsonString s) {
            return new JsonPrimitive(s.value());
        }
        if (value instanceof ModelDocument.JsonBoolean b) {
            return new JsonPrimitive(b.value());
        }
        if (value instanceof ModelDocument.JsonNumber n) {
            return new JsonPrimitive(formatPlain(n.value(), 6));
        }
        if (value instanceof ModelDocument.JsonVector3 v) {
            JsonArray arr = new JsonArray();
            arr.add(formatPlain(v.x(), 6));
            arr.add(formatPlain(v.y(), 6));
            arr.add(formatPlain(v.z(), 6));
            return arr;
        }
        if (value instanceof ModelDocument.JsonArray a) {
            JsonArray arr = new JsonArray();
            for (ModelDocument.JsonValue item : a.values()) {
                arr.add(toGson(item));
            }
            return arr;
        }
        if (value instanceof ModelDocument.JsonObject o) {
            JsonObject obj = new JsonObject();
            for (int i = 0; i < o.size(); i++) {
                obj.add(o.key(i), toGson(o.value(i)));
            }
            return obj;
        }
        if (value instanceof ModelDocument.JsonTimeline tl) {
            return timelineToGson(tl);
        }
        return JsonNull.INSTANCE;
    }

    private static JsonObject timelineToGson(ModelDocument.JsonTimeline tl) {
        JsonObject out = new JsonObject();
        int spIdx = 0;
        int spCount = tl.sparseCount();
        for (int i = 0; i < tl.keyCount(); i++) {
            double seconds = (double) tl.tick(i) / 20.0;
            String key = formatTimestamp(seconds);
            JsonArray preArr = vec3(tl.pre(i, 0), tl.pre(i, 1), tl.pre(i, 2));
            if (spIdx < spCount && tl.sparseKey(spIdx) == i) {
                byte mode = tl.sparseMode(spIdx);
                float postX = tl.sparsePost(spIdx, 0);
                float postY = tl.sparsePost(spIdx, 1);
                float postZ = tl.sparsePost(spIdx, 2);
                boolean samePost = postX == tl.pre(i, 0) && postY == tl.pre(i, 1) && postZ == tl.pre(i, 2);
                spIdx++;
                if (mode == ModelDocument.JsonTimeline.LINEAR && samePost) {
                    out.add(key, preArr);
                } else {
                    JsonObject kf = new JsonObject();
                    kf.add("pre", preArr);
                    if (!samePost) {
                        kf.add("post", vec3(postX, postY, postZ));
                    }
                    if (mode == ModelDocument.JsonTimeline.STEP) {
                        kf.addProperty("lerp_mode", "step");
                    } else if (mode == ModelDocument.JsonTimeline.CATMULL_ROM) {
                        kf.addProperty("lerp_mode", "catmullrom");
                    }
                    out.add(key, kf);
                }
            } else {
                out.add(key, preArr);
            }
        }
        return out;
    }

    public record ExtractedScene(
            Map<String, JsonObject> animationFiles,
            Map<String, JsonObject> controllerFiles,
            JsonObject flatAnimations,
            int animationCount,
            int controllerCount,
            List<String> limitations
    ) {}

    /**
     * Extracts Bedrock-formatted animation sets and animation controller sets from a lowered
     * {@link ModelDocument}'s metadata. Prefers {@code historical_scene} per-set maps so colliding
     * clip names across source sets are never dropped; falls back to flat maps if absent.
     */
    public static ExtractedScene extractScene(ModelDocument doc) {
        Map<String, JsonObject> animFiles = new LinkedHashMap<>();
        Map<String, JsonObject> ctrlFiles = new LinkedHashMap<>();
        JsonObject flatAnims = new JsonObject();
        List<String> limitations = new ArrayList<>();
        int animCount = 0;
        int ctrlCount = 0;

        if (doc == null || doc.metadata() == null) {
            return new ExtractedScene(animFiles, ctrlFiles, flatAnims, 0, 0, limitations);
        }
        ModelDocument.JsonObject meta = doc.metadata();
        if (meta.get("animations") instanceof ModelDocument.JsonObject flat) {
            flatAnims = toGson(flat).getAsJsonObject();
        }

        if (meta.get("historical_scene") instanceof ModelDocument.JsonObject hs) {
            if (hs.get("limitations") instanceof ModelDocument.JsonArray lims) {
                for (var lv : lims.values()) {
                    if (lv instanceof ModelDocument.JsonString ls) limitations.add(ls.value());
                }
            }
            if (hs.get("animation_sets") instanceof ModelDocument.JsonObject sets) {
                for (int i = 0; i < sets.size(); i++) {
                    String setKey = sets.key(i);
                    if (sets.value(i) instanceof ModelDocument.JsonObject setObj
                            && setObj.get("animations") instanceof ModelDocument.JsonObject clips
                            && clips.size() > 0) {
                        JsonObject file = new JsonObject();
                        file.addProperty("format_version", "1.8.0");
                        JsonObject clipsGson = toGson(clips).getAsJsonObject();
                        file.add("animations", clipsGson);
                        animFiles.put(setKey, file);
                        animCount += clips.size();
                    }
                }
            }
            if (hs.get("controller_sets") instanceof ModelDocument.JsonObject sets) {
                for (int i = 0; i < sets.size(); i++) {
                    String setKey = sets.key(i);
                    if (sets.value(i) instanceof ModelDocument.JsonObject setObj
                            && setObj.get("animation_controllers") instanceof ModelDocument.JsonObject ctrls
                            && ctrls.size() > 0) {
                        JsonObject file = new JsonObject();
                        file.addProperty("format_version", "1.10.0");
                        file.add("animation_controllers", toGson(ctrls).getAsJsonObject());
                        ctrlFiles.put(setKey, file);
                        ctrlCount += ctrls.size();
                    }
                }
            }
        }

        if (animFiles.isEmpty() && flatAnims.size() > 0) {
            JsonObject file = new JsonObject();
            file.addProperty("format_version", "1.8.0");
            file.add("animations", flatAnims);
            animFiles.put("main", file);
            animCount = flatAnims.size();
        }
        if (ctrlFiles.isEmpty() && meta.get("animation_controllers") instanceof ModelDocument.JsonObject flatCtrl
                && flatCtrl.size() > 0) {
            JsonObject file = new JsonObject();
            file.addProperty("format_version", "1.10.0");
            file.add("animation_controllers", toGson(flatCtrl).getAsJsonObject());
            ctrlFiles.put("main", file);
            ctrlCount = flatCtrl.size();
        }
        return new ExtractedScene(animFiles, ctrlFiles, flatAnims, animCount, ctrlCount, limitations);
    }

    public static String detectImageExt(byte[] bytes, YsmAssetBundle.ImageEncoding enc) {
        if (bytes != null) {
            if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') return ".webp";
            if (bytes.length >= 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') return ".png";
            if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8) return ".jpg";
            if (bytes.length >= 12 && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p') {
                String brand = new String(bytes, 8, 4, java.nio.charset.StandardCharsets.US_ASCII);
                if (brand.startsWith("avif") || brand.startsWith("avis")) return ".avif";
            }
        }
        if (enc != null) {
            return switch (enc) {
                case PNG -> ".png";
                case JPG -> ".jpg";
                case WEBP -> ".webp";
                case AVIF -> ".avif";
                case RGBA -> ".rgba";
            };
        }
        return ".png";
    }

    public static String detectAudioExt(String originalName, byte[] bytes) {
        if (bytes != null) {
            if (bytes.length >= 4 && bytes[0] == 'O' && bytes[1] == 'g' && bytes[2] == 'g' && bytes[3] == 'S') return ".ogg";
            if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'A' && bytes[10] == 'V' && bytes[11] == 'E') return ".wav";
            if (bytes.length >= 4 && bytes[0] == 'f' && bytes[1] == 'L' && bytes[2] == 'a' && bytes[3] == 'C') return ".flac";
            if (bytes.length >= 3 && bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3') return ".mp3";
            if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && ((bytes[1] & 0xE0) == 0xE0)) return ".mp3";
        }
        String lower = originalName == null ? "" : originalName.toLowerCase(Locale.ROOT);
        for (String ext : new String[]{".ogg", ".wav", ".mp3", ".flac"}) {
            if (lower.endsWith(ext)) return "";
        }
        return ".ogg";
    }

    private static JsonArray vec3(float x, float y, float z) {
        JsonArray arr = new JsonArray();
        arr.add(formatPlain(x, 6));
        arr.add(formatPlain(y, 6));
        arr.add(formatPlain(z, 6));
        return arr;
    }

    private static String formatTimestamp(double seconds) {
        return formatPlain(seconds, 5).toPlainString();
    }

    static BigDecimal formatPlain(double v, int scale) {
        if (!Double.isFinite(v) || v == 0.0) return BigDecimal.ZERO;
        BigDecimal bd = BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros();
        if (bd.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO;
        return bd.scale() < 0 ? bd.setScale(0) : bd;
    }
}
