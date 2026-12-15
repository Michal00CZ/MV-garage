package cz.mvsoftware.mvgarage

import org.junit.Assert.*
import org.junit.Test

class AuthHttpErrorsTest {
    @Test fun cloudflareHtmlIsNotExposedToUser() {
        val page = "<html><title>Error 1033</title>" +
            "The host is configured as a Cloudflare Tunnel, " +
            "but Cloudflare is currently unable to reach it.</html>"
        val message = authHttpError(530, page, "text/html")
        assertTrue(message.contains("Cloudflare Tunnel"))
        assertTrue(message.contains("Lokální"))
        assertFalse(message.contains("<html>"))
        assertFalse(message.contains("The host is configured"))
    }
    @Test fun unavailableBackendIsNotConfusedWithCredentials() {
        assertTrue(authHttpError(503, "", "text/plain").contains("nedostupný"))
        assertTrue(authHttpError(401, "", "application/json").contains("Nesprávné"))
    }
    @Test fun serverValidationSupportsCzechTextWithoutTransliteration() {
        val detail = "Jméno musí obsahovat aspoň dvě písmena: Žluťoučký kůň"
        assertEquals(detail, authHttpError(422,
            org.json.JSONObject().put("detail", detail).toString(),
            "application/json"))
    }
    @Test fun htmlErrorPageDoesNotLeakIntoUi() {
        assertEquals("Požadavek se nepodařilo dokončit (HTTP 400).",
            authHttpError(400, "<html>internal proxy details</html>", "text/html"))
    }
}
