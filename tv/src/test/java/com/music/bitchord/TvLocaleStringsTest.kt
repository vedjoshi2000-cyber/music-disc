package com.music.bitchord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The phone's LocaleStringsTest only sees app/src/main/res. This holds the TV-only strings to the
 * same rule: every language the phone app ships translates every key, with the same placeholders.
 */
class TvLocaleStringsTest {
    private val root = generateSequence(File(".").canonicalFile) { it.parentFile }
        .first { File(it, "tv/src/main/res").exists() }
    private val placeholder = Regex("""%\d+\$[a-z]""")

    /** Each translatable key with its placeholders, sorted because word order may differ. */
    private fun strings(file: File): Map<String, List<String>> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttribute("translatable") != "false" }
            .associate { node ->
                node.getAttribute("name") to placeholder.findAll(node.textContent).map { it.value }.sorted().toList()
            }
    }

    @Test
    fun everyPhoneLanguageTranslatesEveryTvString() {
        val base = strings(File(root, "tv/src/main/res/values/strings.xml"))
        val locales = File(root, "app/src/main/res").listFiles().orEmpty()
            .filter { it.name.startsWith("values-") && File(it, "strings.xml").exists() }
        assertTrue("No locales found", locales.isNotEmpty())
        locales.forEach { locale ->
            val file = File(root, "tv/src/main/res/${locale.name}/strings.xml")
            assertTrue("$file must exist", file.exists())
            assertEquals(locale.name, base.toSortedMap(), strings(file).toSortedMap())
        }
    }
}
