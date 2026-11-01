package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.DataTableMeta.DataTableMetaBuilder;
import org.jspecify.annotations.Nullable;

/**
 * The table-metadata pair a provider records about the charset it decoded a table's text with —
 * {@value #META_KEY_ENCODING} and {@value #META_KEY_ENCODING_SOURCE} — and the agreement rule a
 * view over several tables carries it by ({@code PLAN-datatable-api-for-engine-mq13} R4: the
 * contract home of what the implementation's {@code DataTableMetaSupport} publishes under the same
 * names and delegates to, so a contract view such as {@code UnionDataTable} needs no implementation
 * class). The meaning of each key and value is documented on {@code DataTableMetaSupport}, whose
 * constants are these.
 */
public final class DataTableMetaEncodings
{

    /** The charset the provider decoded the table's text with, or {@value #ENCODING_MIXED}. */
    public static final String META_KEY_ENCODING = "Encoding";

    /**
     * Where {@value #META_KEY_ENCODING} came from (one of the {@code ENCODING_SOURCE_*} values).
     */
    public static final String META_KEY_ENCODING_SOURCE = "EncodingSource";

    /** The {@value #META_KEY_ENCODING} of a table whose strings decoded with several charsets. */
    public static final String ENCODING_MIXED = "MIXED";

    /** The file declares the charset. */
    public static final String ENCODING_SOURCE_DECLARED = "DECLARED";

    /** The format fixes the charset. */
    public static final String ENCODING_SOURCE_FORMAT = "FORMAT";

    /** A charset other than the default was requested through the provider's charset property. */
    public static final String ENCODING_SOURCE_CONFIGURED = "CONFIGURED";

    /** The provider's default charset (nothing declared or requested, or a fallback). */
    public static final String ENCODING_SOURCE_DEFAULT = "DEFAULT";

    private DataTableMetaEncodings()
    {
    }


    /**
     * Adds to {@code aBuilder} the {@value #META_KEY_ENCODING} / {@value #META_KEY_ENCODING_SOURCE}
     * pair a view over several tables carries (owner ruling B2-Q4 ⓐ, 2026-10-16) — always both keys
     * or neither:
     * <ul>
     * <li>{@value #META_KEY_ENCODING}: the members' common value when every member reports the same
     * one, {@value #ENCODING_MIXED} when they differ; <b>none</b> when any member reports none (a
     * view whose rows came partly from text of unknown charset has no charset to claim).</li>
     * <li>{@value #META_KEY_ENCODING_SOURCE}: the members' common value when they agree, else the
     * least certain one present ({@value #ENCODING_SOURCE_DEFAULT} &lt;
     * {@value #ENCODING_SOURCE_CONFIGURED} &lt; {@value #ENCODING_SOURCE_FORMAT} &lt;
     * {@value #ENCODING_SOURCE_DECLARED}; a value outside that vocabulary counts as less certain
     * than all of them and is carried as it is).</li>
     * </ul>
     * A member counts as reporting an encoding only when it carries <b>both</b> keys as strings.
     *
     * <p>
     * The builder must not already hold either key: {@code addMetaData} keeps the <b>first</b>
     * value of a duplicate key, so a copied member pair would shadow the agreed one — strip it with
     * {@link #withoutEncoding(Object[])} first.
     * </p>
     *
     * @param aBuilder
     *            the view's metadata builder.
     * @param aMembers
     *            the members' metadata, at least one.
     */
    public static void putAgreedEncoding(DataTableMetaBuilder aBuilder, DataTableMeta... aMembers)
    {
        String encoding = null;
        String source = null;
        for (DataTableMeta member : aMembers)
        {
            if (!(member.getMetaData(META_KEY_ENCODING) instanceof String memberEncoding)
                    || !(member
                            .getMetaData(META_KEY_ENCODING_SOURCE) instanceof String memberSource))
            {
                return;
            }
            if (encoding == null || source == null)
            {
                encoding = memberEncoding;
                source = memberSource;
                continue;
            }
            if (!encoding.equals(memberEncoding))
            {
                encoding = ENCODING_MIXED;
            }
            if (encodingSourceCertainty(memberSource) < encodingSourceCertainty(source))
            {
                source = memberSource;
            }
        }
        if (encoding != null && source != null)
        {
            aBuilder.addMetaData(META_KEY_ENCODING, encoding);
            aBuilder.addMetaData(META_KEY_ENCODING_SOURCE, source);
        }
    }


    /**
     * A copy of a {@code [key, value, …]} custom-metadata table without the
     * {@value #META_KEY_ENCODING} / {@value #META_KEY_ENCODING_SOURCE} entries — the input
     * {@link #putAgreedEncoding(DataTableMetaBuilder, DataTableMeta...)} needs when a view starts
     * from a member's metadata.
     *
     * @param aMetaTable
     *            the table, as {@link DataTableMeta#getMetaTable()} returns it; may be
     *            {@code null}.
     * @return the filtered copy, or {@code null} when nothing is left.
     */
    public static Object @Nullable [] withoutEncoding(Object @Nullable [] aMetaTable)
    {
        if (aMetaTable == null)
        {
            return null;
        }
        List<Object> kept = new ArrayList<>(aMetaTable.length);
        for (int i = 0; i + 1 < aMetaTable.length; i += 2)
        {
            Object key = aMetaTable[i];
            if (!META_KEY_ENCODING.equals(key) && !META_KEY_ENCODING_SOURCE.equals(key))
            {
                kept.add(key);
                kept.add(aMetaTable[i + 1]);
            }
        }
        return kept.isEmpty() ? null : kept.toArray();
    }


    /**
     * The certainty rank of an {@value #META_KEY_ENCODING_SOURCE} value: {@code DEFAULT} 0,
     * {@code CONFIGURED} 1, {@code FORMAT} 2, {@code DECLARED} 3, anything else -1.
     *
     * @param aSource
     *            the source value.
     * @return its rank; lower is less certain.
     */
    private static int encodingSourceCertainty(String aSource)
    {
        return switch (aSource)
        {
        case ENCODING_SOURCE_DEFAULT -> 0;
        case ENCODING_SOURCE_CONFIGURED -> 1;
        case ENCODING_SOURCE_FORMAT -> 2;
        case ENCODING_SOURCE_DECLARED -> 3;
        default -> -1;
        };
    }
}
