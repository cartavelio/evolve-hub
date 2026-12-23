# evolve-hub

XSLT Library to detect and tag headlines, lists, tables and figures

The combined `xsl/evolve-hub.xsl` entry imports the list bodies in
`lists-by-indent/xsl/lists-core.xsl` and `lists-by-role/xsl/lists-core.xsl`.
The original `lists-main.xsl` entry points retain their standalone dependency
order. Applications importing a standalone list module still supply shared
evolve functions and variables; these modules are not independent applications.

The composition regressions run XSLT 2.0 stylesheets with Saxon HE 12.10 on
Java 17. The Maven wrapper builds only the Kotlin/JVM test harness; it does not
rewrite stylesheets or package a replacement XSLT runtime. The first run fetches
Maven dependencies and a checksum-verified public `transpect/xslt-util` archive.
Subsequent runs reuse the verified archive. No private documents or fonts are
needed.

The following command runs the local regression suite and checks Kotlin formatting.

```sh
./mvnw --batch-mode --no-transfer-progress verify
```

GitHub Actions also runs the [CALS differential comparison](tests/fixtures/cals/README.md#differential-comparison).
Follow the linked instructions to include it locally.

For focused execution and Kotlin formatting:

```sh
./mvnw -Dtest=CompositionTest#combinedTabContract test
./mvnw ktlint:format
```

Commands, diagnostics and XML outputs are retained under
`target/composition-results/`; CI uploads these alongside JUnit reports.
`-Dcomposition.source=/absolute/source/tree` points `CompositionTest` at another
source snapshot. For `CalsRegressionTest`, use the
[standalone module override](tests/fixtures/cals/README.md#mutation-checks).
`-Dcomposition.buildDirectory=/absolute/output`
keeps all build and proof files outside the source tree.

See the [composition regression oracles](tests/README.md) for fixture contracts,
compatibility expectations, diagnostic requirements and coverage limits.

## CALS namespaces in redundant-column removal

`hub:rm-redundant-cols` and its six ordinary/small-column passes process CALS
`tgroup`, `colspec`, `entry` and `spanspec` elements in either the
[DocBook namespace](https://cdn.docbook.org/schema/5.2/rng/docbook.rng)
(`http://docbook.org/ns/docbook`), as used by the Scripello Hub conversion
fixtures, or no namespace, as in the
[OASIS XML Exchange table DTD](https://www.oasis-open.org/specs/tm9901.html).
DocBook prefixes and default namespace declarations are equivalent. Column
lookups use the table group's vocabulary and never rename unqualified input.
Other namespace URIs are not treated as CALS by these modes; earlier wildcard
matching also accepted arbitrary, synthetic namespaces.

The XSLT 2.0 module declares its own XPath default namespace for DocBook and
checks `element(colspec)?` separately for DocBook and unqualified lookups,
since XPath 2.0 cannot express a union of those two element name tests in a
single sequence type.

## List-marker grammar

The list-marker heuristic accepts an optional unqualified XSLT parameter
`mark-regex` of type `xs:string`. Its default grammar continues to recognize
hierarchical numbers such as `1.2` and `1.2.3.`. Importing applications can pass
a regex explicitly; XPath `matches()` evaluates it against the marker node's
string value before a tab. Anchor custom regexes with `^` and `$` to require a
whole-node match, as the supplied grammars do. Exceptions, float/scope exclusions
and CSS list-style processing still apply.

For applications that need the baseline numeric grammar (simple integers,
without dotted hierarchies), the exact parameter value is available in
[mark-regex-baseline.txt](tests/fixtures/mark-regex-baseline.txt). Pass its string
value under the no-namespace QName `mark-regex`, for example in an XProc 3
`p:xslt` parameter map:

```xpath
map { QName('', 'mark-regex'): unparsed-text($baseline-regex-uri) }
```

The file intentionally has no trailing newline, since that would change the
regex. This is an explicit caller policy; the library default is unchanged.
Both policies accept `[1]` and `(2)`; the default additionally accepts `[1.2]`
and `(1.2)`. Neither recognizes `[1.1.]`.
