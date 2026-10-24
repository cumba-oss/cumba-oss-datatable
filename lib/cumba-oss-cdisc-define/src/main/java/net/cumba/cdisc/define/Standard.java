package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;

import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The Define-XML 2.1 {@code def:Standard} element: a standard or controlled terminology package the
 * document refers to, identified by its {@code OID} and described by name, type, publishing set,
 * version and status. An attribute absent from the source is {@code null}.
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class Standard implements INamedElement
{

    @JacksonXmlProperty(isAttribute = true, localName = "OID")
    String oid;

    @JacksonXmlProperty(isAttribute = true, localName = "Name")
    String name;

    @JacksonXmlProperty(isAttribute = true, localName = "Type")
    String type;

    @JacksonXmlProperty(isAttribute = true, localName = "PublishingSet")
    String publishingSet;

    @JacksonXmlProperty(isAttribute = true, localName = "Version")
    String version;

    @JacksonXmlProperty(isAttribute = true, localName = "Status")
    String status;

    @JacksonXmlProperty(isAttribute = true, localName = "CommentOID")
    String commentOID;
}
