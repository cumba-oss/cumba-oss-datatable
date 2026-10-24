package net.cumba.datatable.impl.library;

import net.cumba.datatable.library.ILibraryProvider;

/**
 * Base class of an {@link ILibraryProvider} that holds the provider's name and description, which
 * the subclass constructor sets.
 */
// name/description are non-null logical properties populated by subclasses through the protected
// setters after construction; NullAway cannot see that deferred init, so suppress its check.
@SuppressWarnings("NullAway.Init")
public abstract class AbstractLibraryProvider implements ILibraryProvider
{

    private String name;

    private String description;

    @Override
    public String getName()
    {
        return name;
    }


    /**
     * Set the provider's name. Final, because subclass constructors call it.
     *
     * @param aName
     *            the name returned by {@link #getName()}.
     */
    protected final void setName(String aName)
    {
        name = aName;
    }


    @Override
    public String getDescription()
    {
        return description;
    }


    /**
     * Set the provider's description. Final, because subclass constructors call it.
     *
     * @param aDescription
     *            the description returned by {@link #getDescription()}.
     */
    protected final void setDescription(String aDescription)
    {
        description = aDescription;
    }
}
