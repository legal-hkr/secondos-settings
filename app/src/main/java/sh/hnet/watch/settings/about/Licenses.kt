package sh.hnet.watch.settings.about

import android.content.Context
import android.util.Xml
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.transformedHeight
import java.io.File
import java.io.InputStream
import java.text.Collator
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.xmlpull.v1.XmlPullParser
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList

/** A dependency of the app with its license (SPEC §3.9): from the build's list (AboutLibraries' JSON, owner's D15). */
data class Dependency(val id: String, val name: String, val licenseId: String?, val licenseName: String, val licenseText: String?)

/** The app's dependencies from AboutLibraries' JSON: name, the first license's name and text. */
fun parseDependencies(json: String): List<Dependency> {
    val root = Json.parseToJsonElement(json).jsonObject
    val licenses = root["licenses"] as? JsonObject ?: JsonObject(emptyMap())
    return (root["libraries"] as? JsonArray).orEmpty().mapNotNull { element ->
        val library = element.jsonObject
        val id = library["uniqueId"]?.jsonPrimitive?.content ?: return@mapNotNull null
        val name = library["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: id
        val key = library["licenses"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content
        val license = key?.let { licenses[it] as? JsonObject }
        Dependency(
            id = id,
            name = name,
            licenseId = key,
            licenseName = license?.get("name")?.jsonPrimitive?.content ?: key.orEmpty(),
            licenseText = license?.get("content")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() },
        )
    }.distinctBy { it.id }
}

private fun Context.dependencies(): List<Dependency> = parseDependencies(resources.openRawResource(R.raw.aboutlibraries).bufferedReader().use { it.readText() })

/** The licenses (SPEC §3.9): one row per component with its license, then the Android Open Source Project's libraries. */
@Composable
fun LicensesScreen(go: (Route) -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val collator = remember(locale) { Collator.getInstance(locale) }
    val dependencies by produceState(emptyList<Dependency>()) {
        value = withContext(Dispatchers.IO) { context.dependencies() }.sortedWith { a, b -> collator.compare(a.name, b.name) }
    }
    SettingsList(stringResource(R.string.title_licenses)) { spec ->
        items(dependencies, key = { it.id }) { dependency ->
            NavRow(dependency.name, spec, onClick = { go(Route.License(dependency.id)) }, value = dependency.licenseName)
        }
        if (noticeFiles().isNotEmpty()) {
            item { NavRow(stringResource(R.string.label_aosp), spec, onClick = { go(Route.AospLibraries) }, labelLines = 2) }
        }
    }
}

/** A dependency's license text, crown-scrolled in `bodySmall` (SPEC §3.9). */
@Composable
fun LicenseScreen(id: String) {
    val context = LocalContext.current
    val dependency by produceState<Dependency?>(null) {
        value = withContext(Dispatchers.IO) { context.dependencies().firstOrNull { it.id == id } }
    }
    val current = dependency ?: return
    val bundled = remember(current.licenseId) { bundledLicense(context, current.licenseId) }
    TextScreen(current.name, current.licenseText ?: bundled ?: current.licenseName)
}

/**
 * A license's text the app carries (the build's list names licenses offline, without their texts): Apache 2.0, every dependency's today, as apache.org publishes it.
 */
private fun bundledLicense(context: Context, id: String?): String? = when (id) {
    "Apache-2.0" -> context.resources.openRawResource(R.raw.license_apache_2_0).bufferedReader().use { it.readText() }
    else -> null
}

/** The Android Open Source Project's libraries and the system's apps, from the image's `NOTICE.xml.gz` files, read only when opened (SPEC §3.9). */
@Composable
fun AospLibrariesScreen(go: (Route) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val collator = remember(locale) { Collator.getInstance(locale) }
    val names by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { noticeFiles().flatMap { it.inputStream().use(::noticeLibraries).keys }.distinct() }.sortedWith(collator)
    }
    SettingsList(stringResource(R.string.label_aosp)) { spec ->
        items(names, key = { it }) { name ->
            NavRow(name, spec, onClick = { go(Route.AospLibrary(name)) })
        }
    }
}

/** One AOSP library's notice text. */
@Composable
fun AospLibraryScreen(name: String) {
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(name) {
        text = withContext(Dispatchers.IO) {
            noticeFiles().firstNotNullOfOrNull { file ->
                file.inputStream().use(::noticeLibraries)[name]?.let { id -> file.inputStream().use { noticeText(it, id) } }
            }
        }
    }
    TextScreen(name, text ?: return)
}

/** A long text in paragraphs: each its own item, so a list scrolls it with the crown and draws only what is on screen. */
@Composable
private fun TextScreen(title: String, text: String) {
    // Paragraphs reflowed: texts wrapped for 80 columns read badly on a round screen
    val paragraphs = remember(text) { text.split(Regex("\\n\\s*\\n")).map { it.trim().replace(Regex("\\s*\\n\\s*"), " ") }.filter { it.isNotEmpty() } }
    SettingsList(title) { spec ->
        items(paragraphs) { paragraph ->
            Text(paragraph, modifier = Modifier.fillMaxWidth().transformedHeight(this, spec), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The library names in a NOTICE file (`<file-name contentId="…">/system/lib/libfoo.so</file-name>`): the file's name without its extension, with its text's id. */
fun noticeLibraries(input: InputStream): Map<String, String> {
    val parser = noticeParser(input)
    val names = LinkedHashMap<String, String>()
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType == XmlPullParser.START_TAG && parser.name == "file-name") {
            val id = parser.getAttributeValue(null, "contentId") ?: continue
            val name = parser.nextText().substringAfterLast('/').substringBefore('.').takeIf { it.isNotEmpty() } ?: continue
            names.putIfAbsent(name, id)
        }
    }
    return names
}

/** The text of [id] in a NOTICE file (`<file-content contentId="…">`). */
fun noticeText(input: InputStream, id: String): String? {
    val parser = noticeParser(input)
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType == XmlPullParser.START_TAG && parser.name == "file-content" && parser.getAttributeValue(null, "contentId") == id) {
            return parser.nextText()
        }
    }
    return null
}

private fun noticeParser(input: InputStream): XmlPullParser = Xml.newPullParser().apply { setInput(GZIPInputStream(input).buffered(), null) }

/** The notices the build gathers for each partition of the image (as AOSP's Settings reads them): the keyboard's are in product, SystemUI's in system_ext. */
private fun noticeFiles(): List<File> = listOf("/system", "/system_ext", "/product").map { File("$it/etc/NOTICE.xml.gz") }.filter { it.exists() }
