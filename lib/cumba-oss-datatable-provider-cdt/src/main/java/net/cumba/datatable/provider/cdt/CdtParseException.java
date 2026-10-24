package net.cumba.datatable.provider.cdt;

/**
 * Thrown by {@link CdtParser} when a {@code .cdt} file cannot be parsed.
 */
public class CdtParseException extends RuntimeException
{

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for a parse failure without an underlying cause.
     *
     * @param aMessage
     *            what is wrong with the input, and where
     */
    public CdtParseException(String aMessage)
    {
        super(aMessage);
    }


    /**
     * Creates the exception for a parse failure caused by another exception.
     *
     * @param aMessage
     *            what is wrong with the input, and where
     * @param aCause
     *            the exception that made the input unparseable
     */
    public CdtParseException(String aMessage, Throwable aCause)
    {
        super(aMessage, aCause);
    }
}
