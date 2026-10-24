package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The ODM {@code Include} element of a {@link MetaDataVersion}: refers to the metadata version this
 * one builds on, by {@code StudyOID} and {@code MetaDataVersionOID}.
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class Include
{

    @JacksonXmlProperty(isAttribute = true, localName = "StudyOID")
    String studyOID;

    @JacksonXmlProperty(isAttribute = true, localName = "MetaDataVersionOID")
    String metaDataVersionOID;
}
