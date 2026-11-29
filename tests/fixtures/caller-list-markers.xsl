<xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
  xmlns:hub="http://transpect.io/hub" exclude-result-prefixes="hub">
  <xsl:import href="http://transpect.io/evolve-hub/xsl/evolve-hub.xsl"/>
  <xsl:output indent="no" encoding="UTF-8"/>
  <xsl:param name="stage" select="'tabs'"/>
  <!-- The five list stages in evolve-hub_lists-by-indent.xpl, with no serialization between stages. -->
  <xsl:template match="/">
    <xsl:variable name="tabs"><xsl:apply-templates select="." mode="hub:tabs-to-indent"/></xsl:variable>
    <xsl:variable name="indent"><xsl:apply-templates select="$tabs" mode="hub:handle-indent"/></xsl:variable>
    <xsl:variable name="prepare"><xsl:apply-templates select="$indent" mode="hub:prepare-lists"/></xsl:variable>
    <xsl:variable name="lists"><xsl:apply-templates select="$prepare" mode="hub:lists"/></xsl:variable>
    <xsl:variable name="postprocess"><xsl:apply-templates select="$lists" mode="hub:postprocess-lists"/></xsl:variable>
    <xsl:sequence select="if ($stage = 'tabs') then $tabs else $postprocess"/>
  </xsl:template>
</xsl:stylesheet>
