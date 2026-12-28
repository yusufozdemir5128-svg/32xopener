package com.example.data

import android.net.Uri
import java.util.Locale

/**
 * Exact parser and serializer matching xopener.html's TXT format:
 *   @guvenlik <salt>:<hash>
 *   @katalog (<id>):(<name>)
 *   (<catalogId>):(<name>):<url>|site=<siteName>
 *   (<name>):<url>|site=<siteName>
 *   <url>|site=<siteName>
 */
object XopenerTxtCodec {
    private val LOCK_REGEX = Regex("^@guvenlik\\s+([A-Za-z0-9+/=]+):([A-Za-z0-9+/=]+)$")
    private val CATALOG_REGEX = Regex("^@katalog\\s*\\(([^()]*)\\):\\((.*)\\)$")
    private val SITE_SUFFIX_REGEX = Regex("\\s*\\|site=(.*)$")
    private val GROUP_PREFIX_REGEX = Regex("^\\(([^()]*)\\):")

    fun normalizeUrlForCompare(url: String): String {
        return url.trim().lowercase(Locale.ROOT).trimEnd('/')
    }

    fun ensureScheme(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed == "#") return trimmed
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun extractSuggestedSite(url: String): String? {
        return runCatching {
            val host = Uri.parse(ensureScheme(url)).host?.lowercase(Locale.ROOT) ?: return null
            val cleaned = host.removePrefix("www.")
            if (cleaned.isBlank()) null else cleaned
        }.getOrNull()
    }

    fun parse(content: String): XopenerDocument {
        var lockHeader: String? = null
        val catalogs = mutableListOf<XopenerCatalog>()
        val links = mutableListOf<XopenerLink>()

        val lines = content.split(Regex("\\r?\\n"))
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (LOCK_REGEX.matches(line)) {
                lockHeader = line
                continue
            }

            val catMatch = CATALOG_REGEX.matchEntire(line)
            if (catMatch != null) {
                val id = catMatch.groupValues[1]
                val name = catMatch.groupValues[2]
                val existingIdx = catalogs.indexOfFirst { it.id == id }
                if (existingIdx >= 0) {
                    catalogs[existingIdx] = XopenerCatalog(id, name)
                } else {
                    catalogs.add(XopenerCatalog(id, name))
                }
                continue
            }

            links.add(parseLinkLine(line, catalogs))
        }

        return XopenerDocument(
            lockHeader = lockHeader,
            catalogs = catalogs,
            links = links
        )
    }

    private fun parseLinkLine(line: String, catalogs: MutableList<XopenerCatalog>): XopenerLink {
        var working = line.trim()
        var site: String? = null

        val siteMatch = SITE_SUFFIX_REGEX.find(working)
        if (siteMatch != null) {
            site = siteMatch.groupValues[1].trim().ifEmpty { null }
            working = working.substring(0, siteMatch.range.first)
        }

        val groups = mutableListOf<String>()
        while (groups.size < 2) {
            val groupMatch = GROUP_PREFIX_REGEX.find(working) ?: break
            groups.add(groupMatch.groupValues[1])
            working = working.substring(groupMatch.range.last + 1)
        }

        var catalogId: String? = null
        var name: String? = null
        when (groups.size) {
            2 -> {
                catalogId = groups[0]
                name = groups[1]
                if (catalogs.none { it.id == catalogId }) {
                    catalogs.add(XopenerCatalog(catalogId, "Katalog $catalogId"))
                }
            }
            1 -> name = groups[0]
        }

        val url = ensureScheme(working)
        val resolvedName = name?.ifBlank { url } ?: url
        return XopenerLink(
            name = resolvedName,
            url = url,
            catalogId = catalogId,
            site = site
        )
    }

    fun serialize(document: XopenerDocument): String {
        val output = mutableListOf<String>()
        if (!document.lockHeader.isNullOrBlank()) {
            output.add(document.lockHeader)
        }
        document.catalogs.forEach { cat ->
            output.add("@katalog (${sanitizeParen(cat.id)}):(${sanitizeParen(cat.name)})")
        }
        document.links.forEach { link ->
            output.add(formatLinkLine(link))
        }
        return output.joinToString("\n")
    }

    private fun sanitizeParen(value: String): String {
        return value.replace("(", "[").replace(")", "]").replace("\n", " ").replace("\r", " ").trim()
    }

    fun formatLinkLine(link: XopenerLink): String {
        val cleanName = sanitizeParen(link.name).ifEmpty { link.url }
        val cleanUrl = link.url.replace("\n", "").replace("\r", "").trim()
        val implicit = cleanName == cleanUrl || cleanUrl == "https://$cleanName"
        val base = when {
            !link.catalogId.isNullOrBlank() -> "(${sanitizeParen(link.catalogId)}):($cleanName):$cleanUrl"
            implicit -> cleanName
            else -> "($cleanName):$cleanUrl"
        }
        val cleanSite = link.site?.replace("\n", "")?.replace("\r", "")?.trim().orEmpty()
        return if (cleanSite.isNotEmpty()) "$base|site=$cleanSite" else base
    }
}
