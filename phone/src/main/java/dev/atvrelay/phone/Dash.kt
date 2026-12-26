package dev.atvrelay.phone

import java.io.StringReader
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import okhttp3.HttpUrl
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

private fun unsupported(): Nothing = throw BadSource("This DASH presentation needs direct playback.")
private val variable = Regex("""[$](RepresentationID|Bandwidth|Time|Number)(%0[1-9]d)?[$]""")
private val digit = Regex("[0-9]{1,20}")

/** Only decimal substitutions for a template named by the selected representation are allowed.
 * The public URL, credentials and path are never part of the TV's relay request. */
internal data class DashPattern(val base: HttpUrl, val template: String, val fields: List<String>) {
    fun resolve(values: List<String>): HttpUrl {
        if (values.size != fields.size || !values.all { digit.matches(it) }) unsupported()
        var i = 0
        val raw = variable.replace(template) { values[i++] }
        return base.resolve(raw)?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
            ?: unsupported()
    }
}

private fun Element.children(tag: String) = buildList<Element> {
    for (i in 0 until childNodes.length) {
        val n = childNodes.item(i)
        if (n is Element && n.localName == tag) add(n)
    }
}
private fun Element.allTags() = getElementsByTagName("*").let { list ->
    (0 until list.length).map { list.item(it) as Element }
}

/** Static, clear DASH with BaseURL, SegmentList, SegmentBase or a single inherited SegmentTemplate.
 * Timelines and range information stay with Media3. Dynamic/XLink/DRM are never proxied. */
internal fun rewriteDash(xml: String, base: HttpUrl, register: (DashPattern) -> String): String {
    if (xml.length > 2_097_152 || xml.contains("<!DOCTYPE", true) || xml.contains("<!ENTITY", true)) unsupported()
    val builder = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
    }.newDocumentBuilder()
    builder.setEntityResolver { _, _ -> throw BadSource("External XML entities are unsupported.") }
    val doc = builder.parse(InputSource(StringReader(xml)))
    val top = doc.documentElement
    if (top.localName != "MPD" || top.getAttribute("type") !in listOf("", "static")) unsupported()
    val nodes = top.allTags()
    if (nodes.size > 30000) unsupported()
    for (node in nodes + top) {
        if (node.localName in setOf("ContentProtection", "Location", "PatchLocation", "UTCTiming", "ContentSteering")
            || node.hasAttributeNS("http://www.w3.org/1999/xlink", "href")) unsupported()
        var depth = 0
        var cursor: Node? = node
        while (cursor != null) { if (depth++ > 45) unsupported(); cursor = cursor.parentNode }
    }
    val representations = nodes.filter { it.localName == "Representation" }
    if (representations.size !in 1..96) unsupported()
    val pending = mutableListOf<Pair<Element, List<Node>>>()
    var budget = 60000
    for (rep in representations) {
        var resolved = base
        var hasBase = false
        var spec: Element? = null
        val lineage = generateSequence(rep) { it.parentNode as? Element }.toList().asReversed()
        for (element in lineage) {
            val bases = element.children("BaseURL")
            if (bases.size > 1) unsupported()
            bases.firstOrNull()?.let {
                val value = it.textContent.trim()
                if (value.isEmpty() || value.length > 8192) unsupported()
                resolved = resolved.resolve(value)?.takeIf { u ->
                    u.isHttps && u.username.isEmpty() && u.password.isEmpty()
                } ?: unsupported()
                hasBase = true
            }
            for (tag in listOf("SegmentTemplate","SegmentBase","SegmentList")) {
                for (item in element.children(tag)) {
                    if (spec != null) unsupported()
                    spec = item
                }
            }
        }
        fun rewrite(raw: String): String {
            if (raw.length > 8192) unsupported()
            val fields = mutableListOf<String>()
            val source = variable.replace(raw) {
                when (it.groupValues[1]) {
                    "RepresentationID" -> rep.getAttribute("id").takeIf { id ->
                        id.matches(Regex("[A-Za-z0-9_.-]{1,100}")) && id != ".." && id != "."
                    } ?: unsupported()
                    "Bandwidth" -> rep.getAttribute("bandwidth").takeIf(digit::matches) ?: unsupported()
                    else -> { fields += it.value; it.value }
                }
            }
            if (fields.size > 4 || '$' in variable.replace(source, "")) unsupported()
            val pattern = DashPattern(resolved, source, fields)
            pattern.resolve(List(fields.size) { "1" })
            return register(pattern)
        }
        val replacement = mutableListOf<Node>()
        val mode = spec?.localName
        if (mode != "SegmentTemplate" && hasBase && !resolved.encodedPath.endsWith("/")) {
            replacement += doc.createElementNS(top.namespaceURI, "BaseURL").apply {
                textContent = rewrite(resolved.toString())
            }
        }
        if (mode == null && replacement.isEmpty()) unsupported()
        if (spec != null) {
            budget -= spec.getElementsByTagName("*").length + 1
            if (budget < 0) unsupported()
            val copy = spec.cloneNode(true) as Element
            if (mode == "SegmentTemplate" && !copy.hasAttribute("media")) unsupported()
            for (node in copy.allTags() + copy) {
                for (key in listOf("media", "initialization", "sourceURL", "index", "bitstreamSwitching")) {
                    if (node.hasAttribute(key)) node.setAttribute(key,rewrite(node.getAttribute(key)))
                }
            }
            replacement += copy
        }
        pending.add(rep to replacement)
    }
    nodes.filter { it.localName in setOf("BaseURL","SegmentTemplate","SegmentBase","SegmentList") }
        .forEach { it.parentNode.removeChild(it) }
    pending.forEach { (rep, replacements) -> replacements.forEach { rep.appendChild(it) } }
    return StringWriter().also {
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(doc), StreamResult(it))
    }.toString()
}
