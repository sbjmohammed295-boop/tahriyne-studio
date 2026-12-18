package io.github.abdurazaaqmohammed.agent;

import android.content.Context;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A passive look at one page: what its own response says about it.
 *
 * <p>Narrow on purpose. It requests the single URL it was given, follows that URL's own redirects,
 * and reads what came back: TLS protocol and cipher, the certificate's subject and dates, the
 * security headers, the cookie flags, the server and framework hints, and the versions of script
 * libraries named in the HTML. It does not try other paths, does not enumerate anything, sends no
 * cookies and no credentials, sends no payloads, and does not repeat a check on a host the user has
 * not confirmed they are allowed to check.</p>
 */
public final class WebCheck {

    /** How many redirects to follow before stopping. */
    static final int MAX_REDIRECTS = 5;
    /** How much of the body to read for hints, in bytes. */
    static final int MAX_BODY = 512 * 1024;

    private WebCheck() {
    }

    /** One hop of the request: where it went and what came back. */
    public static final class Hop {
        public final int status;
        public final String url;
        public final String location;

        Hop(int status, String url, String location) {
            this.status = status;
            this.url = url;
            this.location = location == null ? "" : location;
        }
    }

    /** What one page said. Every field comes from the response itself. */
    public static final class Report {
        public final String requested;
        public String finalUrl = "";
        public String tls = "";
        public String certificate = "";
        public int status;
        public final List<Hop> hops = new ArrayList<>();
        public final List<String> securityHeaders = new ArrayList<>();
        public final List<String> missingHeaders = new ArrayList<>();
        public final List<String> cookies = new ArrayList<>();
        public final List<String> hints = new ArrayList<>();
        public final List<String> scripts = new ArrayList<>();
        public final List<String> notes = new ArrayList<>();

        Report(String requested) {
            this.requested = requested == null ? "" : requested;
        }
    }

    /** A URL with a scheme, so "example.com" means https://example.com. */
    public static String normalize(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return "";
        if (!value.matches("(?i)^https?://.*")) value = "https://" + value;
        return value;
    }

