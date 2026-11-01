package net.cumba.datatable;

import static net.cumba.datatable.DataTableMetaEncodings.ENCODING_MIXED;
import static net.cumba.datatable.DataTableMetaEncodings.META_KEY_ENCODING;
import static net.cumba.datatable.DataTableMetaEncodings.META_KEY_ENCODING_SOURCE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * {@link DataTableMetaEncodings} in the contract module ({@code PLAN-datatable-api-for-engine-mq13}
 * T2): the custom-metadata filter a view uses before it adds the agreed encoding, and the agreement
 * rule's tie between two sources outside the vocabulary.
 */
class DataTableMetaEncodingsTest
{

    private static DataTableMeta member(String aEncoding, String aSource)
    {
        return DataTableMeta.builder().name("M").columns(new DataTableColumnMeta[0])
                .addMetaData(META_KEY_ENCODING, aEncoding)
                .addMetaData(META_KEY_ENCODING_SOURCE, aSource).build();
    }


    @Test
    void withoutEncoding_dropsExactlyTheTwoEncodingPairs_keepingOrder()
    {
        assertNull(DataTableMetaEncodings.withoutEncoding(null));
        assertArrayEquals(new Object[]
        {
                "A", 1, "B", "x"
        }, DataTableMetaEncodings.withoutEncoding(new Object[]
        {
                "A", 1, META_KEY_ENCODING, "UTF-8", "B", "x", META_KEY_ENCODING_SOURCE, "DECLARED"
        }));
        assertArrayEquals(new Object[]
        {
                "A", 1
        }, DataTableMetaEncodings.withoutEncoding(new Object[]
        {
                "A", 1
        }));
        assertNull(DataTableMetaEncodings.withoutEncoding(new Object[]
        {
                META_KEY_ENCODING, "UTF-8", META_KEY_ENCODING_SOURCE, "DEFAULT"
        }), "nothing left is no table");
        assertNull(DataTableMetaEncodings.withoutEncoding(new Object[0]));
        assertArrayEquals(new Object[]
        {
                "A", 1
        }, DataTableMetaEncodings.withoutEncoding(new Object[]
        {
                "A", 1, "DANGLING"
        }), "a key without a value is not a pair");
        assertNull(DataTableMetaEncodings.withoutEncoding(new Object[]
        {
                "DANGLING"
        }));
    }


    @Test
    void twoUnknownSources_keepTheFirst_andDifferentEncodingsAreMixed()
    {
        DataTableMeta.DataTableMetaBuilder b = DataTableMeta.builder().name("V")
                .columns(new DataTableColumnMeta[0]);
        DataTableMetaEncodings.putAgreedEncoding(b, member("UTF-8", "X-ONE"),
                member("ISO-8859-1", "X-TWO"));
        DataTableMeta v = b.build();
        assertEquals(ENCODING_MIXED, v.getMetaData(META_KEY_ENCODING));
        assertEquals("X-ONE", v.getMetaData(META_KEY_ENCODING_SOURCE),
                "equally uncertain: the first stays");
    }


    @Test
    void aMoreCertainLaterSource_doesNotReplaceALessCertainEarlierOne()
    {
        DataTableMeta.DataTableMetaBuilder b = DataTableMeta.builder().name("V")
                .columns(new DataTableColumnMeta[0]);
        DataTableMetaEncodings.putAgreedEncoding(b, member("UTF-8", "DEFAULT"),
                member("UTF-8", "DECLARED"), member("UTF-8", "FORMAT"));
        DataTableMeta v = b.build();
        assertEquals("UTF-8", v.getMetaData(META_KEY_ENCODING));
        assertEquals("DEFAULT", v.getMetaData(META_KEY_ENCODING_SOURCE));
    }
}
