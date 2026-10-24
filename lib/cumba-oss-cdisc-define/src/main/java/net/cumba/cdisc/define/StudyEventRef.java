package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The ODM {@code StudyEventRef} element of a {@link Protocol}: refers to a {@link StudyEventDef} by
 * its {@code StudyEventOID}, with its order number and whether it is mandatory. An attribute absent
 * from the source is {@code null}.
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class StudyEventRef
{

    @JacksonXmlProperty(isAttribute = true, localName = "StudyEventOID")
    String studyEventOID;

    @JacksonXmlProperty(isAttribute = true, localName = "OrderNumber")
    Integer orderNumber;

    @JacksonXmlProperty(isAttribute = true, localName = "Mandatory")
    String mandatory;
}
