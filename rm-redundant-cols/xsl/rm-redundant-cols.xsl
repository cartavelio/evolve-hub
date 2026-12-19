<?xml version="1.0" encoding="UTF-8"?>
<xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
  xmlns:xs="http://www.w3.org/2001/XMLSchema"
  xmlns:dbk="http://docbook.org/ns/docbook"
  xmlns:css="http://www.w3.org/1996/css"
  xmlns:hub="http://transpect.io/hub"
  xmlns="http://docbook.org/ns/docbook"
  xpath-default-namespace="http://docbook.org/ns/docbook"
  exclude-result-prefixes="xs hub dbk"
  version="2.0">

  <xsl:variable name="hub:column-namespaces" as="xs:anyURI+"
                select="(namespace-uri-from-QName(xs:QName('dbk:tgroup')), xs:anyURI(''))"/>

  <xsl:function name="hub:is-column-group-member" as="xs:boolean">
    <xsl:param name="member" as="element()"/>
    <xsl:variable name="namespace" select="namespace-uri($member)"/>
    <xsl:sequence select="$namespace = $hub:column-namespaces
                          and $member/ancestor::*:tgroup[1]/namespace-uri() = $namespace"/>
  </xsl:function>

  <xsl:function name="hub:group-columns" as="element()*">
    <xsl:param name="group" as="element()?"/>
    <xsl:sequence select="$group/*:colspec[namespace-uri() = namespace-uri(..)]"/>
  </xsl:function>

  <!-- XPath 2.0 has no union of element name tests in a sequence type. Check
       the optional singleton against its exact type inside each namespace branch. -->
  <xsl:function name="hub:column-by-name" as="element()?">
    <xsl:param name="member" as="element()"/>
    <xsl:param name="name" as="attribute()?"/>
    <xsl:variable name="group" select="$member/ancestor::*:tgroup[1]"/>
    <xsl:choose>
      <xsl:when test="$group/self::tgroup">
        <xsl:variable name="column" select="$group/colspec[@colname = $name]" as="element(colspec)?"/>
        <xsl:sequence select="$column"/>
      </xsl:when>
      <xsl:when xpath-default-namespace="" test="$group/self::tgroup">
        <xsl:variable name="column" select="$group/colspec[@colname = $name]" as="element(colspec)?"/>
        <xsl:sequence select="$column"/>
      </xsl:when>
    </xsl:choose>
  </xsl:function>

  <xsl:function name="hub:shifted-column-number" as="xs:double">
    <xsl:param name="column" as="element()?"/>
    <xsl:param name="redundant-cols" as="xs:string*"/>
    <xsl:param name="include-column" as="xs:boolean"/>
    <xsl:sequence select="number($column/@colnum) -
                          count(($column/preceding-sibling::*[node-name(.) = node-name($column)],
                                 if ($include-column) then $column else ())[@colname = $redundant-cols])"/>
  </xsl:function>

  <xsl:template match="*:tgroup[namespace-uri() = $hub:column-namespaces]" priority="-0.25" mode="hub:rm-redundant-cols">
    <xsl:variable name="rm-redundant-cols-colname">
      <xsl:apply-templates select="." mode="hub:rm-redundant-cols-colname"/>  
    </xsl:variable>
    <xsl:variable name="rm-redundant-cols-nameend">
      <xsl:apply-templates select="$rm-redundant-cols-colname" mode="hub:rm-redundant-cols-nameend"/>
    </xsl:variable>
    <xsl:variable name="rm-redundant-cols-namest">    
      <xsl:apply-templates select="$rm-redundant-cols-nameend" mode="hub:rm-redundant-cols-namest"/>
    </xsl:variable>
    <xsl:variable name="rm-redundant-small-cols-colname">
      <xsl:apply-templates select="$rm-redundant-cols-namest" mode="hub:rm-redundant-small-cols-colname"/>  
    </xsl:variable>
    <xsl:variable name="rm-redundant-small-cols-nameend">
      <xsl:apply-templates select="$rm-redundant-small-cols-colname" mode="hub:rm-redundant-small-cols-nameend"/>
    </xsl:variable>
    <xsl:apply-templates select="$rm-redundant-small-cols-nameend" mode="hub:rm-redundant-small-cols-namest"/>  
  </xsl:template>
  
  <xsl:variable name="cw-units" select="'(mm|p[ti])'"/>

  <xsl:function name="hub:redundant-columns" as="element()*">
    <xsl:param name="group" as="element()"/>
    <xsl:param name="edge" as="xs:string"/>
    <xsl:param name="small" as="xs:boolean"/>
    <xsl:variable name="namespace" select="namespace-uri($group)"/>
    <xsl:variable name="entries" select="$group//*:entry[namespace-uri() = $namespace]"/>
    <xsl:variable name="used" as="attribute()*"
                  select="($entries/@colname,
                           if (not($small) and $edge != 'namest') then $entries/@namest else (),
                           if (not($small) and $edge != 'nameend') then $entries/@nameend else ())"/>
    <xsl:variable name="edge-refs" as="attribute()*"
                  select="$group//*[namespace-uri() = $namespace]/@*[node-name(.) = QName('', $edge)]"/>
    <xsl:sequence select="hub:group-columns($group)
                          [if ($small) then matches(@colwidth, concat($cw-units, '$'))
                            and number(replace(@colwidth, concat($cw-units, '$'), '')) lt 1 else true()]
                          [not(@colname = $used)]
                          [$edge = 'colname' or @colname = $edge-refs]"/>
  </xsl:function>

  <xsl:template match="*:tgroup[namespace-uri() = $hub:column-namespaces][hub:redundant-columns(., 'nameend', false())]"
                mode="hub:rm-redundant-cols-nameend">
    <xsl:call-template name="hub:copy-without-redundant-columns">
      <xsl:with-param name="redundant-cols" select="hub:redundant-columns(., 'nameend', false())/@colname"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template match="*:tgroup[namespace-uri() = $hub:column-namespaces][hub:redundant-columns(., 'nameend', true())]"
                mode="hub:rm-redundant-small-cols-nameend">
    <xsl:call-template name="hub:copy-without-redundant-columns">
      <xsl:with-param name="redundant-cols" select="hub:redundant-columns(., 'nameend', true())/@colname"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template match="*:tgroup[namespace-uri() = $hub:column-namespaces][hub:redundant-columns(., 'namest', false())]"
                mode="hub:rm-redundant-cols-namest">
    <xsl:call-template name="hub:copy-without-redundant-columns">
      <xsl:with-param name="redundant-cols" select="hub:redundant-columns(., 'namest', false())/@colname"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template match="*:tgroup[namespace-uri() = $hub:column-namespaces][hub:redundant-columns(., 'namest', true())]"
                mode="hub:rm-redundant-small-cols-namest">
    <xsl:call-template name="hub:copy-without-redundant-columns">
      <xsl:with-param name="redundant-cols" select="hub:redundant-columns(., 'namest', true())/@colname"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template match="*:tgroup[namespace-uri() = $hub:column-namespaces][hub:redundant-columns(., 'colname', false())]"
                mode="hub:rm-redundant-cols-colname">
    <xsl:call-template name="hub:copy-without-redundant-columns">
      <xsl:with-param name="redundant-cols" select="hub:redundant-columns(., 'colname', false())/@colname"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template match="*:tgroup[namespace-uri() = $hub:column-namespaces][hub:redundant-columns(., 'colname', true())]"
                mode="hub:rm-redundant-small-cols-colname">
    <xsl:call-template name="hub:copy-without-redundant-columns">
      <xsl:with-param name="redundant-cols" select="hub:redundant-columns(., 'colname', true())/@colname"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template name="hub:copy-without-redundant-columns">
    <xsl:param name="redundant-cols" as="xs:string*"/>
    <xsl:variable name="columns" select="hub:group-columns(.)"/>
    <xsl:copy>
      <xsl:apply-templates select="@*" mode="#current"/>
      <xsl:attribute name="cols" select="number(@cols) - count($redundant-cols)"/>
      <xsl:apply-templates select="$columns[not(@colname = $redundant-cols)], * except $columns" mode="#current">
        <xsl:with-param name="redundant-cols" select="$redundant-cols" tunnel="yes"/>
      </xsl:apply-templates>
    </xsl:copy>
  </xsl:template>
  
  <xsl:template match="*:entry[hub:is-column-group-member(.)]" priority="-0.25"
                mode="hub:rm-redundant-cols-colname hub:rm-redundant-cols-namest">
    <xsl:call-template name="hub:copy-column-entry">
      <xsl:with-param name="include-end-column" select="false()"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template match="*:entry[hub:is-column-group-member(.)]" priority="-0.25"
                mode="hub:rm-redundant-small-cols-colname hub:rm-redundant-small-cols-namest
                      hub:rm-redundant-cols-nameend hub:rm-redundant-small-cols-nameend">
    <xsl:call-template name="hub:copy-column-entry">
      <xsl:with-param name="include-end-column" select="true()"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template name="hub:copy-column-entry">
    <xsl:param name="include-end-column" as="xs:boolean"/>
    <xsl:param name="redundant-cols" tunnel="yes" as="xs:string*" select="()"/>
    <xsl:copy>
      <xsl:apply-templates select="@* except (@spanname, @namest, @nameend)[exists($redundant-cols)]" mode="#current"/>
      <xsl:if test="exists($redundant-cols)">
        <xsl:variable name="columns" select="hub:group-columns(ancestor::*:tgroup[1])"/>
        <xsl:variable name="start" select="hub:shifted-column-number(hub:column-by-name(., @namest), $redundant-cols, false())"/>
        <xsl:variable name="end" select="hub:shifted-column-number(hub:column-by-name(., @nameend), $redundant-cols, $include-end-column)"/>
        <xsl:choose>
          <xsl:when test="@colname or $end - $start = 0">
            <xsl:variable name="single" select="if (@colname) then hub:shifted-column-number(hub:column-by-name(., @colname), $redundant-cols, false()) else ()"/>
            <xsl:attribute name="colname" select="($columns[@colnum = $single]/@colname,
                                                   $columns[@colnum = $end]/@colname)[1]"/>
          </xsl:when>
          <xsl:otherwise>
            <xsl:attribute name="namest" select="$columns[@colnum = $start]/@colname"/>
            <xsl:attribute name="nameend" select="$columns[@colnum = $end]/@colname"/>
            <xsl:apply-templates select="@spanname" mode="#current"/>
          </xsl:otherwise>
        </xsl:choose>
      </xsl:if>
      <xsl:apply-templates mode="#current"/>
    </xsl:copy>
  </xsl:template>
  
  <xsl:template match="*:spanspec[hub:is-column-group-member(.)]" priority="-0.25"
                mode="hub:rm-redundant-cols-colname hub:rm-redundant-cols-namest">
    <xsl:call-template name="hub:copy-column-span">
      <xsl:with-param name="include-end-column" select="false()"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template match="*:spanspec[hub:is-column-group-member(.)]" priority="-0.25"
                mode="hub:rm-redundant-small-cols-colname hub:rm-redundant-small-cols-namest
                      hub:rm-redundant-cols-nameend hub:rm-redundant-small-cols-nameend">
    <xsl:call-template name="hub:copy-column-span">
      <xsl:with-param name="include-end-column" select="true()"/>
    </xsl:call-template>
  </xsl:template>

  <xsl:template name="hub:copy-column-span">
    <xsl:param name="include-end-column" as="xs:boolean"/>
    <xsl:param name="redundant-cols" tunnel="yes" as="xs:string*" select="()"/>
    <xsl:variable name="start" select="hub:shifted-column-number(hub:column-by-name(., @namest), $redundant-cols, false())"/>
    <xsl:variable name="end" select="hub:shifted-column-number(hub:column-by-name(., @nameend), $redundant-cols, $include-end-column)"/>
    <xsl:if test="empty($redundant-cols) or not($end - $start = 0)">
      <xsl:copy>
        <xsl:apply-templates select="@* except (@namest, @nameend)[exists($redundant-cols)]" mode="#current"/>
        <xsl:if test="exists($redundant-cols)">
          <xsl:variable name="columns" select="hub:group-columns(ancestor::*:tgroup[1])"/>
          <xsl:attribute name="namest" select="$columns[@colnum = $start]/@colname"/>
          <xsl:attribute name="nameend" select="$columns[@colnum = $end]/@colname"/>
        </xsl:if>
        <xsl:apply-templates mode="#current"/>
      </xsl:copy>
    </xsl:if>
  </xsl:template>
  
  <xsl:template match="*:tgroup/*:colspec[hub:is-column-group-member(.)]"
                mode="hub:rm-redundant-cols-colname hub:rm-redundant-cols-nameend
                      hub:rm-redundant-small-cols-colname hub:rm-redundant-small-cols-nameend">
    <xsl:param name="redundant-cols" tunnel="yes" as="xs:string*" select="()"/>
    
    <xsl:copy>
      <xsl:apply-templates select="@*" mode="#current"/>
      <xsl:if test="exists($redundant-cols)">
        <xsl:variable name="colnum" select="hub:shifted-column-number(., $redundant-cols, false())"/>
        <xsl:attribute name="colnum" select="$colnum"/>
        <xsl:attribute name="colname" select="hub:group-columns(..)[@colnum = $colnum]/@colname"/>
        <xsl:variable name="following" select="following-sibling::*[node-name(.) = node-name(current())]"/>
        <xsl:variable name="first" select="$following[not(@colname = $redundant-cols)][1]"/>
        <xsl:if test="exists(@colwidth)">
          <xsl:attribute name="colwidth" select="concat(sum((number(replace(@colwidth,'^([0-9\.]+).*?$','$1')),
                                                          (for $post in $following[empty($first) or . &lt;&lt; $first]/@colwidth
                                                           return number(replace($post,'^([0-9\.]+).*?$','$1'))))),
                                                      replace(@colwidth,'^[0-9\.]+(.*?)$','$1'))"/>
        </xsl:if>
      </xsl:if>
      <xsl:apply-templates mode="#current"/>
    </xsl:copy>
  </xsl:template>

  <xsl:template match="*:tgroup/*:colspec[hub:is-column-group-member(.)]"
                mode="hub:rm-redundant-cols-namest hub:rm-redundant-small-cols-namest">
    <xsl:param name="redundant-cols" tunnel="yes" as="xs:string*" select="()"/>
    
    <xsl:copy>
      <xsl:apply-templates select="@*" mode="#current"/>
      <xsl:if test="exists($redundant-cols)">
        <xsl:variable name="colnum" select="hub:shifted-column-number(., $redundant-cols, false())"/>
        <xsl:attribute name="colnum" select="$colnum"/>
        <xsl:attribute name="colname" select="hub:group-columns(..)[@colnum = $colnum]/@colname"/>
        <xsl:variable name="preceding" select="preceding-sibling::*[node-name(.) = node-name(current())]"/>
        <xsl:variable name="first" select="$preceding[not(@colname = $redundant-cols)][last()]"/>
        <xsl:if test="exists(@colwidth)">
          <xsl:attribute name="colwidth" select="concat(sum((number(replace(@colwidth,'^([0-9\.]+).*?$','$1')),
                                                          (for $pre in $preceding[empty($first) or . &gt;&gt; $first]/@colwidth
                                                           return number(replace($pre,'^([0-9\.]+).*?$','$1'))))),
                                                      replace(@colwidth,'^[0-9\.]+(.*?)$','$1'))"/>
        </xsl:if>
      </xsl:if>
      <xsl:apply-templates mode="#current"/>
    </xsl:copy>
  </xsl:template>
  
</xsl:stylesheet>