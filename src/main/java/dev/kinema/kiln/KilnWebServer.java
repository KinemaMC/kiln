package dev.kinema.kiln;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/** Local WebUI server backed by the JDK HttpServer (zero extra web dependencies, loopback-only default). */
public final class KilnWebServer {
    private final String host;
    private final int port;
    private final Path tempRoot;
    private final Map<String, Path> downloads = new ConcurrentHashMap<>();
    private HttpServer server;

    public KilnWebServer(String host, int port) throws IOException {
        this.host = host;
        this.port = port;
        this.tempRoot = Files.createTempDirectory("kiln-web-");
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(host, port), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handleIndex);
        server.createContext("/api/ysm-utils-links", this::handleLinks);
        server.createContext("/api/ysm-utils/status", this::handlePluginStatus);
        server.createContext("/api/ysm-utils/check", this::handlePluginCheck);
        server.createContext("/api/ysm-utils/update", this::handlePluginUpdate);
        server.createContext("/api/ysm-utils/reset", this::handlePluginReset);
        server.createContext("/api/ysm-utils/download", this::handlePluginDownload);
        server.createContext("/api/info", this::handleInfo);
        server.createContext("/api/convert", this::handleConvert);
        server.createContext("/api/download/", this::handleDownload);
        server.start();
    }

    public void stop() {
        if (server != null) server.stop(0);
    }

    private void handleIndex(HttpExchange ex) throws IOException {
        if (!"GET".equals(ex.getRequestMethod())) { sendJson(ex, 405, "{\"error\":\"method not allowed\"}"); return; }
        try (var in = KilnWebServer.class.getResourceAsStream("/web/index.html")) {
            if (in == null) { sendText(ex, 404, "text/plain", "index.html missing"); return; }
            byte[] body = in.readAllBytes();
            ex.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
            ex.sendResponseHeaders(200, body.length);
            try (var out = ex.getResponseBody()) { out.write(body); }
        }
    }

    private void handleLinks(HttpExchange ex) throws IOException {
        sendJson(ex, 200, KilnReport.GSON.toJson(KilnOptions.officialYsmUtilsLinks()));
    }

    private void handlePluginStatus(HttpExchange ex) throws IOException {
        try {
            sendJson(ex, 200, KilnReport.GSON.toJson(KilnPluginManager.status()));
        } catch (Exception err) {
            sendJson(ex, 500, "{\"error\":" + KilnReport.GSON.toJson(String.valueOf(err.getMessage())) + "}");
        }
    }

    private void handlePluginCheck(HttpExchange ex) throws IOException {
        try {
            sendJson(ex, 200, KilnReport.GSON.toJson(KilnPluginManager.checkLatest()));
        } catch (Exception err) {
            sendJson(ex, 502, "{\"error\":" + KilnReport.GSON.toJson(String.valueOf(err.getMessage())) + "}");
        }
    }

    private void handlePluginUpdate(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { sendJson(ex, 405, "{\"error\":\"POST required\"}"); return; }
        String tag = queryParam(ex, "tag", "latest");
        try {
            sendJson(ex, 200, KilnReport.GSON.toJson(KilnPluginManager.update(tag)));
        } catch (Exception err) {
            sendJson(ex, 502, "{\"error\":" + KilnReport.GSON.toJson(String.valueOf(err.getMessage())) + "}");
        }
    }

    private void handlePluginReset(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { sendJson(ex, 405, "{\"error\":\"POST required\"}"); return; }
        try {
            sendJson(ex, 200, KilnReport.GSON.toJson(KilnPluginManager.resetToBundled()));
        } catch (Exception err) {
            sendJson(ex, 500, "{\"error\":" + KilnReport.GSON.toJson(String.valueOf(err.getMessage())) + "}");
        }
    }

    private void handlePluginDownload(HttpExchange ex) throws IOException {
        try {
            byte[] js = KilnPluginManager.readActiveScript();
            ex.getResponseHeaders().set("Content-Type", "application/javascript; charset=UTF-8");
            ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"ysm-utils.js\"");
            ex.sendResponseHeaders(200, js.length);
            try (var out = ex.getResponseBody()) { out.write(js); }
        } catch (Exception err) {
            sendJson(ex, 500, "{\"error\":" + KilnReport.GSON.toJson(String.valueOf(err.getMessage())) + "}");
        }
    }

    private void handleInfo(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { sendJson(ex, 405, "{\"error\":\"POST required\"}"); return; }
        String fileName = safeFileName(queryParam(ex, "name", "upload.bin"));
        Path tmp = saveBody(ex, fileName);
        try {
            KilnReport report = KilnService.inspect(tmp);
            report.inputFile = fileName;
            sendJson(ex, 200, report.toJson());
        } catch (Exception err) {
            sendJson(ex, 400, "{\"error\":" + KilnReport.GSON.toJson(String.valueOf(err.getMessage())) + "}");
        } finally {
            Files.deleteIfExists(tmp);
            Files.deleteIfExists(tmp.getParent());
        }
    }

    private void handleConvert(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { sendJson(ex, 405, "{\"error\":\"POST required\"}"); return; }
        String fileName = safeFileName(queryParam(ex, "name", "upload.bin"));
        String targetStr = queryParam(ex, "target", "ysm-zip");
        boolean noRestore = "true".equalsIgnoreCase(queryParam(ex, "noRestore", "false"));
        Path tmp = saveBody(ex, fileName);
        String id = UUID.randomUUID().toString();
        try {
            KilnOptions.Target target = KilnOptions.Target.parse(targetStr);
            if (target == KilnOptions.Target.YSM_DIR) target = KilnOptions.Target.YSM_ZIP;
            Path outDir = tempRoot.resolve(id);
            Files.createDirectories(outDir);
            KilnFormat fmt = KilnFormat.detect(tmp);
            KilnReport report;
            if (fmt == KilnFormat.BBMODEL) {
                report = KilnService.exportFromBbmodel(tmp, outDir, KilnOptions.Target.YSM_ZIP);
            } else {
                report = KilnService.unpack(tmp, outDir, target, noRestore);
            }
            report.inputFile = fileName;
            Path artifact = Path.of(report.outputPath);
            if (!Files.exists(artifact)) throw new IOException("No output produced");
            if (Files.isDirectory(artifact)) {
                Path zipped = outDir.resolve(artifact.getFileName().toString() + ".zip");
                Map<String, byte[]> entries = new LinkedHashMap<>();
                try (var walk = Files.walk(artifact)) {
                    for (Path p : walk.filter(Files::isRegularFile).sorted().toList()) {
                        entries.put(artifact.relativize(p).toString(), Files.readAllBytes(p));
                    }
                }
                KilnYsmWriter.writeZip(zipped, entries);
                artifact = zipped;
            }
            downloads.put(id, artifact);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("downloadUrl", "/api/download/" + id);
            payload.put("fileName", artifact.getFileName().toString());
            payload.put("report", report);
            sendJson(ex, 200, KilnReport.GSON.toJson(payload));
        } catch (Exception err) {
            sendJson(ex, 400, "{\"error\":" + KilnReport.GSON.toJson(String.valueOf(err.getMessage())) + "}");
        } finally {
            Files.deleteIfExists(tmp);
            Files.deleteIfExists(tmp.getParent());
        }
    }

    private void handleDownload(HttpExchange ex) throws IOException {
        String id = ex.getRequestURI().getPath().substring("/api/download/".length());
        Path file = downloads.get(id);
        if (file == null || !Files.isRegularFile(file)) {
            sendJson(ex, 404, "{\"error\":\"not found\"}");
            return;
        }
        String name = file.getFileName().toString();
        ex.getResponseHeaders().set("Content-Type", "application/octet-stream");
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + name.replace("\"", "") + "\"");
        long len = Files.size(file);
        ex.sendResponseHeaders(200, len);
        try (var out = ex.getResponseBody(); var in = Files.newInputStream(file)) {
            in.transferTo(out);
        }
    }

    private Path saveBody(HttpExchange ex, String fileName) throws IOException {
        Path dir = tempRoot.resolve("in-" + UUID.randomUUID());
        Files.createDirectories(dir);
        Path p = dir.resolve(fileName);
        try (var in = ex.getRequestBody(); var out = Files.newOutputStream(p)) {
            in.transferTo(out);
        }
        return p;
    }

    private static String safeFileName(String raw) {
        String base = Path.of(raw).getFileName().toString().replaceAll("[^\\p{L}\\p{N}._() -]", "_");
        return base.isBlank() ? "model.bin" : base;
    }

    private static String queryParam(HttpExchange ex, String key, String fallback) {
        String q = ex.getRequestURI().getRawQuery();
        if (q == null || q.isEmpty()) return fallback;
        for (String pair : q.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(key)) {
                return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            }
        }
        return fallback;
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        sendText(ex, status, "application/json; charset=UTF-8", json);
    }

    private static void sendText(HttpExchange ex, int status, String contentType, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, bytes.length);
        try (var out = ex.getResponseBody()) { out.write(bytes); }
    }
}
