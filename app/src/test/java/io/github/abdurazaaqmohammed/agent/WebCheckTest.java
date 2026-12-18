package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The passive web check's reading, on a response that never existed on the network: the point is
 * that it says only what the headers and the body say.
 */
public class WebCheckTest {

    private static WebCheck.Report report() {
        return new WebCheck.Report("https://example.com/");
    }

    @Test
    public void normalizesAUrlAndFindsItsHost() {
        assertEquals("https://example.com", WebCheck.normalize("example.com"));
        assertEquals("http://example.com", WebCheck.normalize("http://example.com"));
        assertEquals("example.com", WebCheck.host("example.com"));
        assertEquals("sub.example.com", WebCheck.host("https://sub.example.com/a/b?c=d"));
        assertEquals("", WebCheck.host(""));
    }

    @Test
    public void namesTheSecurityHeadersThatAreThereAndThoseThatAreNot() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("strict-transport-security", "max-age=63072000");
        headers.put("x-content-type-options", "nosniff");
        headers.put("content-security-policy", "default-src 'self'");
        WebCheck.Report report = report();
        WebCheck.analyzeHeaders(report, headers);
        assertEquals(3, report.securityHeaders.size());
        assertTrue(report.missingHeaders.contains("X-Frame-Options"));
        assertTrue(report.missingHeaders.contains("Referrer-Policy"));
    }

    @Test
    public void readsCookieFlagsFromTheCookieItself() {
        String strict = WebCheck.describeCookie("sid=abc; Path=/; Secure; HttpOnly; SameSite=Lax");
        assertTrue(strict, strict.contains("Secure"));
        assertTrue(strict, strict.contains("HttpOnly"));
        assertTrue(strict, strict.contains("SameSite=Lax"));
        String weak = WebCheck.describeCookie("sid=abc; Path=/");
        assertTrue(weak, weak.contains("بلا Secure"));
        assertTrue(weak, weak.contains("بلا HttpOnly"));
        assertTrue(weak, weak.contains("غير محدّد"));
    }

    @Test
    public void readsServerAndFrameworkHints() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("server", "nginx/1.25.3");
        headers.put("x-powered-by", "PHP/8.2.1");
        headers.put("cf-ray", "123");
        WebCheck.Report report = report();
        WebCheck.analyzeHeaders(report, headers);
        assertTrue(String.join(" ", report.hints).contains("nginx/1.25.3"));
        assertTrue(String.join(" ", report.hints).contains("PHP/8.2.1"));
        assertTrue(String.join(" ", report.hints).contains("Cloudflare"));
    }

    @Test
    public void readsLibraryVersionsNamedInThePage() {
        WebCheck.Report report = report();
        WebCheck.analyze(report, "<html><head>"
                + "<script src=\"/js/jquery-3.6.0.min.js\"></script>"
                + "<script src=\"/_next/static/chunks/main-18.2.0.js\"></script>"
                + "</head><body>hi</body></html>");
        String joined = String.join(" · ", report.scripts);
        assertTrue(joined, joined.contains("jQuery 3.6.0"));
        assertTrue(joined, joined.contains("Next.js"));
    }

    @Test
    public void aPageWithNothingSaysNothing() {
        WebCheck.Report report = report();
        WebCheck.analyze(report, "<html><body>plain</body></html>");
        assertTrue(report.scripts.isEmpty());
        WebCheck.analyzeHeaders(report, new LinkedHashMap<>());
        assertTrue(report.hints.isEmpty());
        assertTrue(report.cookies.isEmpty());
        assertEquals(6, report.missingHeaders.size());
    }

    @Test
    public void theLinesSayWhatWasNotDone() {
        String text = String.join("\n", WebCheck.lines(report()));
        assertTrue(text, text.contains("لا مسارات أخرى"));
        assertTrue(text, text.contains("لم تُرسل كوكيز"));
    }

    @Test
    public void aHostIsNotAllowedUntilItIsAllowed() {
        // The pref is Android state, so this checks the pure rule around it: an empty host never is.
        assertFalse(WebCheck.allowed(null, ""));
        assertFalse(WebCheck.allowed(null, null));
        assertEquals("", WebCheck.host("not a url"));
    }
}
