import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Runs real Saxon CLI callers; expectations describe the public tab/list/table contracts. */
class CompositionTest {
    private val root = Path.of("").toAbsolutePath()
    private val build = Path.of(System.getProperty("composition.outputDirectory", root.resolve("target").toString()))
    private val source = Path.of(System.getProperty("composition.source", root.toString()))
    private val results = build.resolve("composition-results").also { Files.createDirectories(it) }
    private val fixtures = root.resolve("tests/fixtures")

    private fun dependencies(): Path {
        val commit = "8cc588959ce03dd734228c3c4d0b3ea2c8ecb6b8"
        val dir = build.resolve("dependencies")
        val archive = dir.resolve("xslt-util.zip")
        Files.createDirectories(dir)
        if (!Files.exists(archive)) {
            val request =
                HttpRequest
                    .newBuilder(URI("https://codeload.github.com/transpect/xslt-util/zip/$commit"))
                    .timeout(Duration.ofSeconds(120))
                    .build()
            val response =
                HttpClient
                    .newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build()
                    .send(request, HttpResponse.BodyHandlers.ofByteArray())
            check(response.statusCode() == 200) { "xslt-util download: ${response.statusCode()}" }
            Files.write(archive, response.body())
        }
        val digest =
            MessageDigest
                .getInstance("SHA-256")
                .digest(Files.readAllBytes(archive))
                .joinToString("") { "%02x".format(it) }
        check(digest == "44f52bb2ea387a027e2210044a1a0c2d10234edd8e43f1f8bc6a4f71148a3130")
        ZipInputStream(Files.newInputStream(archive)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val output = dir.resolve(entry.name).normalize()
                check(output.startsWith(dir))
                if (entry.isDirectory) {
                    Files.createDirectories(output)
                } else {
                    Files.createDirectories(output.parent)
                    Files.newOutputStream(output).use { zip.copyTo(it) }
                }
            }
        }
        return dir.resolve("xslt-util-$commit")
    }

    private fun run(
        name: String,
        stylesheet: Path,
        compileOnly: Boolean = false,
        input: String = "tabs.xml",
        initialMode: String? = "{http://transpect.io/hub}tabs-to-indent",
        inputPath: Path = fixtures.resolve(input),
        parameters: List<String> = emptyList(),
        excludeTableNormalization: Boolean = false,
    ): Pair<Int, Path> {
        val catalog = results.resolve("$name-catalog.xml")
        val blockedNormalization =
            if (excludeTableNormalization) {
                val missing = results.resolve("absent-calstable-normalization").toUri()
                listOf("call-normalize.xsl", "normalize.xsl", "normalize-colnames.xsl").joinToString("\n") { file ->
                    """  <uri name="http://transpect.io/xslt-util/calstable/xsl/$file" uri="$missing/$file"/>"""
                } + "\n"
            } else {
                ""
            }
        Files.writeString(
            catalog,
            """
            <catalog xmlns="urn:oasis:names:tc:entity:xmlns:xml:catalog">
            $blockedNormalization  <rewriteURI uriStartString="http://transpect.io/evolve-hub/" rewritePrefix="${source.toUri()}/"/>
              <rewriteURI uriStartString="http://transpect.io/xslt-util/" rewritePrefix="${dependencies().toUri()}/"/>
            </catalog>
            """.trimIndent(),
        )
        val output = results.resolve("$name.xml")
        val command =
            mutableListOf(
                Path.of(System.getProperty("java.home"), "bin/java").toString(),
                "-Xmx512m",
                "-XX:ActiveProcessorCount=3",
                "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                "net.sf.saxon.Transform",
                "-catalog:$catalog",
                "-xsl:$stylesheet",
            )
        if (compileOnly) {
            command += "-nogo"
        } else {
            command +=
                listOf(
                    "-s:$inputPath",
                    "-o:$output",
                )
        }
        if (!compileOnly && initialMode != null) command += "-im:$initialMode"
        command += parameters
        Files.writeString(results.resolve("$name-command.txt"), command.joinToString("\n"))
        val process =
            ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(results.resolve("$name.log").toFile())
                .start()
        val completed = process.waitFor(30, TimeUnit.SECONDS)
        if (!completed) process.destroyForcibly()
        check(completed) { "$name exceeded 30 seconds" }
        return process.exitValue() to output
    }

    private fun caller(kind: String): Path {
        val caller = results.resolve("caller-$kind.xsl")
        Files.writeString(
            caller,
            """
            <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
              xmlns:hub="http://transpect.io/hub" xmlns:dbk="http://docbook.org/ns/docbook"
              exclude-result-prefixes="hub dbk">
              <xsl:import href="http://transpect.io/evolve-hub/xsl/evolve-hub.xsl"/>
              <xsl:import href="http://transpect.io/evolve-hub/lists-by-$kind/xsl/lists-main.xsl"/>
              <xsl:template match="dbk:tab" mode="hub:tabs-to-indent" priority="50">
                <xsl:message>composition-test: next-match reached</xsl:message>
                <xsl:next-match>
                  <xsl:with-param name="remove-nodes" select="if (../@xml:id = 'internal') then . else ()" tunnel="yes"/>
                </xsl:next-match>
              </xsl:template>
            </xsl:stylesheet>
            """.trimIndent(),
        )
        return caller
    }

    private fun checkContract(
        name: String,
        stylesheet: Path,
    ): Path {
        val (exit, output) = run(name, stylesheet)
        assertEquals(0, exit, Files.readString(results.resolve("$name.log")))
        assertTrue(Files.readString(results.resolve("$name.log")).contains("composition-test: next-match reached"))
        val factory = DocumentBuilderFactory.newInstance().also { it.isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(output.toFile())
        val elements = document.getElementsByTagNameNS("http://docbook.org/ns/docbook", "*")

        fun element(id: String): Element =
            (0 until elements.length)
                .map { elements.item(it) as Element }
                .single { it.getAttributeNS("http://www.w3.org/XML/1998/namespace", "id") == id }

        fun count(
            id: String,
            name: String,
        ) = element(id).getElementsByTagNameNS("http://docbook.org/ns/docbook", name).length
        // One point = 20 twips. These worked values reject duplicate tab processing.
        assertEquals("400", element("numbered").getAttribute("margin-left"))
        assertEquals("-400", element("numbered").getAttribute("text-indent"))
        assertEquals(1, count("numbered", "phrase"))
        assertEquals(
            "hub:identifier",
            (element("numbered").getElementsByTagNameNS("http://docbook.org/ns/docbook", "phrase").item(0) as Element).getAttribute("role"),
        )
        assertEquals(1, count("nested", "phrase"))
        assertEquals("360", element("styled").getAttribute("margin-left"))
        assertEquals("-180", element("styled").getAttribute("text-indent"))
        assertEquals(1, count("leading", "tab"))
        assertEquals(1, count("trailing", "tab"))
        // The caller tunnels removal of this specific tab through next-match.
        // A missing standalone tabs dependency would leave it in the output.
        assertEquals(0, count("internal", "tab"))
        assertEquals(1, count("equation", "tab"))
        assertEquals(0, count("equation", "phrase"))
        assertEquals("240", element("float").getAttribute("margin-left"))
        assertTrue(element("scope").textContent.contains("Note item"))
        return output
    }

    @Test
    fun combinedTabContract() {
        checkContract("combined", fixtures.resolve("caller-combined.xsl"))
        assertFalse(Files.readString(results.resolve("combined.log")).contains("SXWN9019"), "Combined graph duplicates a module")
    }

    @Test
    fun combinedMatchesFrozenBytes() {
        val (exit, output) = run("frozen", fixtures.resolve("caller-frozen.xsl"), input = "frozen-input.xml")
        assertEquals(0, exit, Files.readString(results.resolve("frozen.log")))
        assertArrayEquals(Files.readAllBytes(fixtures.resolve("expected-frozen.xml")), Files.readAllBytes(output))
    }

    @Test
    fun standaloneCallersKeepDependenciesAndNextMatch() {
        for (kind in listOf("indent", "role")) {
            val output = checkContract("standalone-$kind", caller(kind))
            assertArrayEquals(Files.readAllBytes(fixtures.resolve("expected-$kind.xml")), Files.readAllBytes(output))
        }
    }

    @Test
    fun rawModulesStillRequireCallerContext() {
        for (kind in listOf("indent", "role")) {
            val (exit, _) = run("raw-$kind", source.resolve("lists-by-$kind/xsl/lists-main.xsl"), true)
            assertFalse(exit == 0, "Raw $kind unexpectedly became an independent application")
            val log = Files.readString(results.resolve("raw-$kind.log"))
            assertTrue(log.contains("XPST0008") || log.contains("XPST0017"), log)
        }
    }

    private fun cleanHubRun(
        name: String,
        input: String,
        remove: Boolean = false,
    ): org.w3c.dom.Document {
        val (exit, output) =
            run(
                name,
                fixtures.resolve("caller-clean-hub.xsl"),
                input = input,
                initialMode = null,
                parameters = listOf("debug=no", "remove-srcpaths=${if (remove) "yes" else "no"}"),
            )
        assertEquals(0, exit, Files.readString(results.resolve("$name.log")))
        assertEquals("", Files.readString(results.resolve("$name.log")))
        return DocumentBuilderFactory
            .newInstance()
            .also { it.isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(output.toFile())
    }

    private fun elements(document: org.w3c.dom.Document): List<Element> {
        val nodes = document.getElementsByTagNameNS("http://docbook.org/ns/docbook", "*")
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun cleanHubWitness() {
        val document = cleanHubRun("clean-hub-witness", "clean-hub-witness.xml")
        val link = elements(document).single { it.localName == "link" }
        assertEquals("#fn1", link.getAttributeNS("http://www.w3.org/1999/xlink", "href"))
        assertEquals("FootnoteReference", link.getAttribute("role"))
        assertEquals("1", link.textContent)
        val phrase = link.getElementsByTagNameNS("http://docbook.org/ns/docbook", "phrase").item(0) as Element?
        assertEquals("file:/synthetic/document.xml?xpath=/document/para[1]/run[2]", phrase?.getAttribute("srcpath"))
        // The link already applies superscript: the location carrier must not apply it again.
        assertEquals("", phrase?.getAttribute("role"))
        assertEquals(
            listOf("Before 1 after.", "Synthetic note."),
            elements(document).filter { it.localName == "para" }.map { it.textContent },
        )
    }

    @Test
    fun cleanHubSourceLocations() {
        val input =
            DocumentBuilderFactory
                .newInstance()
                .also {
                    it.isNamespaceAware = true
                }.newDocumentBuilder()
                .parse(fixtures.resolve("clean-hub-locations.xml").toFile())
        val actual = cleanHubRun("clean-hub-locations", "clean-hub-locations.xml")

        // Exact lexical paths, occurrence counts and owning elements must survive, even when nested or repeated.
        fun locations(document: org.w3c.dom.Document) =
            elements(
                document,
            ).filter { it.hasAttribute("srcpath") }.map { it.localName to it.getAttribute("srcpath") }
        assertEquals(locations(input), locations(actual))
        val locatedPhrases = elements(actual).filter { it.localName == "phrase" && it.hasAttribute("srcpath") }
        assertEquals(listOf("Different"), locatedPhrases.map { it.getAttribute("role") }.filter { it.isNotEmpty() })
        assertTrue(locatedPhrases.none { it.hasAttributeNS("http://www.w3.org/1996/css", "vertical-align") })

        fun authored(document: org.w3c.dom.Document) =
            elements(document).filter { it.localName == "para" }.map {
                it.getAttributeNS("http://www.w3.org/XML/1998/namespace", "id") to
                    it.textContent
            }
        assertEquals(authored(input), authored(actual))

        fun links(document: org.w3c.dom.Document) =
            elements(document)
                .filter {
                    it.localName == "link"
                }.map { Triple(it.getAttributeNS("http://www.w3.org/1999/xlink", "href"), it.getAttribute("role"), it.textContent) }
        assertEquals(links(input), links(actual))
        val noLocation = elements(actual).single { it.getAttributeNS("http://www.w3.org/XML/1998/namespace", "id") == "no-location" }
        assertEquals(0, noLocation.getElementsByTagNameNS("http://docbook.org/ns/docbook", "phrase").length)
    }

    @Test
    fun cleanHubRemoveSourcePaths() {
        val actual = cleanHubRun("clean-hub-remove-paths", "clean-hub-locations.xml", remove = true)
        assertTrue(elements(actual).none { it.hasAttribute("srcpath") })
        // Explicit path removal still dissolves redundant wrappers; different formatting must survive.
        val phrases = elements(actual).filter { it.localName == "phrase" }
        assertEquals(1, phrases.size)
        assertEquals("Different", phrases.single().getAttribute("role"))
        assertEquals("bold", phrases.single().textContent)
        assertEquals(8, elements(actual).count { it.localName == "link" })
    }

    private fun markerRun(
        name: String,
        policy: String? = null,
        extra: List<String> = emptyList(),
    ): Pair<Int, Path> =
        run(
            name,
            fixtures.resolve(if (policy == null) "caller-list-markers.xsl" else "caller-list-parameter-map.xsl"),
            input = "list-markers.xml",
            initialMode = null,
            parameters = (policy?.let { listOf("policy=$it") } ?: emptyList()) + extra,
        )

    @Test
    fun listMarkerDefaultTree() {
        for (stage in listOf("tabs", "lists")) {
            val name = "markers-default-$stage"
            val (exit, output) = markerRun(name, extra = listOf("stage=$stage"))
            val log = Files.readString(results.resolve("$name.log"))
            assertEquals(0, exit, log)
            assertEquals("", log, "The combined list graph must remain diagnostic-free")
            assertArrayEquals(Files.readAllBytes(fixtures.resolve("expected-markers-default-$stage.xml")), Files.readAllBytes(output))
        }
    }

    @Test
    fun listMarkerExplicitPolicies() {
        for (policy in listOf("default", "baseline")) {
            for (stage in listOf("tabs", "lists")) {
                val name = "markers-explicit-$policy-$stage"
                val (exit, output) = markerRun(name, Files.readString(fixtures.resolve("mark-regex-$policy.txt")), listOf("stage=$stage"))
                val log = Files.readString(results.resolve("$name.log"))
                assertEquals(0, exit, log)
                assertEquals("", log, "The combined list graph must remain diagnostic-free")
                assertArrayEquals(Files.readAllBytes(fixtures.resolve("expected-markers-$policy-$stage.xml")), Files.readAllBytes(output))
            }
        }
    }

    @Test
    fun listMarkerParameterTypingAndPrecedence() {
        val baseline = Files.readString(fixtures.resolve("mark-regex-baseline.txt"))
        val (exit, _) = markerRun("markers-wrong-type", baseline, listOf("value-kind=sequence"))
        assertFalse(exit == 0, "mark-regex must reject a sequence instead of xs:string")
        assertTrue(Files.readString(results.resolve("markers-wrong-type.log")).contains("XPTY0004"))
        val caller = results.resolve("markers-import-precedence.xsl")
        Files.writeString(
            caller,
            """
            <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
              xmlns:xs="http://www.w3.org/2001/XMLSchema">
              <xsl:import href="${fixtures.resolve("caller-list-markers.xsl").toUri()}"/>
              <xsl:param name="mark-regex" as="xs:string" select="'NEVER'"/>
            </xsl:stylesheet>
            """.trimIndent(),
        )
        val (overrideExit, output) = markerRun("markers-import-precedence", baseline, listOf("caller=${caller.toUri()}"))
        assertEquals(0, overrideExit, Files.readString(results.resolve("markers-import-precedence.log")))
        assertArrayEquals(Files.readAllBytes(fixtures.resolve("expected-markers-baseline-tabs.xml")), Files.readAllBytes(output))
    }

    @Test
    fun listMarkerDiagnostics() {
        for (policy in listOf("default", "baseline")) {
            val name = "markers-diagnostics-$policy"
            val (exit, output) =
                markerRun(name, Files.readString(fixtures.resolve("mark-regex-$policy.txt")), listOf("caller=caller-list-diagnostics.xsl"))
            assertEquals(0, exit, Files.readString(results.resolve("$name.log")))
            assertEquals(
                "\n          Cannot determine type of ordered list. Markers (separator is ','): Some prose\n",
                Files.readString(results.resolve("$name.log")),
            )
            assertArrayEquals(Files.readAllBytes(fixtures.resolve("expected-list-diagnostics.xml")), Files.readAllBytes(output))
        }
    }

    @Test
    fun listMarkerStandaloneImportPrecedence() {
        for (kind in listOf("indent", "role")) {
            val caller = results.resolve("markers-standalone-$kind.xsl")
            Files.writeString(
                caller,
                """
                <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                  <xsl:import href="${fixtures.resolve("caller-list-markers.xsl").toUri()}"/>
                  <xsl:import href="http://transpect.io/evolve-hub/lists-by-$kind/xsl/lists-main.xsl"/>
                </xsl:stylesheet>
                """.trimIndent(),
            )
            val name = "markers-standalone-$kind"
            val (exit, output) =
                markerRun(name, Files.readString(fixtures.resolve("mark-regex-baseline.txt")), listOf("caller=${caller.toUri()}"))
            assertEquals(0, exit, Files.readString(results.resolve("$name.log")))
            assertArrayEquals(Files.readAllBytes(fixtures.resolve("expected-markers-baseline-tabs.xml")), Files.readAllBytes(output))
        }
    }

    private fun tableResult(
        name: String,
        fixture: String,
    ): org.w3c.dom.Document {
        val (exit, output) = run(name, fixtures.resolve("caller-table.xsl"), input = fixture, initialMode = null)
        assertEquals(0, exit, Files.readString(results.resolve("$name.log")))
        return DocumentBuilderFactory
            .newInstance()
            .also { it.isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(output.toFile())
    }

    @Test
    fun tableSpanWithoutRemoval() {
        val document = tableResult("table-span", "table-span-without-removal.xml")
        val span = document.getElementsByTagNameNS("http://docbook.org/ns/docbook", "spanspec")
        assertEquals(1, span.length)
        val element = span.item(0) as Element
        assertEquals("wide", element.getAttribute("spanname"))
        assertEquals("c1", element.getAttribute("namest"))
        assertEquals("c2", element.getAttribute("nameend"))
        val entries = document.getElementsByTagNameNS("http://docbook.org/ns/docbook", "entry")
        assertEquals(3, entries.length)
        assertEquals("Span ι", entries.item(0).textContent)
        assertEquals("c1", (entries.item(0) as Element).getAttribute("namest"))
        assertEquals("c2", (entries.item(0) as Element).getAttribute("nameend"))
    }

    @Test
    fun tinyPointColumn() {
        val document = tableResult("tiny-point", "tiny-pt-column.xml")
        val group = document.getElementsByTagNameNS("http://docbook.org/ns/docbook", "tgroup").item(0) as Element
        assertEquals("2", group.getAttribute("cols"))
        val columns = document.getElementsByTagNameNS("http://docbook.org/ns/docbook", "colspec")
        assertEquals(2, columns.length)
        assertEquals("10.5pt", (columns.item(0) as Element).getAttribute("colwidth"))
        assertEquals("c2", (columns.item(1) as Element).getAttribute("colname"))
        val entries = document.getElementsByTagNameNS("http://docbook.org/ns/docbook", "entry")
        assertEquals(2, entries.length)
        assertEquals("Left κ", entries.item(0).textContent)
        assertEquals("Right λ", entries.item(1).textContent)
        assertEquals("c1", (entries.item(0) as Element).getAttribute("colname"))
        assertEquals("c2", (entries.item(1) as Element).getAttribute("colname"))
    }

    private fun tableModes(
        namespace: String,
        spellings: Map<String, String>,
    ) {
        for ((spelling, prefix) in spellings) {
            for (small in listOf(false, true)) {
                for (edge in listOf("colname", "namest", "nameend")) {
                    val mode = "rm-redundant-${if (small) "small-" else ""}cols-$edge"
                    val name = "table-modes-$spelling-$mode"
                    val start = if (edge == "namest") "c2" else "c1"
                    val end = if (edge == "nameend") "c2" else "c3"
                    val input = results.resolve("$name-input.xml")
                    Files.writeString(
                        input,
                        """
                        <${prefix}hub ${if (prefix.isEmpty()) "xmlns" else "xmlns:${prefix.dropLast(1)}"}="$namespace">
                          <${prefix}informaltable><${prefix}tgroup cols="3">
                            <${prefix}colspec colnum="1" colname="c1" colwidth="10pt"/>
                            <${prefix}colspec colnum="2" colname="c2" colwidth="0.5pt"/>
                            <${prefix}colspec colnum="3" colname="c3"/>
                            <${prefix}spanspec spanname="wide" namest="$start" nameend="$end"/>
                            <${prefix}tbody><${prefix}row><${prefix}entry colname="c1">Left</${prefix}entry>
                            <${prefix}entry colname="c3">Right</${prefix}entry></${prefix}row>
                            <${prefix}row><${prefix}entry namest="$start" nameend="$end">Span</${prefix}entry></${prefix}row></${prefix}tbody>
                          </${prefix}tgroup></${prefix}informaltable>
                        </${prefix}hub>
                        """.trimIndent(),
                    )
                    val caller = results.resolve("$name-caller.xsl")
                    Files.writeString(
                        caller,
                        Files.readString(fixtures.resolve("caller-table.xsl")).replace("rm-redundant-small-cols-colname", mode),
                    )
                    val (exit, output) = run(name, caller, initialMode = null, inputPath = input)
                    assertEquals(0, exit, Files.readString(results.resolve("$name.log")))
                    val document =
                        DocumentBuilderFactory.newInstance().also { it.isNamespaceAware = true }.newDocumentBuilder().parse(
                            output.toFile(),
                        )
                    val group = document.getElementsByTagNameNS(namespace.ifEmpty { null }, "tgroup").item(0) as Element
                    assertEquals("2", group.getAttribute("cols"), name)
                    val columns = group.getElementsByTagNameNS(namespace.ifEmpty { null }, "colspec")
                    assertEquals(2, columns.length, name)
                    assertEquals(if (edge == "namest") "10pt" else "10.5pt", (columns.item(0) as Element).getAttribute("colwidth"), name)
                    // A missing authored width stays absent; it must not become NaN or an empty attribute.
                    assertFalse((columns.item(1) as Element).hasAttribute("colwidth"), name)
                    val entries = group.getElementsByTagNameNS(namespace.ifEmpty { null }, "entry")
                    assertEquals(listOf("Left", "Right", "Span"), (0 until entries.length).map { entries.item(it).textContent }, name)
                    assertEquals("c1", (entries.item(0) as Element).getAttribute("colname"), name)
                    assertEquals("c2", (entries.item(1) as Element).getAttribute("colname"), name)
                    val spans = group.getElementsByTagNameNS(namespace.ifEmpty { null }, "spanspec")
                    assertEquals(if (edge == "colname") 1 else 0, spans.length, name)
                    if (edge == "colname") {
                        assertEquals("c1", (spans.item(0) as Element).getAttribute("namest"), name)
                        assertEquals("c2", (spans.item(0) as Element).getAttribute("nameend"), name)
                    } else {
                        assertEquals(if (edge == "namest") "c2" else "c1", (entries.item(2) as Element).getAttribute("colname"), name)
                    }
                }
            }
        }
    }

    @Test
    fun titleIdentifierOwnership() {
        val name = "title-ownership"
        val (exit, output) =
            run(
                name,
                source.resolve("xsl/evolve-hub.xsl"),
                input = "$name.xml",
                initialMode = "{http://transpect.io/hub}identifiers",
                parameters = listOf("create-caption-numtext-separator=yes"),
            )
        assertEquals(0, exit, Files.readString(results.resolve("$name.log")))
        val factory = DocumentBuilderFactory.newInstance().also { it.isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(output.toFile())
        val docbook = "http://docbook.org/ns/docbook"
        val xml = "http://www.w3.org/XML/1998/namespace"
        val elements = document.getElementsByTagNameNS(docbook, "*")

        fun element(id: String): Element =
            (0 until elements.length)
                .map { elements.item(it) as Element }
                .single { it.getAttributeNS(xml, "id") == id }

        fun phrases(
            id: String,
            role: String = "hub:identifier",
        ): List<String> {
            val nodes = element(id).getElementsByTagNameNS(docbook, "phrase")
            return (0 until nodes.length)
                .map { nodes.item(it) as Element }
                .filter { it.getAttribute("role") == role }
                .map { it.textContent }
        }

        for ((id, text) in mapOf(
            "literal-chapter" to "2",
            "literal-preface" to "III",
            "literal-section" to "A.",
            "literal-bibliography" to "1",
            "literal-figure" to "A. study",
            "leading-tab" to "Overview",
        )) {
            assertEquals(emptyList<String>(), phrases(id), id)
            assertEquals(text, element(id).textContent, id)
        }
        assertEquals(1, element("leading-tab").getElementsByTagNameNS(docbook, "tab").length)
        assertEquals(listOf("3.1"), phrases("linked-heading"))
        assertEquals(listOf("3.2"), phrases("authored-heading"))
        assertEquals(listOf("Schedule"), phrases("linked-caption"))
        for ((id, text) in mapOf("heading-link" to "3.1", "caption-link" to "Schedule")) {
            assertEquals("link", element(id).localName)
            assertEquals("literal-section", element(id).getAttribute("linkend"))
            assertEquals(text, element(id).textContent)
        }
        assertEquals(listOf("4."), phrases("list-control"))
        assertEquals(listOf("5."), phrases("note-control"))
        assertEquals(listOf("6"), phrases("appendix-control"))
        assertEquals(listOf("12"), phrases("caption-control"))
        assertEquals(listOf(":"), phrases("caption-control", "hub:caption-numtext-separator"))
        assertEquals("Figure 12: Map", element("caption-control").textContent)
    }

    @Test
    fun noNamespaceTableModes() {
        tableModes("", mapOf("unqualified" to ""))
    }

    @Test
    fun namespacedTableModes() {
        tableModes("http://docbook.org/ns/docbook", mapOf("default-docbook" to "", "prefixed-docbook" to "d:"))
    }

    @Test
    fun tableNamespaceBoundary() {
        val document = tableResult("table-namespace-boundary", "table-namespace-boundary.xml")
        val foreign = "urn:test:table"
        val docbook = "http://docbook.org/ns/docbook"
        val foreignGroup = document.getElementsByTagNameNS(foreign, "tgroup").item(0) as Element
        assertEquals("3", foreignGroup.getAttribute("cols"), "An unrelated tgroup must not be rewritten")
        val foreignColumns = foreignGroup.getElementsByTagNameNS(foreign, "colspec")
        assertEquals(3, foreignColumns.length)
        assertEquals("0.5pt", (foreignColumns.item(1) as Element).getAttribute("colwidth"))
        val foreignEntries = foreignGroup.getElementsByTagNameNS(foreign, "entry")
        assertEquals("c3", (foreignEntries.item(1) as Element).getAttribute("colname"))

        val docbookGroup = document.getElementsByTagNameNS(docbook, "tgroup").item(0) as Element
        assertEquals("2", docbookGroup.getAttribute("cols"), "Foreign lookalikes must not participate in CALS lookups")
        val docbookColumns = docbookGroup.getElementsByTagNameNS(docbook, "colspec")
        assertEquals(2, docbookColumns.length)
        assertEquals("10.5pt", (docbookColumns.item(0) as Element).getAttribute("colwidth"))
        val docbookEntries = docbookGroup.getElementsByTagNameNS(docbook, "entry")
        assertEquals("c2", (docbookEntries.item(1) as Element).getAttribute("colname"))
        val decoyColumn = docbookGroup.getElementsByTagNameNS(foreign, "colspec").item(0) as Element
        assertEquals("c1", decoyColumn.getAttribute("colname"))
        val decoyEntry = docbookGroup.getElementsByTagNameNS(foreign, "entry").item(0) as Element
        assertEquals("c2", decoyEntry.getAttribute("colname"))
        assertEquals("Foreign content", decoyEntry.textContent)
    }

    private fun assertFourColumnThirteenCellTable(
        table: Element,
        prefix: String,
        label: String,
    ) {
        val docbook = "http://docbook.org/ns/docbook"
        val xml = "http://www.w3.org/XML/1998/namespace"
        val group = table.getElementsByTagNameNS(docbook, "tgroup").item(0) as Element
        assertEquals("4", group.getAttribute("cols"), "$label cols")
        val colspecs = group.getElementsByTagNameNS(docbook, "colspec")
        assertEquals(4, colspecs.length, "$label colspec count")
        val colIndex =
            (0 until colspecs.length).associate { idx ->
                val spec = colspecs.item(idx) as Element
                spec.getAttribute("colname") to idx
            }

        val entries = group.getElementsByTagNameNS(docbook, "entry")
        val entryList = (0 until entries.length).map { entries.item(it) as Element }
        assertEquals(13, entryList.size, "$label entry count")
        assertTrue(entryList.none { it.textContent.trim().isEmpty() }, "$label must not add empty placeholder cells")
        assertTrue(entryList.none { it.hasAttribute("linkend") }, "$label must not emit normalization linkend")
        assertTrue(
            entryList.none { it.getAttributeNS(xml, "id").startsWith("calstable_") },
            "$label must not emit generated normalization xml:id",
        )
        val expectedTexts =
            listOf(
                "HeadWide",
                "HeadThree",
                "HeadFour",
                "Tall",
                "Plain",
                "Block",
                "Middle",
                "Left",
                "Deep",
                "Third",
                "Fourth",
                "Last",
                "Wide",
            ).map { "$prefix$it" }
        assertEquals(expectedTexts, entryList.map { it.textContent.trim() }, "$label cell texts")

        val rows = group.getElementsByTagNameNS(docbook, "row")
        assertEquals(5, rows.length, "$label row count")
        val grid = Array(5) { arrayOfNulls<String>(4) }
        for (r in 0 until rows.length) {
            val rowEntries = (rows.item(r) as Element).getElementsByTagNameNS(docbook, "entry")
            var cursor = 0
            for (i in 0 until rowEntries.length) {
                val entry = rowEntries.item(i) as Element
                while (cursor < 4 && grid[r][cursor] != null) cursor++
                val startCol =
                    when {
                        entry.hasAttribute("namest") -> colIndex.getValue(entry.getAttribute("namest"))
                        entry.hasAttribute("colname") -> colIndex.getValue(entry.getAttribute("colname"))
                        else -> cursor
                    }
                val endCol =
                    if (entry.hasAttribute("nameend")) {
                        colIndex.getValue(entry.getAttribute("nameend"))
                    } else {
                        startCol
                    }
                val moreRows = entry.getAttribute("morerows").toIntOrNull() ?: 0
                assertTrue(endCol < 4 && r + moreRows < 5, "$label cell ${entry.textContent} exceeds 5x4 grid")
                for (rr in r..(r + moreRows)) {
                    for (cc in startCol..endCol) {
                        assertEquals(null, grid[rr][cc], "$label overlap at ($rr, $cc)")
                        grid[rr][cc] = entry.textContent.trim()
                    }
                }
                cursor = endCol + 1
            }
        }
        for (r in 0 until 5) {
            for (c in 0 until 4) {
                assertTrue(grid[r][c] != null, "$label unfilled grid slot ($r, $c)")
            }
        }
        assertEquals("${prefix}HeadWide", grid[0][0])
        assertEquals("${prefix}HeadWide", grid[0][1])
        assertEquals("${prefix}HeadThree", grid[0][2])
        assertEquals("${prefix}HeadFour", grid[0][3])
        assertEquals("${prefix}Tall", grid[2][0])
        assertEquals("${prefix}Middle", grid[2][1])
        assertEquals("${prefix}Block", grid[2][2])
        assertEquals("${prefix}Block", grid[2][3])
        assertEquals("${prefix}Last", grid[4][0])
        assertEquals("${prefix}Deep", grid[4][1])
        assertEquals("${prefix}Wide", grid[4][2])
        assertEquals("${prefix}Wide", grid[4][3])
    }

    @Test
    fun spanningTableWithoutNormalization() {
        val docbook = "http://docbook.org/ns/docbook"
        val runs =
            listOf(
                Triple("spanning-table-hub-ids", fixtures.resolve("caller-table-default-mode.xsl"), "{http://transpect.io/hub}ids"),
                Triple("spanning-table-default-mode", source.resolve("xsl/evolve-hub.xsl"), null),
            )
        for ((name, stylesheet, mode) in runs) {
            val (exit, output) =
                run(
                    name,
                    stylesheet,
                    input = "spanning-table-default-mode.xml",
                    initialMode = mode,
                    parameters = listOf("debug=no"),
                    excludeTableNormalization = true,
                )
            val log = Files.readString(results.resolve("$name.log"))
            assertEquals(0, exit, log)
            assertEquals("", log, "$name must compile and run without diagnostics or normalization imports")
            val document =
                DocumentBuilderFactory
                    .newInstance()
                    .also { it.isNamespaceAware = true }
                    .newDocumentBuilder()
                    .parse(output.toFile())
            val tables = elements(document).filter { it.localName == "informaltable" }
            assertEquals(2, tables.size, name)
            assertFourColumnThirteenCellTable(tables[0], "List", "$name/list-table")
            assertFourColumnThirteenCellTable(tables[1], "Body", "$name/body-table")

            val fullText = document.documentElement.textContent
            for (marker in listOf(
                "OpeningPara stands before the list.",
                "OuterTermOne",
                "InnerTermOne",
                "InnerTermTwo",
                "OuterTermTwo",
                "MiddlePara stands between list and normal table.",
                "ClosingPara ends the chapter.",
            )) {
                assertTrue(fullText.contains(marker), "$name missing $marker")
            }
            val terms = elements(document).filter { it.localName == "term" }.map { it.textContent.trim() }
            assertEquals(listOf("OuterTermOne", "InnerTermOne", "InnerTermTwo", "OuterTermTwo"), terms, "$name terms")
            assertEquals("listitem", (tables[0].parentNode as Element).localName, "$name list-table parent")
            assertEquals("hub", (tables[1].parentNode as Element).localName, "$name body-table parent")
            val outerVars = elements(document).filter { it.localName == "variablelist" }
            val expectedLists = if (mode == null) 2 else 1
            assertEquals(expectedLists, outerVars.size, "$name variablelist count")
            val captionCheck = elements(document).filter { it.namespaceURI == docbook && it.localName == "entry" }
            assertEquals(26, captionCheck.size, "$name total entry count")
        }
    }

    @Test
    fun joinEntireTablesWithoutNormalization() {
        val input = results.resolve("join-entire-tables-input.xml")
        Files.writeString(
            input,
            """
            <hub xmlns="http://docbook.org/ns/docbook" version="5.1-variant le-tex_Hub-1.2">
              <informaltable role="tbl_-_SPLIT">
                <tgroup cols="3">
                  <colspec colnum="1" colname="c1" colwidth="60pt"/>
                  <colspec colnum="2" colname="c2" colwidth="60pt"/>
                  <colspec colnum="3" colname="c3" colwidth="60pt"/>
                  <tbody>
                    <row>
                      <entry namest="c1" nameend="c2"><para>SpanHead</para></entry>
                      <entry colname="c3"><para>TopRight</para></entry>
                    </row>
                  </tbody>
                </tgroup>
              </informaltable>
              <informaltable role="tbl">
                <tgroup cols="3">
                  <colspec colnum="1" colname="c1" colwidth="60pt"/>
                  <colspec colnum="2" colname="c2" colwidth="60pt"/>
                  <colspec colnum="3" colname="c3" colwidth="60pt"/>
                  <tbody>
                    <row>
                      <entry colname="c1"><para>BottomLeft</para></entry>
                      <entry colname="c2"><para>BottomMid</para></entry>
                      <entry colname="c3"><para>BottomRight</para></entry>
                    </row>
                  </tbody>
                </tgroup>
              </informaltable>
            </hub>
            """.trimIndent(),
        )
        val (exit, output) =
            run(
                "join-entire-tables",
                source.resolve("xsl/evolve-hub.xsl"),
                initialMode = "{http://transpect.io/hub}join-tables",
                inputPath = input,
                parameters = listOf("debug=no", "join-entire-tables=yes"),
                excludeTableNormalization = true,
            )
        val log = Files.readString(results.resolve("join-entire-tables.log"))
        assertEquals(0, exit, log)
        val document =
            DocumentBuilderFactory
                .newInstance()
                .also { it.isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(output.toFile())
        val tables = elements(document).filter { it.localName == "informaltable" }
        assertEquals(1, tables.size, "Split tables must merge into one informaltable")
        val entries = elements(document).filter { it.localName == "entry" }
        assertEquals(listOf("SpanHead", "TopRight", "BottomLeft", "BottomMid", "BottomRight"), entries.map { it.textContent.trim() })
        assertTrue(entries.none { it.hasAttribute("linkend") }, "Merged table must not add normalization placeholders")
    }
}
