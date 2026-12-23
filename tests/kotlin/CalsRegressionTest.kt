import net.sf.saxon.s9api.Axis
import net.sf.saxon.s9api.Processor
import net.sf.saxon.s9api.QName
import net.sf.saxon.s9api.SaxonApiException
import net.sf.saxon.s9api.XdmDestination
import net.sf.saxon.s9api.XdmNode
import net.sf.saxon.s9api.XdmNodeKind
import net.sf.saxon.s9api.XsltExecutable
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.StringReader
import java.nio.file.Path
import javax.xml.transform.stream.StreamSource

/** Execute the production module with its shared identity fallback, not a Kotlin model of CALS. */
class CalsRegressionTest {
    private val root = Path.of("").toAbsolutePath()
    private val fixtures = root.resolve("tests/fixtures/cals")
    private val processor = Processor(false)
    private val full = "rm-redundant-cols"
    private val modes =
        listOf("$full-colname", "$full-nameend", "$full-namest") +
            listOf("colname", "nameend", "namest").map { "rm-redundant-small-cols-$it" }
    private val module =
        System.getProperty("cals.module")?.let { Path.of(it).toAbsolutePath() }
            ?: root.resolve("rm-redundant-cols/xsl/rm-redundant-cols.xsl")
    private val executable by lazy { compile(module) }

    private fun compile(
        module: Path,
        trace: String = "",
    ): XsltExecutable =
        processor.newXsltCompiler().compile(
            StreamSource(
                StringReader(
                    """
                    <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xmlns:hub="http://transpect.io/hub">
                      <xsl:import href="${root.resolve("catch-all/xsl/catch-all.xsl").toUri()}"/>
                      <xsl:import href="${module.toUri()}"/>
                      $trace
                    </xsl:stylesheet>
                    """.trimIndent(),
                ),
            ),
        )

    private fun read(fixture: String): XdmNode {
        val file = fixtures.resolve("$fixture.xml").toFile()
        return processor.newDocumentBuilder().build(StreamSource(file))
    }

    private fun run(
        input: XdmNode,
        mode: String,
        stylesheet: XsltExecutable = executable,
        messages: MutableList<String>? = null,
    ): XdmNode =
        stylesheet.load30().run {
            initialMode = QName("http://transpect.io/hub", mode)
            if (messages != null) setMessageHandler { messages.add(it.stringValue) }
            val result = XdmDestination()
            applyTemplates(input, result)
            result.xdmNode
        }

    private fun attributes(node: XdmNode) =
        node.axisIterator(Axis.ATTRIBUTE).asSequence().associate { it.nodeName.clarkName to it.stringValue }

    private fun children(
        node: XdmNode,
        ignoreTableIndent: Boolean,
    ): List<XdmNode> {
        val layout = setOf("informaltable", "tgroup", "thead", "tbody", "tfoot", "row")
        val elementOnly =
            ignoreTableIndent &&
                node.nodeName?.localName in layout &&
                node.nodeName?.namespaceUri?.toString() in setOf("", "http://docbook.org/ns/docbook")
        return node.children().filterNot {
            elementOnly && it.nodeKind == XdmNodeKind.TEXT && it.stringValue.all { c -> c in " \t\r\n" }
        }
    }

    private fun assertTree(
        expected: XdmNode,
        actual: XdmNode,
        path: String,
        ignoreTableIndent: Boolean = true,
    ) {
        assertEquals(expected.nodeKind, actual.nodeKind, "$path node kind")
        assertEquals(expected.nodeName?.clarkName, actual.nodeName?.clarkName, "$path expanded name")
        if (expected.nodeKind !in setOf(XdmNodeKind.DOCUMENT, XdmNodeKind.ELEMENT)) {
            assertEquals(expected.stringValue, actual.stringValue, "$path value")
            return
        }
        assertEquals(attributes(expected), attributes(actual), "$path attributes")
        val left = children(expected, ignoreTableIndent)
        val right = children(actual, ignoreTableIndent)
        assertEquals(left.size, right.size, "$path child count")
        for (i in left.indices) {
            assertTree(left[i], right[i], "$path/${left[i].nodeName?.localName ?: left[i].nodeKind}[${i + 1}]", ignoreTableIndent)
        }
    }

