package net.cumba.cdisc.define;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.dataformat.xml.XmlFactory;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLResolver;
import javax.xml.stream.XMLStreamException;
import net.cumba.datatable.help.URIHelper;

/**
 * Complete CDISC Define.xml parser using Jackson XML with immutable Lombok beans. Supports ODM
 * 1.3.2 with Define-XML 2.0/2.1 extensions.
 *
 * <p>
 * Attribute namespace information is stripped on the way in so namespaced attributes such as
 * Define-XML 1.0's {@code def:StandardName} bind to the same {@code @JacksonXmlProperty} as the
 * unqualified Define-XML 2.x {@code StandardName}. See {@link NamespaceAgnosticAttrFactory}.
 *
 * <p>
 * <b>XXE hardening.</b> A Define-XML document that carries a {@code DOCTYPE} declaration is
 * <em>refused</em> with an {@link IOException} whose message starts with
 * {@code Define-XML refused:} — the same answer {@code DefineDomIo} gives on the DOM side. No DTD
 * is read and no external entity is ever resolved: the StAX factory has DTD support and external
 * entities switched off and an {@link XMLResolver} that refuses every resolution, so nothing is
 * fetched while the prolog is scanned, and the reader wrapper of
 * {@link NamespaceAgnosticAttrFactory} refuses the {@code DTD} event itself. The predefined
 * entities (such as {@code amp} and {@code lt}) and character references still resolve. Real
 * Define-XML documents carry no {@code DOCTYPE}.
 */
public class DefineXmlParser
{

    /** The start of every refusal message of the XXE hardening. */
    static final String REFUSED_PREFIX = "Define-XML refused:";

    /** The message of the refusal of an external entity or DTD the resolver was asked for. */
    static final String RESOLUTION_REFUSED = REFUSED_PREFIX
            + " an external entity or DTD was referenced (never resolved, XXE hardening)";

    /** Refuses every external resolution; the message never names the requested location. */
    private static final XMLResolver REFUSING_RESOLVER = (aPublicId, aSystemId, aBaseUri,
            aNamespace) ->
    {
        throw new XMLStreamException(RESOLUTION_REFUSED);
    };

    private final XmlMapper xmlMapper;

    /**
     * Creates a parser whose mapper ignores unknown elements and attributes, strips attribute
     * namespaces ({@link NamespaceAgnosticAttrFactory}) and tells the Define-XML 2.0 attribute
     * forms of {@code Origin} and {@code def:Class} apart from their Define-XML 2.1 element forms.
     * A document with a {@code DOCTYPE} is refused (see the class comment).
     */
    public DefineXmlParser()
    {
        this(XMLInputFactory.newInstance());
    }


    /**
     * Creates a parser over the given StAX factory, which is hardened in place first (see
     * {@link #harden(XMLInputFactory)}). The tests use it to run the parser on more than one StAX
     * implementation.
     *
     * @param aInputFactory
     *            the StAX factory to read with; it is configured by this constructor.
     */
    DefineXmlParser(XMLInputFactory aInputFactory)
    {
        XmlFactory xmlFactory = XmlFactory.builder()//
                .xmlInputFactory(new NamespaceAgnosticAttrFactory(harden(aInputFactory)))//
                .build();
        this.xmlMapper = new XmlMapper(xmlFactory);
        // Ignore unknown properties for robustness
        this.xmlMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        // Disambiguate the v2.0 Origin attribute from the v2.1 <def:Origin> element (same local
        // name) so both bind to their respective ItemDef properties. See
        // OriginDisambiguationModule.
        this.xmlMapper.registerModule(new OriginDisambiguationModule());
        // Same collision, same cure for ItemGroupDef's def:Class (v2.0 attribute vs v2.1 element
        // with SubClass children). See ItemGroupClassDisambiguationModule.
        this.xmlMapper.registerModule(new ItemGroupClassDisambiguationModule());
    }


    /**
     * Switches DTD support and external entities off on the given factory and installs a resolver
     * that refuses every resolution. Supplying our own factory to Jackson drops Jackson's own
     * defaults (it sets them only on a factory it creates), so they are set here.
     *
     * @param aFactory
     *            the factory to harden.
     * @return the same factory.
     */
    static XMLInputFactory harden(XMLInputFactory aFactory)
    {
        aFactory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        aFactory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        aFactory.setXMLResolver(REFUSING_RESOLVER);
        return aFactory;
    }


    /**
     * Parses the Define-XML document in the given file. The file is opened and closed by this
     * method.
     *
     * @param file
     *            the define.xml file to read.
     * @return the root element of the parsed document.
     * @throws IOException
     *             when the file cannot be read, its content cannot be bound to the {@link ODM}
     *             model, or it carries a {@code DOCTYPE} (refused, see the class comment).
     */
    public ODM parse(File file) throws IOException
    {
        // Open the stream ourselves so the file handle is released on Windows.
        // XMLStreamReader.close() is not required to close the underlying source,
        // so relying on xmlMapper.readValue(File) can leave the file locked.
        try (InputStream in = new BufferedInputStream(new FileInputStream(file)))
        {
            return xmlMapper.readValue(in, ODM.class);
        }
    }


    /**
     * Parses the Define-XML document the given URI refers to. The stream opened for the URI is
     * closed by this method.
     *
     * @param aURI
     *            the location of the define.xml.
     * @return the root element of the parsed document.
     * @throws IOException
     *             when the URI cannot be opened or read, or its content cannot be bound to the
     *             {@link ODM} model.
     */
    public ODM parse(URI aURI) throws IOException
    {
        try (InputStream in = URIHelper.openStream(aURI))
        {
            return xmlMapper.readValue(in, ODM.class);
        }
    }


    /**
     * Parses the Define-XML document read from the given stream. The caller keeps ownership of the
     * stream and closes it.
     *
     * @param aStream
     *            the stream holding the define.xml content.
     * @return the root element of the parsed document.
     * @throws IOException
     *             when the stream cannot be read or its content cannot be bound to the {@link ODM}
     *             model.
     */
    public ODM parse(InputStream aStream) throws IOException
    {
        return xmlMapper.readValue(aStream, ODM.class);
    }


    /**
     * Parses the given Define-XML document text.
     *
     * @param xml
     *            the complete define.xml content.
     * @return the root element of the parsed document.
     * @throws IOException
     *             when the content cannot be parsed or bound to the {@link ODM} model.
     */
    public ODM parse(String xml) throws IOException
    {
        return xmlMapper.readValue(xml, ODM.class);
    }
}
