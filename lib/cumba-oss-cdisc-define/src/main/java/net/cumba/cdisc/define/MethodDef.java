package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import java.util.List;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * The ODM {@code MethodDef} element: a computational method or derivation, referred to by its
 * {@code OID} from the {@code MethodOID} attribute of an {@link ItemRef}, with its description,
 * formal expressions and document references.
 */
@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class MethodDef implements IDescribedElement, INamedElement
{

    @JacksonXmlProperty(isAttribute = true, localName = "OID")
    String oid;

    @JacksonXmlProperty(isAttribute = true, localName = "Name")
    String name;

    @JacksonXmlProperty(isAttribute = true, localName = "Type")
    String type;

    @JacksonXmlProperty(isAttribute = true, localName = "CommentOID")
    String commentOID;

    @JacksonXmlProperty(localName = "Description")
    Description description;

    @JacksonXmlProperty(localName = "FormalExpression")
    @JacksonXmlElementWrapper(useWrapping = false)
    List<FormalExpression> formalExpressions;

    @JacksonXmlProperty(localName = "DocumentRef")
    @JacksonXmlElementWrapper(useWrapping = false)
    List<DocumentRef> documentRefs;
}