    private data class Case(
        val fixture: String,
        val mode: String,
        val expected: String = "$fixture-expected",
    )

    private val workedCases =
        listOf(
            Case("inventory", "$full-colname"),
            Case("widths", "rm-redundant-small-cols-colname"),
            Case("edge-widths", "rm-redundant-small-cols-nameend", "edge-widths-end-expected"),
            Case("edge-widths", "rm-redundant-small-cols-namest", "edge-widths-start-expected"),
            Case("nested", "$full-colname"),
            Case("ledger", full),
        )

    @Test
    fun workedTables() {
        for ((fixture, mode, expected) in workedCases) {
            assertTree(read(expected), run(read(fixture), mode), "$fixture/$mode")
        }
    }

    @Test
    fun fullTransformationFeedsEachPassIntoTheNext() {
        val trace =
            modes.joinToString("\n") { mode ->
                """
                <xsl:template match="*:tgroup[@xml:id = 'ledger-grid']" mode="hub:$mode">
                  <xsl:message select="concat('$mode:', @cols)"/>
                  <xsl:next-match/>
                </xsl:template>
                """.trimIndent()
            }
        val messages = mutableListOf<String>()
        val result = run(read("ledger"), full, compile(module, trace), messages)
        assertEquals(
            listOf(
                "rm-redundant-cols-colname:8",
                "rm-redundant-cols-nameend:7",
                "rm-redundant-cols-namest:6",
                "rm-redundant-small-cols-colname:5",
                "rm-redundant-small-cols-nameend:4",
                "rm-redundant-small-cols-namest:4",
            ),
            messages,
        )
        assertTree(read("ledger-expected"), result, "ledger/traced full transformation")
    }

    @Test
    fun unchangedTablePreservesEveryNode() {
        val input = read("unchanged")
        for (mode in modes + full) {
            assertTree(input, run(input, mode), "unchanged/$mode", ignoreTableIndent = false)
        }
    }

    @Test
    fun namespaceBoundary() {
        assertTree(read("namespace-boundary-expected"), run(read("namespace-boundary"), full), "namespace boundary")
    }

    @Test
    fun fullTransformationIsIdempotent() {
        for (fixture in listOf("ledger", "inventory", "nested", "unchanged", "namespace-boundary")) {
            val once = run(read(fixture), full)
            assertTree(once, run(once, full), "$fixture/second complete transformation", ignoreTableIndent = false)
        }
    }

    @Test
    fun duplicateColumnNamesAreRejected() {
        for (namespace in listOf("http://docbook.org/ns/docbook", "")) {
            val input =
                processor.newDocumentBuilder().build(
                    StreamSource(
                        StringReader(
                            """
                            <tgroup xmlns="$namespace" cols="3">
                              <colspec colnum="1" colname="a" colwidth="10pt"/>
                              <colspec colnum="2" colname="gap" colwidth="0.5pt"/>
                              <colspec colnum="3" colname="a" colwidth="12pt"/>
                              <tbody><row><entry colname="a">Ambiguous</entry></row></tbody>
                            </tgroup>
                            """.trimIndent(),
                        ),
                    ),
                )
            val error = assertThrows<SaxonApiException>("namespace '$namespace'") { run(input, full) }
            assertEquals("XTTE0570", error.errorCode.localName)
            val message = error.message.orEmpty()
            assertTrue(message.contains("sequence of more than one item") && message.contains("colspec"), message)
        }
    }

    @Test
    fun differentialAgainstPre6WhenSupplied() {
        val path = System.getProperty("cals.pre6")
        assumeTrue(path != null, "Supply -Dcals.pre6=/path/to/pre-6.xsl to compare revisions")
        val before = compile(Path.of(path).toAbsolutePath())
        for ((fixture, mode, expected) in workedCases + Case("unchanged", full, "unchanged")) {
            val input = read(fixture)
            val after = run(input, mode)
            assertTree(read(expected), after, "$fixture/authored oracle")
            assertTree(run(input, mode, before), after, "$fixture/$mode pre-#6 vs current", ignoreTableIndent = false)
        }
    }
}
