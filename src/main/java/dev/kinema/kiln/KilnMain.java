package dev.kinema.kiln;

import java.awt.Desktop;
import java.net.URI;
import java.nio.file.*;
import java.util.*;

/**
 * Native CLI entrypoint designed for agents, scripts, and CI.
 *
 * <p>Machine-readable output goes to stdout when {@code --json} is passed; diagnostics go to stderr.
 * Exit codes: 0 = success, 1 = runtime error, 2 = invalid usage.
 */
public final class KilnMain {
    private KilnMain() {}

    public static void main(String[] args) {
        int code = run(args);
        if (code != 0) System.exit(code);
    }

    public static int run(String[] args) {
        if (args.length == 0 || hasFlag(args, "--help", "-h")) {
            printHelp();
            return args.length == 0 ? 2 : 0;
        }
        if (hasFlag(args, "--version", "-V")) {
            if (hasFlag(args, "--json")) {
                System.out.println("{\"name\":\"kiln\",\"version\":\"" + KilnOptions.VERSION + "\"}");
            } else {
                System.out.println("kiln " + KilnOptions.VERSION);
            }
            return 0;
        }

        String cmd = args[0].toLowerCase(Locale.ROOT);
        boolean json = hasFlag(args, "--json");
        try {
            switch (cmd) {
                case "info" -> {
                    Path input = requirePath(args, "-i", "--input");
                    KilnReport report = KilnService.inspect(input);
                    if (json) System.out.println(report.toJson());
                    else printInfoSummary(report);
                    return 0;
                }
                case "list" -> {
                    Path dir = requirePath(args, "-i", "--input");
                    boolean recursive = !hasFlag(args, "--no-recursive");
                    List<KilnReport> list = KilnService.list(dir, recursive);
                    if (json) {
                        System.out.println(KilnReport.GSON.toJson(list));
                    } else {
                        for (KilnReport r : list) {
                            System.out.printf("%-14s -> %-10s  %s%n", r.format, r.recommendedTarget, r.inputFile);
                        }
                    }
                    return 0;
                }
                case "unpack" -> {
                    Path input = requirePath(args, "-i", "--input");
                    Path output = requirePath(args, "-o", "--output");
                    KilnOptions.Target target = KilnOptions.Target.parse(opt(args, "--to", "ysm-zip"));
                    boolean noRestore = hasFlag(args, "--no-restore");
                    if (Files.isDirectory(input)) {
                        int threads = Integer.parseInt(opt(args, "-j", opt(args, "--jobs", "0")));
                        var batch = KilnService.unpackBatch(input, output, target, noRestore, threads);
                        if (json) System.out.println(batch.toJson());
                        else printBatchSummary(batch);
                        return batch.failed == 0 ? 0 : 1;
                    }
                    KilnReport report = KilnService.unpack(input, output, target, noRestore);
                    if (json) System.out.println(report.toJson());
                    else printUnpackSummary(report);
                    return 0;
                }
                case "export" -> {
                    Path input = requirePath(args, "-i", "--input");
                    Path output = requirePath(args, "-o", "--output");
                    KilnOptions.Target target = KilnOptions.Target.parse(opt(args, "--to", "ysm-zip"));
                    if (target != KilnOptions.Target.YSM_ZIP && target != KilnOptions.Target.YSM_DIR) {
                        throw new IllegalArgumentException("export only supports --to ysm-zip or ysm-dir");
                    }
                    KilnReport report = KilnService.exportFromBbmodel(input, output, target);
                    if (json) System.out.println(report.toJson());
                    else printUnpackSummary(report);
                    return 0;
                }
                case "plugin" -> {
                    if (args.length < 2) {
                        throw new IllegalArgumentException("Expected subcommand: plugin status|check|update|export|reset");
                    }
                    String sub = args[1].toLowerCase(Locale.ROOT);
                    switch (sub) {
                        case "status" -> {
                            var st = KilnPluginManager.status();
                            if (json) System.out.println(KilnReport.GSON.toJson(st));
                            else System.out.printf("ysm-utils active=%s source=%s bundled=%s override=%s dir=%s%n",
                                    st.activeTag, st.activeSource,
                                    st.bundled == null ? "none" : st.bundled.tag,
                                    st.override == null ? "none" : st.override.tag,
                                    st.overrideDir);
                        }
                        case "check" -> {
                            var chk = KilnPluginManager.checkLatest();
                            if (json) System.out.println(KilnReport.GSON.toJson(chk));
                            else System.out.printf("ysm-utils active=%s (%s) latest=%s updateAvailable=%s%n",
                                    chk.activeTag, chk.activeSource, chk.latestTag, chk.updateAvailable);
                        }
                        case "update" -> {
                            String tag = opt(args, "--tag", "latest");
                            var st = KilnPluginManager.update(tag);
                            if (json) System.out.println(KilnReport.GSON.toJson(st));
                            else System.out.printf("Updated ysm-utils -> %s (saved under %s; Kiln unchanged)%n",
                                    st.activeTag, st.overrideDir);
                        }
                        case "export" -> {
                            Path out = requirePath(args, "-o", "--output");
                            Path js = KilnPluginManager.exportActive(out);
                            if (json) System.out.println(KilnReport.GSON.toJson(Map.of("script", js.toString(), "license", js.resolveSibling("ysm-utils-LICENSE.txt").toString())));
                            else System.out.println("Exported " + js + " (with MIT license ysm-utils-LICENSE.txt)");
                        }
                        case "reset" -> {
                            var st = KilnPluginManager.resetToBundled();
                            if (json) System.out.println(KilnReport.GSON.toJson(st));
                            else System.out.printf("Reset ysm-utils to bundled %s%n", st.activeTag);
                        }
                        default -> throw new IllegalArgumentException("Unknown plugin subcommand: " + sub);
                    }
                    return 0;
                }
                case "serve" -> {
                    String host = opt(args, "--host", "127.0.0.1");
                    int port = Integer.parseInt(opt(args, "--port", "7890"));
                    boolean open = hasFlag(args, "--open");
                    KilnWebServer server = new KilnWebServer(host, port);
                    server.start();
                    String url = "http://" + host + ":" + port + "/";
                    System.out.println("Kiln WebUI listening at " + url + " (Ctrl+C to stop)");
                    if (open) {
                        openBrowser(url);
                    }
                    Thread.currentThread().join();
                    return 0;
                }
                default -> {
                    System.err.println("Unknown command: " + cmd);
                    printHelp();
                    return 2;
                }
            }
        } catch (IllegalArgumentException bad) {
            if (json) System.out.println("{\"error\":" + KilnReport.GSON.toJson(bad.getMessage()) + "}");
            else System.err.println("Usage error: " + bad.getMessage());
            return 2;
        } catch (Exception ex) {
            if (json) System.out.println("{\"error\":" + KilnReport.GSON.toJson(String.valueOf(ex.getMessage())) + "}");
            else System.err.println("Error: " + ex.getMessage());
            return 1;
        }
    }

