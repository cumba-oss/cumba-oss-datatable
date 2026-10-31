package net.cumba.datatable.provider.sas.sas7bdat;

import java.util.List;

import lombok.Getter;

/**
 * Holds a single BDAT observation (row) as a raw byte buffer together with the list of variable
 * parsers that can extract typed values from it.
 */
public class BdatObservation
{

    @Getter
    private final List<BdatVarParser> parsers;

    private final byte[] buffer;

    /** The 1-based table row of this observation (deleted rows not counted). */
    @Getter
    private final long row;

    /**
     * Create a new observation from the given parsers and byte buffer.
     *
     * @param aParsers
     *            the variable parsers for extracting column values.
     * @param aBuffer
     *            the raw observation byte data.
     * @param aRow
     *            the 1-based table row of the observation, named when a value does not decode
     */
    public BdatObservation(List<BdatVarParser> aParsers, byte[] aBuffer, long aRow)
    {
        parsers = aParsers;
        buffer = aBuffer;
        row = aRow;
    }


    /**
     * Get the value of the variable at the given column index.
     *
     * @param aIndex
     *            the column index.
     * @return the parsed value.
     */
    public Object getValue(int aIndex)
    {
        return parsers.get(aIndex).getValue(buffer);
    }
}
