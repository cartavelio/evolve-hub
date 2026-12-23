# CALS redundant-column regressions

`CalsRegressionTest` runs the production XSLT with the repository's shared
identity fallback in Saxon-HE. The fixtures are synthetic tables modeled on
inventory, scheduling, and accounting data. The `*-expected.xml` trees were
worked out from the authored grids, not taken from Saxon output. Columns keep
the *names at the new ordinal positions* in the old grid; they do not simply
retain the names of the surviving `colspec` nodes.

Assertions compare ordered nodes, expanded element and attribute names,
attribute values, text, comments and processing instructions. Only the
independent expected-output comparisons ignore indentation-only text in CALS
structural containers. Cell content, mixed-content spaces, and foreign nodes
are compared without that normalization. The no-op, idempotence, and
revision-to-revision comparisons include indentation text as well.

## Scenario / mode / assertion matrix

All modes below have the `hub:` prefix. `full` is `rm-redundant-cols`.

| Scenario | Mode(s) | What the asserted tree or trace must show |
| --- | --- | --- |
| `inventory` (prefixed DocBook) | `rm-redundant-cols-colname` | Five removals in one pass: leading and trailing gutters, adjacent interior gaps, and a separate interior gap. `8 → 3`; a missing removed width adds nothing and a missing receiving width stays absent. The quantity and price columns absorb `0.5pt` and `0.75pi`, reaching `10.5pt` and `8.75pi` respectively. The named banner crosses the gaps; text, inline emphasis, and row order survive. The expected tree uses a default namespace, rather than the input prefix. |
| `widths` (unqualified CALS) | `rm-redundant-small-cols-colname` | Removes `0.75pt`, `0.5pi` and `0.25mm`, but not `1pt`, `1.25pi`, `0.5cm` or missing widths. The preceding columns become `10.75pt` and `2pi`. Mixed units here intentionally describe the existing numeric addition with the receiver's suffix, **not** physical unit conversion. |
| `edge-widths` (default DocBook) | `rm-redundant-small-cols-nameend`, `rm-redundant-small-cols-namest` | The same two removed columns receive start and end references. Entries collapse to single `colname` cells, the collapsed `morning` spanspec disappears, `all-day` is remapped, and `station-label` is untouched. Left absorption yields `10.5pi` and `1.75pi`; right absorption yields `1.5pi` and leaves the other receiver's missing width absent. |
| `nested` (default DocBook) | `rm-redundant-cols-colname` | Outer `outer-gap` and inner `amount` are removed independently, while outer `amount` survives. The active inner pass uses its own removal set rather than the inherited tunnel value. A second outer tgroup reuses both names without being touched. |
| `ledger` (default DocBook) | `full` | The actual dispatch trace visits `colname → nameend → namest → small-colname → small-nameend → small-namest`, receiving `8 → 7 → 6 → 5 → 4 → 4` columns. The first four passes remove respectively an unused interior column, an end-only column, a leading start-only column and a narrow column used at both edges. Those outputs feed the next pass. The last two passes are no-ops on this grid, but each has a positive isolated oracle above. The final header, footer, bodies, named span, references and widths (`12.25mm`, `6.5mm`, `10mm`, `12mm`) are asserted. |
| `unchanged` (default DocBook) | Each of the six passes and `full` | Exact tree preservation, including grid comment, document/grid PIs, whitespace between inline elements, a named-only cell and its spanspec, and a narrow column protected by direct references. |
| `namespace-boundary` | `full` | The foreign `tgroup` and its grid are untouched; the foreign `colspec`, `entry` and `spanspec` within DocBook do not affect selection or remapping and keep their own expanded names and attributes. The real grid shrinks from 3 to 2. |
| `ledger`, `inventory`, `nested`, `unchanged`, `namespace-boundary` | `full` twice | Exact namespace-aware tree equality between the first and second complete transformations, not an assertion about arbitrary CALS input. |
| Duplicate `a` in a 3-column grid (default DocBook and unqualified) | `full` | The unused gap forces remapping of the ambiguous reference. Saxon must reject the two matching `colspec`s with `XTTE0570`, not silently pick one. This is a lookup check, not a general CALS validator. |

The existing `CompositionTest` additionally exercises each isolated pass via
the combined stylesheet, in all three CALS namespace spellings.

## Differential comparison

