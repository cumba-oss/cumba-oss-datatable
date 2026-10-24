package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import java.util.List;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The Define-XML 2.1 {@code def:Standards} element of a {@link MetaDataVersion}: the
 * {@link Standard}s the document refers to ({@code null} when the element has none).
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class Standards
{

    // The field name is the Lombok API (Standards.builder().standards(...), getStandards()) used
    // across the stack.
    @SuppressWarnings("PMD.AvoidFieldNameMatchingTypeName")
    @JacksonXmlProperty(localName = "Standard")
    @JacksonXmlElementWrapper(useWrapping = false)
    List<Standard> standards;
}