    private static void printInfoSummary(KilnReport r) {
        System.out.printf("File: %s%nFormat: %s (outer=%s, inner=%s) | Recommended: %s%n",
                r.inputFile, r.format, r.outerVersion, r.innerVersion, r.recommendedTarget);
        if (!r.assets.isEmpty()) System.out.println("Assets: " + r.assets);
        for (var v : r.variants) {
            System.out.printf("  %s: bones=%d quads=%d aabb=%d obb=%d flat=%d fallback=%d%n",
                    v.name, v.bones, v.quads, v.aabbCubes, v.obbCubes, v.flatRects, v.fallbackQuads);
        }
        for (String d : r.diagnostics) System.out.println("  note: " + d);
    }

    private static void printUnpackSummary(KilnReport r) {
        System.out.printf("OK %s -> %s (%s, lossless=%s, %d ms)%n",
                r.inputFile, r.outputPath, r.target, r.lossless, r.durationMs);
        for (var v : r.variants) {
            System.out.printf("  %s: bones=%d quads=%d aabb=%d obb=%d flat=%d fallback=%d cov=%.2f%% maxErr=%.2e%n",
                    v.name, v.bones, v.quads, v.aabbCubes, v.obbCubes, v.flatRects, v.fallbackQuads,
                    v.coveragePercent, v.maxErrorBlocks);
        }
        for (String d : r.diagnostics) System.out.println("  note: " + d);
    }

    private static void printBatchSummary(KilnService.BatchReport b) {
        System.out.printf("Batch %s -> %s (%s, threads=%d, %d/%d succeeded, %d failed, %d ms)%n",
                b.inputDir, b.outputDir, b.target, b.threads, b.succeeded, b.total, b.failed, b.durationMs);
        for (String e : b.errors) System.err.println("  FAIL " + e);
    }

    private static void printHelp() {
        System.out.println("""
                Kiln %s — KinemaMC model unpacking, restoration & format converter

                Commands:
                  unpack  -i <file|dir> -o <out> [--to ysm-zip|ysm-dir|bbmodel|bedrock|blender] [--no-restore] [-j <threads>] [--json]
                  export  -i <bbmodel> -o <out> --to ysm-zip|ysm-dir [--json]
                  info    -i <file> [--json]
                  list    -i <directory> [--no-recursive] [--json]
                  plugin  status|check|update [--tag <tag>]|export -o <path>|reset [--json]
                  serve   [--host 127.0.0.1] [--port 7890] [--open]
                  --version | --help

                Bundled MIT plugin: ysm-utils (independently updatable without updating Kiln):
                  %s
                """.formatted(KilnOptions.VERSION, KilnOptions.YSM_UTILS_REPO));
    }

    private static void openBrowser(String url) {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            try {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            } catch (Exception ignored) {}
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
            } else if (os.contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            } else {
                new ProcessBuilder("xdg-open", url).start();
            }
        } catch (Exception ignored) {}
    }

    private static boolean hasFlag(String[] args, String... names) {
        for (String a : args) {
            for (String n : names) if (a.equals(n)) return true;
        }
        return false;
    }

    private static String opt(String[] args, String key, String fallback) {
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].equals(key)) return args[i + 1];
        }
        return fallback;
    }

    private static Path requirePath(String[] args, String shortKey, String longKey) {
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].equals(shortKey) || args[i].equals(longKey)) return Path.of(args[i + 1]);
        }
        throw new IllegalArgumentException("Missing required option " + shortKey + " / " + longKey);
    }
}
