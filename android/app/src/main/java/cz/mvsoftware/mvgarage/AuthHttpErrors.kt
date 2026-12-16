package cz.mvsoftware.mvgarage

import org.json.JSONObject

/**
 * Never display untrusted HTML returned by a reverse proxy in auth screens.
 * A Cloudflare Tunnel 1033 is an infrastructure outage, not bad credentials.
 */
internal fun authHttpError(status: Int, body: String, contentType: String?): String {
    val tunnelUnavailable = status == 530 || body.contains(
        "The host is configured as a Cloudflare Tunnel", ignoreCase = true
    ) || body.contains("Cloudflare is currently unable to reach it", ignoreCase = true) ||
        body.contains("error 1033", ignoreCase = true) ||
        (body.contains("cloudflare tunnel", ignoreCase = true) &&
            body.contains("unable", ignoreCase = true))
    if (tunnelUnavailable) {
        return "Přihlašovací server MV Garage je momentálně nedostupný " +
            "(spojení Cloudflare Tunnel). Registraci ani přihlášení teď nelze dokončit. " +
            "Lokální vozidla a záznamy zůstávají v telefonu."
    }
    if (status == 401) return "Nesprávné přihlašovací údaje nebo neplatná relace."
    if (status == 429) return "Příliš mnoho pokusů. Zkus to později."
    if (status in setOf(502, 503, 504, 520, 521, 522, 523, 524)) {
        return "Přihlašovací server je momentálně nedostupný (HTTP $status). " +
            "Lokální data zůstávají zachována."
    }
    // Parse only JSON, not an HTML error page or arbitrary proxy text.
    if (contentType?.contains("json", ignoreCase = true) == true ||
        body.trimStart().startsWith("{")) {
        val detail = runCatching { JSONObject(body).opt("detail") }.getOrNull()
        if (detail is String && detail.isNotBlank()) {
            return detail.take(300)
        }
    }
    return "Požadavek se nepodařilo dokončit (HTTP $status)."
}
