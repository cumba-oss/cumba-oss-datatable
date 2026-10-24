package net.cumba.cdisc.define;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlText;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * The ODM {@code FormalExpression} element of a {@link MethodDef}: the expression text and the
 * {@code Context} that names the language or system it is written for. Each part is {@code null}
 * when absent from the source.
 */
@Data
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class FormalExpression
{

    // Populated by Jackson XML binding; absent in the source XML => null.
    @JacksonXmlText
    private @Nullable String value;

    @JacksonXmlProperty(isAttribute = true, localName = "Context")
    private @Nullable String context;
}
