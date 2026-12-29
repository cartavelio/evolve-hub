<?xml version="1.0" encoding="UTF-8"?>
<xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
  xmlns:dbk="http://docbook.org/ns/docbook"
  xmlns:hub="http://transpect.io/hub"
  exclude-result-prefixes="dbk hub"
  version="2.0">
  <xsl:import href="http://transpect.io/evolve-hub/xsl/evolve-hub.xsl"/>
  <!-- Mirrors a caller that flattens nested variablelists in hub:ids and
       delegates remaining listitem children in the default mode. -->
  <xsl:template match="dbk:varlistentry[dbk:term[normalize-space()]][dbk:listitem/dbk:variablelist]" mode="hub:ids">
    <xsl:copy>
      <xsl:apply-templates select="@*, dbk:term" mode="#current"/>
      <dbk:listitem>
        <xsl:apply-templates select="dbk:listitem/@*, dbk:listitem/* except dbk:listitem/dbk:variablelist"/>
      </dbk:listitem>
    </xsl:copy>
    <xsl:apply-templates select="dbk:listitem/dbk:variablelist/dbk:varlistentry" mode="#current"/>
  </xsl:template>
</xsl:stylesheet>
