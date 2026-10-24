package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The ODM {@code MeasurementUnitRef} element of a {@link RangeCheck}: refers to a measurement unit
 * by its {@code MeasurementUnitOID} ({@code null} when absent).
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class MeasurementUnitRef
{

    @JacksonXmlProperty(isAttribute = true, localName = "MeasurementUnitOID")
    String measurementUnitOID;
}
