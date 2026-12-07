package info.plateaukao.einkbro.unit

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.Locale

data class InlineDictionaryEntry(
    val dictName: String,
    val headword: String,
    val explanationHtml: String,
    val styleSheet: String = "",
)

sealed interface InlineDictionaryResult {
    data class Success(val entries: List<InlineDictionaryEntry>) : InlineDictionaryResult
    data object Loading : InlineDictionaryResult
    data object NotFound : InlineDictionaryResult
    data object Error : InlineDictionaryResult
}

interface InlineDictionaryProvider {
    fun isAvailable(context: Context): Boolean
    fun query(context: Context, keyword: String): InlineDictionaryResult
    fun createExternalDictIntent(context: Context, keyword: String): Intent?
}

/**
 * Normalizes a text selection for inline dictionary lookup.
 * Rejects blank selections, multi-line selections (e.g. Select All / paragraph copy),
 * and overly long selections so the popup only appears for word/phrase lookups.
 */
internal fun normalizeInlineDictionaryKeyword(raw: String): String? {
    if (raw.contains('\n') || raw.contains('\r')) return null
    val normalized = raw.trim().replace(Regex("\\s+"), " ")
    if (normalized.isEmpty() || normalized.length > MAX_INLINE_DICT_KEYWORD_LENGTH) return null
    return normalized
}

internal fun parseOnyxResultsJson(
    json: String,
    fallbackKeyword: String,
): List<InlineDictionaryEntry> {
    if (json.isBlank()) return emptyList()
    val array = try {
        JSONArray(json)
    } catch (e: Exception) {
        return emptyList()
    }

    val results = ArrayList<InlineDictionaryEntry>(array.length())
    for (i in 0 until array.length()) {
        val item = array.optJSONObject(i) ?: continue
        val explanation = item.optString("explanation").takeIf {
            it.isNotBlank() && it != "null"
        } ?: continue

        val dictObj = item.optJSONObject("dictionary")
        val dictName = extractDictionaryDisplayName(dictObj, results.size + 1)
        val styleSheet = dictObj?.optNonBlankString("styleSheet").orEmpty()
        val headword = item.optNonBlankString("candidate")
            ?: item.optNonBlankString("originWord")
            ?: fallbackKeyword

        results.add(
            InlineDictionaryEntry(
                dictName = dictName,
                headword = headword,
                explanationHtml = explanation,
                styleSheet = styleSheet,
            )
        )
    }
    return results
}

private fun JSONObject.optNonBlankString(key: String): String? =
    optString(key).takeIf { it.isNotBlank() && it != "null" }

internal fun extractDictionaryDisplayName(
    dictObj: JSONObject?,
    fallbackIndex: Int,
): String {
    if (dictObj != null) {
        val dictPath = dictObj.optNonBlankString("dictPath")
            ?: dictObj.optNonBlankString("filePath")
            ?: dictObj.optNonBlankString("path")

        // Prefer storage filename (without extension) over internal dictionary metadata title.
        if (dictPath != null && hasKnownDictExtension(dictPath)) {
            extractFileStem(dictPath, stripUnknownExt = true)?.let { return it }
        }

        extractPrimaryFileStemFromFiles(dictObj.optJSONArray("files"))?.let { return it }

        dictObj.optNonBlankString("fileName")?.let { fileName ->
            extractFileStem(fileName, stripUnknownExt = true)?.let { return it }
        }

        if (dictPath != null) {
            extractFileStem(dictPath, stripUnknownExt = false)?.let { return it }
        }

        dictObj.optNonBlankString("name")?.let { return it }
    }
    return "Dictionary $fallbackIndex"
}

private fun extractPrimaryFileStemFromFiles(files: JSONArray?): String? {
    if (files == null || files.length() == 0) return null
    val paths = ArrayList<String>(files.length())
    for (i in 0 until files.length()) {
        val raw = files.optString(i).takeIf { it.isNotBlank() && it != "null" } ?: continue
        paths.add(raw)
    }
    if (paths.isEmpty()) return null

    for (ext in PRIMARY_DICT_EXTENSIONS) {
        val match = paths.firstOrNull { it.lowercase(Locale.ROOT).endsWith(ext) }
        if (match != null) {
            extractFileStem(match, stripUnknownExt = true)?.let { return it }
        }
    }

    val nonAux = paths.firstOrNull { path ->
        val lower = path.lowercase(Locale.ROOT)
        AUXILIARY_FILE_EXTENSIONS.none { lower.endsWith(it) }
    } ?: paths.first()
    return extractFileStem(nonAux, stripUnknownExt = true)
}

private fun hasKnownDictExtension(path: String): Boolean {
    val lower = path.trimEnd('/', '\\').lowercase(Locale.ROOT)
    return KNOWN_DICT_EXTENSIONS.any { lower.endsWith(it) }
}

private fun extractFileStem(path: String, stripUnknownExt: Boolean): String? {
    val cleaned = path.trim().trimEnd('/', '\\')
    if (cleaned.isEmpty()) return null
    val segment = cleaned.substringAfterLast('/').substringAfterLast('\\')
    if (segment.isEmpty()) return null

    val lower = segment.lowercase(Locale.ROOT)
    for (ext in KNOWN_DICT_EXTENSIONS) {
        if (lower.endsWith(ext) && segment.length > ext.length) {
            return segment.substring(0, segment.length - ext.length)
        }
    }

    if (stripUnknownExt) {
        val dotIndex = segment.lastIndexOf('.')
        if (dotIndex > 0) {
            return segment.substring(0, dotIndex)
        }
    }
    return segment
}

