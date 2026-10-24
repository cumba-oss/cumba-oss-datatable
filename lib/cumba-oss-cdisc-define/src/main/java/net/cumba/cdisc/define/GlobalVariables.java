package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The ODM {@code GlobalVariables} element of a {@link Study}: the study name, study description and
 * protocol name, each {@code null} when absent from the source.
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class GlobalVariables
{

    @JacksonXmlProperty(localName = "StudyName")
    String studyName;

    @JacksonXmlProperty(localName = "StudyDescription")
    String studyDescription;

    @JacksonXmlProperty(localName = "ProtocolName")
    String protocolName;
}
