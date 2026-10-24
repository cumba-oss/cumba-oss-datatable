package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The ODM {@code CodeListRef} element of an {@link ItemDef}: refers to the {@link CodeList} that
 * restricts the variable's values, by its {@code CodeListOID} ({@code null} when absent).
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class CodeListRef
{

    @JacksonXmlProperty(isAttribute = true, localName = "CodeListOID")
    String codeListOID;
}
