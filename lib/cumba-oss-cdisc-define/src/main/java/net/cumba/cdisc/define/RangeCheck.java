package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import java.util.List;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The ODM {@code RangeCheck} element of a {@link WhereClauseDef}: compares the item named by {@code
 * ItemOID} against its {@link CheckValue}s using the {@code Comparator}, with the {@code SoftHard}
 * flag and an optional measurement unit. An attribute absent from the source is {@code null}.
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class RangeCheck
{

    @JacksonXmlProperty(isAttribute = true, localName = "Comparator")
    String comparator;

    @JacksonXmlProperty(isAttribute = true, localName = "SoftHard")
    String softHard;

    @JacksonXmlProperty(isAttribute = true, localName = "ItemOID")
    String itemOID;

    @JacksonXmlProperty(localName = "CheckValue")
    @JacksonXmlElementWrapper(useWrapping = false)
    List<CheckValue> checkValues;

    @JacksonXmlProperty(localName = "MeasurementUnitRef")
    MeasurementUnitRef measurementUnitRef;
}
