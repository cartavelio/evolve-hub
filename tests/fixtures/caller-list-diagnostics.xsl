<xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
  xmlns:hub="http://transpect.io/hub" xmlns:dbk="http://docbook.org/ns/docbook" exclude-result-prefixes="hub dbk">
  <xsl:import href="http://transpect.io/evolve-hub/xsl/evolve-hub.xsl"/>
  <xsl:output indent="no" encoding="UTF-8"/>
  <xsl:template match="/">
    <diagnostics unknown="{hub:get-list-type-with-warning(/*/dbk:section[@role='prose']/dbk:para/text()[1])}">
      <xsl:variable name="variable-list">
        <dbk:orderedlist><dbk:listitem><dbk:para>Term<dbk:tab/>Definition<dbk:footnote><dbk:para><dbk:phrase role="hub:identifier">9.</dbk:phrase><dbk:tab/>Note</dbk:para></dbk:footnote></dbk:para></dbk:listitem></dbk:orderedlist>
      </xsl:variable>
      <variable-list recognized="{hub:is-variable-list($variable-list/dbk:orderedlist)}"/>
      <xsl:apply-templates select="$variable-list" mode="hub:lists"/>
    </diagnostics>
  </xsl:template>
</xsl:stylesheet>
