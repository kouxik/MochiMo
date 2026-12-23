package app.mochimo;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Lightweight GitHub Releases update checker for kouxik/MochiMo. */
final class UpdateChecker {
    static final String REPO_API = "https://api.github.com/repos/kouxik/MochiMo/releases/latest";
    static final String REPO_URL = "https://github.com/kouxik/MochiMo";
    static final String DEV_URL = "https://github.com/kouxik";
    static final String COFFEE_URL = "https://buymeacoffee.com/kouxik";
    private static final long AUTO_COOLDOWN_MS = 6L * 60L * 60L * 1000L; // 6 hours
    private static final int MAX_BODY = 128 * 1024;
    private static boolean checkedThisSession;

    static final class Release {
        final String tag;
        final String version;
        final String title;
        final String notes;
        final String downloadUrl;
        final String pageUrl;
        Release(String tag, String version, String title, String notes, String downloadUrl, String pageUrl) {
            this.tag = tag;
            this.version = version;
            this.title = title;
            this.notes = notes;
            this.downloadUrl = downloadUrl;
            this.pageUrl = pageUrl;
        }
    }

    interface Callback {
        void onUpdate(Release release, String currentVersion);
        void onUpToDate(String currentVersion);
        void onError(String message);
    }

    static String currentVersion(Activity a) {
        try {
            PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            if (pi.versionName != null && !pi.versionName.trim().isEmpty()) {
                return pi.versionName.trim();
            }
        } catch (Exception ignored) {}
        return "1.2";
    }

    static String normalize(String raw) {
        if (raw == null) return "0";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1).trim();
        return s.isEmpty() ? "0" : s;
    }

    /** Returns >0 if a > b, 0 if equal, <0 if a < b (semver-friendly numeric comparison). */
    static int compareVersions(String a, String b) {
        String na = normalize(a);
        String nb = normalize(b);
        int dashA = na.indexOf('-');
        int dashB = nb.indexOf('-');
        boolean preA = dashA >= 0;
        boolean preB = dashB >= 0;
        if (preA) na = na.substring(0, dashA);
        if (preB) nb = nb.substring(0, dashB);
        String[] pa = na.split("\\.");
        String[] pb = nb.split("\\.");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = parsePart(i < pa.length ? pa[i] : "0");
            int vb = parsePart(i < pb.length ? pb[i] : "0");
            if (va != vb) return Integer.compare(va, vb);
        }
        if (preA != preB) return preA ? -1 : 1;
        return 0;
    }

    private static int parsePart(String s) {
        int val = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') break;
            val = val * 10 + (c - '0');
        }
        return val;
    }

    static void checkAsync(Activity activity, boolean manual, Callback cb) {
        SharedPreferences pref = activity.getSharedPreferences("studio", 0);
        if (!manual) {
            if (checkedThisSession) return;
            long last = pref.getLong("lastUpdateCheck", 0L);
            if (System.currentTimeMillis() - last < AUTO_COOLDOWN_MS) return;
            checkedThisSession = true;
            pref.edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply();
        }
        String current = currentVersion(activity);
        String skipped = manual ? "" : pref.getString("skippedVersion", "");
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(REPO_API);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "MochiMo-Android/" + current);
                int code = conn.getResponseCode();
                if (code == 404) {
                    if (manual) post(activity, () -> cb.onError("No public release found yet. If the repository is still private, updates will appear once it goes public."));
                    return;
                }
                if (code < 200 || code >= 300) {
                    if (manual) post(activity, () -> cb.onError("GitHub returned HTTP " + code + ". Please try again later."));
                    return;
                }
                String json = readLimited(conn.getInputStream());
                JSONObject obj = new JSONObject(json);
                if (obj.optBoolean("draft", false)) {
                    if (manual) post(activity, () -> cb.onUpToDate(current));
                    return;
                }
                String tag = obj.optString("tag_name", "").trim();
                if (tag.isEmpty()) {
                    if (manual) post(activity, () -> cb.onUpToDate(current));
                    return;
                }
                String ver = normalize(tag);
                if (compareVersions(ver, current) > 0) {
                    if (!manual && tag.equals(skipped)) return;
                    String pageUrl = obj.optString("html_url", REPO_URL + "/releases/latest");
                    String downloadUrl = pageUrl;
                    JSONArray assets = obj.optJSONArray("assets");
                    if (assets != null) {
                        String bestUniversal = "";
                        String bestAbi = "";
                        String fallbackApk = "";
                        String primaryAbi = android.os.Build.SUPPORTED_ABIS.length > 0
                            ? android.os.Build.SUPPORTED_ABIS[0].toLowerCase(java.util.Locale.ROOT)
                            : "";
                        boolean is64 = primaryAbi.contains("64");
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            String name = a.optString("name", "").toLowerCase(java.util.Locale.ROOT);
                            String dl = a.optString("browser_download_url", "");
                            if (name.endsWith(".apk") && dl.startsWith("https://")) {
                                if (name.contains("universal") && bestUniversal.isEmpty()) bestUniversal = dl;
                                else if (is64 && (name.contains("arm64") || name.contains("v8a")) && bestAbi.isEmpty()) bestAbi = dl;
                                else if (!is64 && (name.contains("armeabi") || name.contains("v7a") || name.contains("arm32")) && bestAbi.isEmpty()) bestAbi = dl;
                                if (fallbackApk.isEmpty()) fallbackApk = dl;
                            }
                        }
                        if (!bestUniversal.isEmpty()) downloadUrl = bestUniversal;
                        else if (!bestAbi.isEmpty()) downloadUrl = bestAbi;
                        else if (!fallbackApk.isEmpty()) downloadUrl = fallbackApk;
                    }
                    String title = obj.optString("name", tag).trim();
                    if (title.isEmpty()) title = "Version " + ver;
                    String notes = obj.optString("body", "").trim();
                    if (notes.length() > 900) notes = notes.substring(0, 897).trim() + "…";
                    Release rel = new Release(tag, ver, title, notes, downloadUrl, pageUrl);
                    post(activity, () -> cb.onUpdate(rel, current));
                } else {
                    if (manual) post(activity, () -> cb.onUpToDate(current));
                }
            } catch (Exception e) {
                if (manual) post(activity, () -> cb.onError("Could not reach GitHub. Check your internet connection and try again."));
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "MochiMo-update").start();
    }

    private static String readLimited(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int total = 0, n;
            while ((n = stream.read(buf)) >= 0) {
                if (total + n > MAX_BODY) {
                    out.write(buf, 0, MAX_BODY - total);
                    break;
                }
                out.write(buf, 0, n);
                total += n;
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void post(Activity a, Runnable r) {
        a.runOnUiThread(() -> {
            if (!a.isFinishing() && !a.isDestroyed()) r.run();
        });
    }
}
