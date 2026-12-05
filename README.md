# evolve-hub

XSLT Library to detect and tag headlines, lists, tables and figures

The combined driver imports the list cores once. The original standalone
`lists-main.xsl` imports preserve their dependency order and still require an
importing caller to supply shared evolve context; they are not independent
applications. No new standalone defaults or marker grammar are introduced.

## Composition checks

Use Python 3's standard library and pinned Saxon HE/resolver dependencies:

```sh
python3 tests/check_imports.py --classpath '/path/to/saxon10he.jar:/path/to/resolver/lib/*' \
  --catalog /path/to/dependencies/catalog.xml --output /new/results/directory
```

The tests execute the combined driver and callers of both standalone list
entrypoints. They assert one identifier per marker, indentation, retained internal
tabs, equation exceptions and figure margins. Separate importing overrides remove
one internal tab through `xsl:next-match`, rejecting a lost standalone tabs
import. Combined compilation must be diagnostic-free; deliberate standalone
recomposition retains its original duplicate-import diagnostics. Raw modules
still fail without the caller's context. All logs and outputs are retained.

This maintenance branch preserves the behavior of upstream
`7e54103b48bb2cd5ac18c61fb4fb7ab1a5229623`; later maintained branch fixes remain
on their own history. CI uses the dependency graph pinned by docx2tex
`797a0ec6bd4c4a2375a41498d528a12aff460a29`.
