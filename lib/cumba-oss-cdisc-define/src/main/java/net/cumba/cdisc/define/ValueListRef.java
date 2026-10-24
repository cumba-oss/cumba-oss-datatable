package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The Define-XML {@code def:ValueListRef} element of an {@link ItemDef}: refers to the
 * {@link ValueListDef} holding the variable's value-level metadata, by its {@code ValueListOID}
 * ({@code
 * null} when absent).
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class ValueListRef
{

    @JacksonXmlProperty(isAttribute = true, localName = "ValueListOID")
    String valueListOID;
}
