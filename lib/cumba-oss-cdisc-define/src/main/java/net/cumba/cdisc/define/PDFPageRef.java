package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The Define-XML {@code def:PDFPageRef} element of a {@link DocumentRef}: the pages of the
 * referenced document, given as a list ({@code PageRefs}) or a range ({@code FirstPage}, {@code
 * LastPage}), with the reference {@code Type} and an optional {@code Title}. An attribute absent
 * from the source is {@code null}.
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class PDFPageRef
{

    @JacksonXmlProperty(isAttribute = true, localName = "PageRefs")
    String pageRefs;

    @JacksonXmlProperty(isAttribute = true, localName = "Type")
    String type;

    @JacksonXmlProperty(isAttribute = true, localName = "FirstPage")
    Integer firstPage;

    @JacksonXmlProperty(isAttribute = true, localName = "LastPage")
    Integer lastPage;

    @JacksonXmlProperty(isAttribute = true, localName = "Title")
    String title;
}