private val PRIMARY_DICT_EXTENSIONS = listOf(
    ".mdx",
    ".ifo",
    ".bgl",
    ".dsl.dz",
    ".dsl",
    ".dict.dz",
    ".dict",
    ".idx",
)

// Ordered longest-first so compound extensions like .dict.dz strip completely.
private val KNOWN_DICT_EXTENSIONS = listOf(
    ".dict.bgl.headword.index",
    ".dict.bgl.resource.index",
    ".bgl.headword.index",
    ".bgl.resource.index",
    ".dict.dz",
    ".dsl.dz",
    ".mdxindex",
    ".stardict",
    ".mdx",
    ".mdd",
    ".ifo",
    ".idx",
    ".dict",
    ".syn",
    ".bgl",
    ".dsl",
    ".dz",
    ".tab",
    ".txt",
    ".zim",
)

private val AUXILIARY_FILE_EXTENSIONS = listOf(
    ".css",
    ".png",
    ".jpg",
    ".jpeg",
    ".gif",
    ".svg",
    ".mdd",
    ".syn",
    ".index",
    ".mdxindex",
)

private const val MAX_INLINE_DICT_KEYWORD_LENGTH = 40

/**
 * Queries Onyx BOOX's built-in dictionary ContentProvider directly without
 * launching an external Activity, so the browser's native text-selection
 * ActionMode stays active alongside the dictionary card.
 *
 * Safely reports [isAvailable] == false on non-BOOX devices.
 */
class OnyxDictionaryProvider : InlineDictionaryProvider {
    @Volatile
    private var cachedAvailability: Boolean? = null

    override fun isAvailable(context: Context): Boolean {
        cachedAvailability?.let { return it }
        val available = runCatching {
            context.packageManager.resolveContentProvider(PROVIDER_AUTHORITY, 0) != null
        }.getOrDefault(false)
        cachedAvailability = available
        return available
    }

    override fun query(context: Context, keyword: String): InlineDictionaryResult {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return InlineDictionaryResult.NotFound

        val selectionArgs = arrayOf(trimmed, DICT_COUNT_LIMIT.toString(), "", "false")
        return try {
            context.contentResolver.query(providerUri, null, null, selectionArgs, null)?.use { cursor ->
                if (cursor.count == 0 || !cursor.moveToFirst()) {
                    return InlineDictionaryResult.NotFound
                }
                val stateIndex = cursor.getColumnIndex(COL_STATE)
                if (stateIndex < 0) return InlineDictionaryResult.Error

                when (cursor.getInt(stateIndex)) {
                    STATE_QUERY_SUCCESSFUL -> {
                        val pfd = readResultFileFd(cursor.extras)
                            ?: return InlineDictionaryResult.NotFound
                        val json = ParcelFileDescriptor.AutoCloseInputStream(pfd)
                            .bufferedReader(Charsets.UTF_8)
                            .use { it.readText() }
                        val entries = parseOnyxResultsJson(json, trimmed)
                        if (entries.isEmpty()) InlineDictionaryResult.NotFound
                        else InlineDictionaryResult.Success(entries)
                    }
                    STATE_LOADING -> InlineDictionaryResult.Loading
                    STATE_NO_DATA -> InlineDictionaryResult.NotFound
                    else -> InlineDictionaryResult.Error
                }
            } ?: InlineDictionaryResult.Error
        } catch (e: Exception) {
            Timber.w(e, "Failed to query BOOX DictionaryProvider")
            InlineDictionaryResult.Error
        }
    }

    override fun createExternalDictIntent(context: Context, keyword: String): Intent? {
        val explicit = Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            component = ComponentName(ONYX_DICT_PACKAGE, ONYX_DICT_EXPLANATION_ACTIVITY)
            putExtra(Intent.EXTRA_PROCESS_TEXT, keyword)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
        if (explicit.resolveActivity(context.packageManager) != null) return explicit

        val pkgFallback = Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            setPackage(ONYX_DICT_PACKAGE)
            putExtra(Intent.EXTRA_PROCESS_TEXT, keyword)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
        return pkgFallback.takeIf { it.resolveActivity(context.packageManager) != null }
    }

    @Suppress("DEPRECATION")
    private fun readResultFileFd(extras: android.os.Bundle?): ParcelFileDescriptor? {
        if (extras == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(EXTRA_RESULT_FILE_FD, ParcelFileDescriptor::class.java)
        } else {
            extras.getParcelable(EXTRA_RESULT_FILE_FD)
        }
    }

    companion object {
        const val ONYX_DICT_PACKAGE = "com.onyx.dict"
        private const val ONYX_DICT_EXPLANATION_ACTIVITY =
            "com.onyx.dict.translation.ui.ExplanationProcessTextActivity"
        private const val PROVIDER_AUTHORITY = "com.onyx.dict.DictionaryProvider"
        private val providerUri: Uri by lazy { Uri.parse("content://$PROVIDER_AUTHORITY") }

        private const val COL_STATE = "state"
        private const val EXTRA_RESULT_FILE_FD = "resultFileFd"
        private const val DICT_COUNT_LIMIT = 5

        // Matches com.onyx.android.sdk.data.DictionaryQuery constants.
        private const val STATE_QUERY_SUCCESSFUL = 0
        private const val STATE_LOADING = 2
        private const val STATE_NO_DATA = 3
    }
}
