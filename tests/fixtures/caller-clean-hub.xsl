<xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xmlns:hub="http://transpect.io/hub" version="3.0">
 <xsl:import href="http://transpect.io/evolve-hub/xsl/evolve-hub.xsl"/>
 <xsl:template match="/"><xsl:apply-templates select="." mode="hub:clean-hub"/></xsl:template>
</xsl:stylesheet>
