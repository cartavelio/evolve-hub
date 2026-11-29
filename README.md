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

Run the same non-writing checks as GitHub Actions:

```sh
./mvnw --batch-mode --no-transfer-progress verify
```

For focused execution and Kotlin formatting:

```sh
./mvnw -Dtest=CompositionTest#combinedTabContract test
./mvnw ktlint:format
```

Commands, diagnostics and XML outputs are retained under
`target/composition-results/`; CI uploads these alongside JUnit reports.
`-Dcomposition.source=/absolute/source/tree` executes the same callers against
another unmodified source snapshot. `-Dcomposition.buildDirectory=/absolute/output`
keeps all build and proof files outside the source tree.

See the [composition regression oracles](tests/README.md) for fixture contracts,
compatibility expectations, diagnostic requirements and coverage limits.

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