    /** The host of a URL, lowercased, or "" when it cannot be read. */
    public static String host(String raw) {
        try {
            URL url = new URL(normalize(raw));
            String host = url.getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (Throwable error) {
            return "";
        }
    }

    private static String prefKey(String host) {
        return "webcheck_allowed_" + host;
    }

    /** True when the user has already confirmed they may check this host. */
    public static boolean allowed(Context c, String host) {
        if (host == null || host.isEmpty()) return false;
        return AgentStore.prefs(c).getBoolean(prefKey(host), false);
    }

    /** Records the user's confirmation for this host, after they said they own it or have leave. */
    public static void allow(Context c, String host) {
        if (host == null || host.isEmpty()) return;
        AgentStore.prefs(c).edit().putBoolean(prefKey(host), true).apply();
    }

    /** The question shown before the first check of a host. */
    public static String authorizationQuestion(String host) {
        return "هل تملك " + host + " أو لديك إذن بفحصه؟ الفحص يطلب الصفحة التي تعطيها فقط، "
                + "مع تحويلاتها، ويقرأ ما يردّ به الخادم. لا مسارات أخرى، ولا تعداد، ولا حمولات.";
    }

    /**
     * The request itself. Follows the URL's own redirects, reads headers and a bounded slice of the
     * body, and never sends a cookie or a credential.
     */
    public static Report fetch(String raw) {
        Report report = new Report(normalize(raw));
        String current = report.requested;
        if (current.isEmpty()) {
            report.notes.add("لا يوجد رابط.");
            return report;
        }
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                c.setRequestMethod("GET");
                c.setRequestProperty("User-Agent", "Tahriyne-Studio-WebCheck/1.0 (passive, single page)");
                c.setRequestProperty("Accept", "text/html,application/xhtml+xml");
                int status = c.getResponseCode();
                String location = c.getHeaderField("Location");
                report.hops.add(new Hop(status, current, location));
                report.status = status;
                report.finalUrl = current;
                if (status >= 300 && status < 400 && location != null && !location.isEmpty()) {
                    current = new URL(new URL(current), location).toString();
                    c.disconnect();
                    continue;
                }
                if (c instanceof javax.net.ssl.HttpsURLConnection) {
                    javax.net.ssl.HttpsURLConnection https = (javax.net.ssl.HttpsURLConnection) c;
                    // Read through reflection: the compile-time stub in this build has the cipher
                    // but not the session or the chain, while the phone's runtime has both.
                    String protocol = call(https, "getSession", "getProtocol");
                    report.tls = (protocol.isEmpty() ? "TLS" : protocol) + " · " + https.getCipherSuite();
                    report.certificate = certificate(https);
                } else {
                    report.tls = "http (no TLS)";
                }
                readHeaders(report, c);
                String body = "";
                try (InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream()) {
                    body = in == null ? "" : readLimited(in);
                } catch (Throwable error) {
                    report.notes.add("تعذّر قراءة الصفحة: " + error.getClass().getSimpleName());
                }
                analyze(report, body);
                c.disconnect();
                return report;
            }
            report.notes.add("توقّف عند " + MAX_REDIRECTS + " تحويلات.");
        } catch (Throwable error) {
            report.notes.add("فشل الطلب: " + error.getClass().getSimpleName()
                    + (error.getMessage() == null ? "" : ": " + error.getMessage()));
        }
        return report;
    }

    private static String certificate(javax.net.ssl.HttpsURLConnection https) {
        try {
            Object value = https.getClass().getMethod("getPeerCertificates").invoke(https);
            if (!(value instanceof java.security.cert.Certificate[] chain) || chain.length == 0) return "";
            if (!(chain[0] instanceof X509Certificate cert)) return "";
            return "صادر لـ " + cert.getSubjectX500Principal().getName()
                    + " · من " + cert.getIssuerX500Principal().getName()
                    + " · صالح حتى " + cert.getNotAfter();
        } catch (Throwable error) {
            return "تعذّرت قراءة الشهادة: " + error.getClass().getSimpleName();
        }
    }

    /** A value one method call away, read reflectively so a compile stub cannot hide it. */
    private static String call(Object target, String method, String then) {
        try {
            Object first = target.getClass().getMethod(method).invoke(target);
            if (first == null) return "";
            Object second = first.getClass().getMethod(then).invoke(first);
            return second == null ? "" : second.toString();
        } catch (Throwable error) {
            return "";
        }
    }

    private static void readHeaders(Report report, HttpURLConnection c) {
        Map<String, List<String>> headers = c.getHeaderFields();
        Map<String, String> flat = new LinkedHashMap<>();
        if (headers != null) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() == null) continue;
                flat.put(entry.getKey().toLowerCase(Locale.ROOT), String.join(", ", entry.getValue()));
            }
        }
        analyzeHeaders(report, flat);
    }

    /** Header facts, from a plain map so this can be tested without a network. */
    static void analyzeHeaders(Report report, Map<String, String> headers) {
        String[][] wanted = {
                {"strict-transport-security", "HSTS"},
                {"content-security-policy", "CSP"},
                {"x-content-type-options", "X-Content-Type-Options"},
                {"x-frame-options", "X-Frame-Options"},
                {"referrer-policy", "Referrer-Policy"},
                {"permissions-policy", "Permissions-Policy"},
        };
        for (String[] pair : wanted) {
            String value = headers.get(pair[0]);
            if (value == null || value.trim().isEmpty()) {
                report.missingHeaders.add(pair[1]);
            } else {
                report.securityHeaders.add(pair[1] + ": " + shorten(value));
            }
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue() == null ? "" : entry.getValue();
            if ("set-cookie".equals(name)) {
                report.cookies.add(describeCookie(value));
            } else if ("server".equals(name)) {
                report.hints.add("Server: " + shorten(value));
            } else if ("x-powered-by".equals(name)) {
                report.hints.add("X-Powered-By: " + shorten(value));
            } else if ("via".equals(name)) {
                report.hints.add("Via: " + shorten(value));
            } else if ("x-generator".equals(name)) {
                report.hints.add("X-Generator: " + shorten(value));
            } else if ("x-aspnet-version".equals(name)) {
                report.hints.add("ASP.NET: " + shorten(value));
            }
        }
        if (headers.containsKey("cf-ray")) report.hints.add("خلف Cloudflare");
        if (headers.containsKey("x-vercel-id")) report.hints.add("على Vercel");
        if (headers.containsKey("x-amz-cf-id")) report.hints.add("خلف CloudFront");
    }

    /** What a Set-Cookie value says about its own flags. */
    static String describeCookie(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        String name = value;
        int eq = value.indexOf('=');
        if (eq > 0) name = value.substring(0, eq);
        List<String> flags = new ArrayList<>();
        flags.add(lower.contains("secure") ? "Secure" : "بلا Secure");
        flags.add(lower.contains("httponly") ? "HttpOnly" : "بلا HttpOnly");
        String sameSite = "غير محدّد";
        int at = lower.indexOf("samesite=");
        if (at >= 0) {
            String rest = value.substring(at + 9).trim();
            int semi = rest.indexOf(';');
            sameSite = "SameSite=" + (semi > 0 ? rest.substring(0, semi) : rest);
        }
        return name + " · " + String.join(" · ", flags) + " · " + sameSite;
    }

    /** Body facts: generator meta and the versions named in script tags. */
    static void analyze(Report report, String body) {
        if (body == null || body.isEmpty()) return;
        String lower = body.toLowerCase(Locale.ROOT);
        int meta = lower.indexOf("name=\"generator\"");
        if (meta >= 0) {
            int close = body.indexOf('>', meta);
            if (close > meta) report.hints.add("generator: " + shorten(body.substring(meta, Math.min(close, meta + 160))));
        }
        String[][] libraries = {
                {"jquery", "jQuery"},
                {"react", "React"},
                {"vue", "Vue"},
                {"bootstrap", "Bootstrap"},
                {"angular", "Angular"},
                {"next/static", "Next.js"},
                {"_next", "Next.js"},
                {"nuxt", "Nuxt"},
                {"wp-content", "WordPress"},
                {"drupal", "Drupal"},
                {"laravel", "Laravel"},
        };
        for (String[] library : libraries) {
            int at = lower.indexOf(library[0]);
            if (at < 0) continue;
            String around = body.substring(Math.max(0, at - 40), Math.min(body.length(), at + 80));
            String version = versionIn(around);
            String line = library[1] + (version.isEmpty() ? "" : " " + version);
            if (!report.scripts.contains(line)) report.scripts.add(line);
        }
        if (lower.contains("__next_data__")) {
            if (!report.scripts.contains("Next.js")) report.scripts.add("Next.js");
        }
    }

    /** The first version-looking number in a fragment, like 3.6.0 or 18.2.0. */
    static String versionIn(String fragment) {
        if (fragment == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+\\.\\d+(?:\\.\\d+)?)").matcher(fragment);
        return m.find() ? m.group(1) : "";
    }

    private static String readLimited(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) > 0 && total < MAX_BODY) {
            out.write(buffer, 0, Math.min(read, MAX_BODY - total));
            total += read;
        }
        return out.toString("UTF-8");
    }

    private static String shorten(String value) {
        String v = value == null ? "" : value.replace('\n', ' ').trim();
        return v.length() > 120 ? v.substring(0, 120) + "…" : v;
    }

    /** The whole report as the lines the screen shows. */
    public static List<String> lines(Report report) {
        List<String> out = new ArrayList<>();
        out.add("الرابط: " + report.requested);
        if (!report.finalUrl.isEmpty() && !report.finalUrl.equals(report.requested)) {
            out.add("انتهى إلى: " + report.finalUrl);
        }
        if (!report.hops.isEmpty()) {
            StringBuilder chain = new StringBuilder();
            for (Hop hop : report.hops) {
                if (chain.length() > 0) chain.append(" ← ");
                chain.append(hop.status);
            }
            out.add("التحويلات: " + chain);
        }
        out.add("الحالة: " + report.status);
        if (!report.tls.isEmpty()) out.add("TLS: " + report.tls);
        if (!report.certificate.isEmpty()) out.add("الشهادة: " + report.certificate);
        out.add("رؤوس الأمان: " + (report.securityHeaders.isEmpty() ? "لا شيء منها" : ""));
        for (String header : report.securityHeaders) out.add("  " + header);
        if (!report.missingHeaders.isEmpty()) out.add("غائبة: " + String.join(", ", report.missingHeaders));
        if (!report.cookies.isEmpty()) {
            out.add("الكوكيز:");
            for (String cookie : report.cookies) out.add("  " + cookie);
        }
        if (!report.hints.isEmpty()) {
            out.add("إشارات الخادم:");
            for (String hint : report.hints) out.add("  " + hint);
        }
        if (!report.scripts.isEmpty()) out.add("مكتبات في الصفحة: " + String.join(" · ", report.scripts));
        for (String note : report.notes) out.add(note);
        out.add("قراءة سلبيّة لصفحة واحدة: لا مسارات أخرى، ولا تعداد، ولا حمولات، ولم تُرسل كوكيز ولا بيانات دخول.");
        return out;
    }
}
