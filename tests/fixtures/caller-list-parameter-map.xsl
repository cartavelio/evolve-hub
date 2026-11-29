<xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
  xmlns:xs="http://www.w3.org/2001/XMLSchema" exclude-result-prefixes="xs">
  <xsl:param name="policy" as="xs:string"/>
  <xsl:param name="caller" as="xs:string" select="'caller-list-markers.xsl'"/>
  <xsl:param name="value-kind" as="xs:string" select="'string'"/>
  <xsl:param name="stage" as="xs:string" select="'tabs'"/>
  <xsl:output indent="no" encoding="UTF-8"/>
  <xsl:template match="/">
    <!-- Exercise Saxon's QName/string map boundary, as used by XProc's p:xslt parameters. -->
    <xsl:sequence select="transform(map {
      'stylesheet-location': resolve-uri($caller, static-base-uri()),
      'source-node': .,
      'stylesheet-params': map { QName('', 'mark-regex'):
        if ($value-kind = 'string') then $policy else (1, 2),
        QName('', 'stage'): $stage }
    })?output"/>
  </xsl:template>
</xsl:stylesheet>
