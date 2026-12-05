"""Exercise the combined driver and standalone list callers with Saxon HE.

Uses Python's standard library. The caller supplies the pinned Saxon/resolver
classpath and a catalog for the other Transpect dependencies.
"""

import argparse
import json
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET
from xml.sax.saxutils import quoteattr

DB = "http://docbook.org/ns/docbook"
XML = "http://www.w3.org/XML/1998/namespace"
SAMPLE = f'''<hub xmlns="{DB}" xmlns:css="http://www.w3.org/1996/css">
<para xml:id="ordered">1.<tab>&#9;</tab>List sentinel</para>
<para xml:id="internal">Alpha<tab>&#9;</tab>Beta</para>
<para xml:id="equation" role="Equation"><tab>&#9;</tab>E=mc²</para>
<figure xml:id="figure"><title css:margin-left="12pt">Caption</title><para>Image</para></figure>
</hub>'''


def verify(path: Path, wrapped: bool) -> None:
    """Authored expectations reject lost identifiers, tabs and import precedence."""
    root = ET.parse(path).getroot()
    nodes = {e.get(f"{{{XML}}}id"): e for e in root.iter() if e.get(f"{{{XML}}}id")}
    ordered = nodes["ordered"]
    identifiers = ordered.findall(f"{{{DB}}}phrase[@role='hub:identifier']")
    assert len(identifiers) == 1 and identifiers[0].text == "1."
    assert ordered.get("margin-left") == "400" and ordered.get("text-indent") == "-400"
    assert "".join(ordered.itertext()) == "1.\tList sentinel"
    assert "".join(nodes["internal"].itertext()) == ("AlphaBeta" if wrapped else "Alpha\tBeta")
    assert len(nodes["internal"].findall(f"{{{DB}}}tab")) == (0 if wrapped else 1)
    assert nodes["equation"].get("margin-left") is None
    assert len(nodes["equation"].findall(f"{{{DB}}}tab")) == 1
    assert nodes["figure"].get("margin-left") == "240"
    probes = root.findall(".//probe")
    assert len(probes) == int(wrapped)
    if wrapped:
        assert probes[0].find(f"{{{DB}}}para") is ordered


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--module-root", type=Path)
    parser.add_argument("--allow-combined-duplicates", action="store_true")
    parser.add_argument("--classpath", required=True)
    parser.add_argument("--catalog", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    root = args.module_root.resolve() if args.module_root else Path(__file__).resolve().parents[1]
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    (output / "source.xml").write_text(SAMPLE)
    catalog = output / "catalog.xml"
    catalog.write_text(
        '<catalog xmlns="urn:oasis:names:tc:entity:xmlns:xml:catalog">'
        '<rewriteURI uriStartString="http://transpect.io/evolve-hub/" rewritePrefix='
        + quoteattr(root.as_uri() + "/")
        + '/><nextCatalog catalog='
        + quoteattr(args.catalog.resolve().as_uri())
        + '/></catalog>'
    )
    results = []
    entries = {
        "combined": "xsl/evolve-hub.xsl",
        "indent": "lists-by-indent/xsl/lists-main.xsl",
        "role": "lists-by-role/xsl/lists-main.xsl",
    }
    for name, relative in entries.items():
        for wrapped in (False, True):
            case = name + ("-next-match" if wrapped else "-direct")
            stylesheet = root / relative
            imports = '<xsl:import href=' + quoteattr((root / "xsl/evolve-hub.xsl").as_uri()) + '/>'
            if name != "combined":
                imports += '<xsl:import href=' + quoteattr(stylesheet.as_uri()) + '/>'
            if not wrapped:
                caller = output / (case + "-caller.xsl")
                caller.write_text('<xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="2.0">' + imports + '</xsl:stylesheet>')
                stylesheet = caller
            if wrapped:
                wrapper = output / (case + ".xsl")
                wrapper.write_text(
                    '<xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" '
                    f'xmlns:dbk="{DB}" xmlns:hub="http://transpect.io/hub" version="2.0">'
                    + imports
                    +                     '<xsl:template match="dbk:para[@xml:id=\'ordered\']" '
                    'mode="hub:tabs-to-indent" priority="100">'
                    '<probe><xsl:next-match/></probe></xsl:template>'
                    '<xsl:template match="dbk:tab" mode="hub:tabs-to-indent" priority="100">'
                    '<xsl:next-match><xsl:with-param name="remove-nodes" '
                    'select="if (../@xml:id = \'internal\') then . else ()" tunnel="yes"/>'
                    '</xsl:next-match></xsl:template></xsl:stylesheet>'
                )
                stylesheet = wrapper
            command = [
                "java", "-Xmx512m", "-cp", args.classpath,
                "-Dxml.catalog.files=" + str(catalog), "net.sf.saxon.Transform",
                "-r:org.xmlresolver.Resolver", "-im:{http://transpect.io/hub}tabs-to-indent",
                "-s:" + str(output / "source.xml"), "-xsl:" + str(stylesheet),
                "-o:" + str(output / (case + ".xml")),
            ]
            process = subprocess.run(command, capture_output=True, text=True, timeout=30)
            log = process.stdout + process.stderr
            (output / (case + ".log")).write_text(log)
            assert process.returncode == 0, (case, log)
            if name == "combined" and not args.allow_combined_duplicates:
                assert not log.strip(), (case, log)
            verify(output / (case + ".xml"), wrapped)
            results.append(case)
            print("PASS", case, flush=True)
    for name in ("indent", "role"):
        command = ["java", "-Xmx512m", "-cp", args.classpath,
                   "-Dxml.catalog.files=" + str(catalog), "net.sf.saxon.Transform",
                   "-r:org.xmlresolver.Resolver", "-nogo", "-xsl:" + str(root / entries[name])]
        process = subprocess.run(command, capture_output=True, text=True, timeout=30)
        log = process.stdout + process.stderr
        (output / (name + "-raw.log")).write_text(log)
        assert process.returncode != 0 and ("XPST0008" in log or "XPST0017" in log), (name, log)
        results.append(name + "-raw-requires-caller-context")
    (output / "results.json").write_text(json.dumps({"passed": results}, indent=2) + "\n")


if __name__ == "__main__":
    main()