CI extracts the historical production module at
`60f22a9dcaf6458593fa7391912b9b2ce0a67da7` (the parent of the namespace refactor).
It uses the same Saxon runner and unchanged identity fallback for both modules.
The six worked fixture/mode pairs and the unchanged complete transformation
must match structurally; the maintained result must also match its independent
oracle. To reproduce locally from a checkout with that history:

```sh
scratch=$(mktemp -d)
git show 60f22a9dcaf6458593fa7391912b9b2ce0a67da7:rm-redundant-cols/xsl/rm-redundant-cols.xsl > "$scratch/pre6.xsl"
./mvnw -Dtest=CalsRegressionTest "-Dcals.pre6=$scratch/pre6.xsl" test
```

Without `cals.pre6`, local runs skip only the differential test. The compared
supported inputs showed **no behavioral differences**. In the separate boundary
probe, the pre-refactor module rewrote the isolated foreign grid from three
columns to two, including its width, cells and span endpoints. With the mixed
grid present, it failed with `XTTE0570` in the foreign spanspec's end-column
lookup, selecting both the DocBook and the foreign `colspec`. The maintained
output preserves the foreign nodes and processes only the supported grid.
These are consequences of the intended namespace correction.

### Shared limits found in scratch probes

These behaviors reproduced both before and after the refactor. The positive
oracles do not enshrine them; fixes would change the production transform and
are outside this coverage-only change. The following edits to fixture *copies*
reproduce them using `hub:rm-redundant-cols-colname`:

- In `nested.xml`, rename inner `fee` to `outer-gap` in its `colspec` and cell.
  The outer grid incorrectly stays at `cols="3"`: usage detection sees
  descendants of a different same-namespace tgroup.
- In a fresh copy of `nested.xml`, replace its inner `fee` cell with
  `<entry colname="amount">EUR</entry><entry>€3</entry>`. Append
  `<row><entry colname="fee">Total</entry></row>` to the inner `tbody` so
  all three inner columns have explicit references. Only the outer grid
  shrinks. The inherited removal
  tunnel causes the inner implicit cell to acquire `namest="" nameend=""`
  instead of retaining its implicit placement.
- In `inventory.xml`, remove the explicit endpoints from the banner entry,
  leaving `spanname="banner"`. The named-only cell gains empty endpoints when
  the enclosing grid shrinks. The changed-grid test uses the Hub form with
  resolved endpoints; the no-op test covers a named-only cell.
- Add `<!--grid note-->` directly under the inventory `tgroup`. When the group
  shrinks, the note is dropped because the rewriting template selects only
  child elements. The no-op oracle still requires preservation.

## Mutation checks

Each defect was injected independently into a scratch copy of the production
module. For each edit below, run the listed method against the scratch copy:

```sh
./mvnw "-Dtest=CalsRegressionTest#$method" "-Dcals.module=$scratch/mutant.xsl" test
```

| Scratch edit | Method | Rejected by |
| --- | --- | --- |
| In `hub:redundant-columns`, replace `lt 1` with `le 1` | `workedTables` | The exact-threshold column must survive (`widths`, 6 columns, not 5). |
| Replace `$preceding[empty($first) or . &gt;&gt; $first]/@colwidth` with `()/@colwidth` in the namest colspec template | `workedTables` | Right receiver must be `1.5pi`, not `1pi`. |
| Replace `if ($include-column) then $column else ()` in `hub:shifted-column-number` with `()` | `workedTables` | The `morning` spanspec must collapse and disappear in small-nameend. |
| Dispatch the final pipeline step to an unused mode instead of `hub:rm-redundant-small-cols-namest` | `fullTransformationFeedsEachPassIntoTheNext` | The final trace event is missing even though the ledger result does not change. |
| Drop the namespace predicate from the `$entries` selection in `hub:redundant-columns` | `namespaceBoundary` | The foreign entry wrongly keeps the DocBook gap alive (`cols="3"` instead of `2`). |
| Add `[1]` after `[@colname = $name]` in both typed lookups in `hub:column-by-name` | `duplicateColumnNamesAreRejected` | No error is raised for an ambiguous reference. |
| In `hub:copy-without-redundant-columns`, tunnel `if (ancestor::*:tgroup) then () else $redundant-cols` instead of `$redundant-cols` | `workedTables` | The nested grid retains stale column numbers, widths and references. |

No mutant is part of the production code or default test run.
