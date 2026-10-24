package net.cumba.cdisc.define;

/**
 * Thrown when a Define-XML version conversion cannot be performed: the input version cannot be
 * determined and was not supplied, a downgrade was requested, no conversion path exists, or a
 * fidelity warning was raised while strict ({@code failOnWarning}) mode is active.
 */
public class DefineConversionException extends RuntimeException
{

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message that names the conversion problem.
     *
     * @param message
     *            the description of why the conversion cannot be performed.
     */
    public DefineConversionException(String message)
    {
        super(message);
    }


    /**
     * Creates the exception with a message and the failure that caused it.
     *
     * @param message
     *            the description of why the conversion cannot be performed.
     * @param cause
     *            the underlying failure.
     */
    public DefineConversionException(String message, Throwable cause)
    {
        super(message, cause);
    }

}
