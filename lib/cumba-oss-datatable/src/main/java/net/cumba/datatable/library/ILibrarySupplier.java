package net.cumba.datatable.library;

import net.cumba.datatable.io.IGenericSupplier;

/**
 * A supplier of {@link ILibraryProvider}s, looked up as a service; it names the file types it
 * supports and creates the provider that reads them as libraries.
 */
public interface ILibrarySupplier extends IGenericSupplier<ILibraryProvider>
{

}
