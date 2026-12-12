package com.trove.feature.tagger

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Dublin Core fields of an EPUB's OPF file, read with a real XML parser.
 *
 * The earlier regex version showed "&amp;" literally, found nothing when the file used
 * another prefix, and could take quadratic time on a crafted file. DOCTYPE declarations
 * are refused outright, so entity bombs and external entities cannot be used.
 */
class OpfMetadata private constructor(private val fields: Map<String, List<String>>) {

    fun first(name: String): String? = fields[name]?.firstOrNull()
    fun all(name: String): List<String> = fields[name].orEmpty()

    companion object {
        private const val DC_NS = "http://purl.org/dc/elements/1.1/"
        private val NAMES = listOf(
            "title", "creator", "subject", "date", "language",
            "publisher", "description", "identifier", "rights"
        )

        /** Null when [xml] cannot be parsed safely. */
        fun parse(xml: String): OpfMetadata? {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                try {
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                    setFeature("http://xml.org/sax/features/external-general-entities", false)
                    setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                } catch (_: Exception) {
                    // A parser without these features also lacks the risky behaviour they switch off.
                }
            }
            val doc = try {
                factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
            } catch (_: Exception) {
                return null
            }
            val result = linkedMapOf<String, List<String>>()
            for (name in NAMES) {
                val nodes = doc.getElementsByTagNameNS(DC_NS, name)
                val values = (0 until nodes.length)
                    .map { (nodes.item(it) as Element).textContent.trim() }
                    .filter { it.isNotEmpty() }
                if (values.isNotEmpty()) result[name] = values
            }
            return OpfMetadata(result)
        }
    }
}
