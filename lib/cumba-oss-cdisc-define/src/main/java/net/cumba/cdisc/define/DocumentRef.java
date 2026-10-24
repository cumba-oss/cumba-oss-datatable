package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import java.util.List;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The Define-XML {@code def:DocumentRef} element: a reference to an external document
 * ({@link Leaf}) by its {@code leafID}, optionally narrowed to pages by {@link PDFPageRef}
 * children.
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class DocumentRef
{

    @JacksonXmlProperty(isAttribute = true, localName = "leafID")
    String leafID;

    @JacksonXmlProperty(localName = "PDFPageRef")
    @JacksonXmlElementWrapper(useWrapping = false)
    List<PDFPageRef> pdfPageRefs;
}
