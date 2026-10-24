package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The ODM {@code Alias} element: an alternative name ({@code Name}) of the enclosing element within
 * a naming context ({@code Context}), for example the NCI code of a codelist or term. An attribute
 * absent from the source is {@code null}.
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class Alias
{

    @JacksonXmlProperty(isAttribute = true, localName = "Context")
    String context;

    @JacksonXmlProperty(isAttribute = true, localName = "Name")
    String name;
}
