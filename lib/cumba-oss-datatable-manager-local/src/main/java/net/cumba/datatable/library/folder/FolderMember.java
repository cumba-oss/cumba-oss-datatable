package net.cumba.datatable.library.folder;

import java.io.IOException;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import lombok.CustomLog;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.impl.provider.DataTableProviderFactory;
import net.cumba.datatable.library.ILibraryMember;
import org.jspecify.annotations.Nullable;

/**
 * A member of a {@link FolderLibrary}: one data file in the library's folder. Its name is the file
 * name without its last extension, upper-cased; it has no label. Two members are equal when they
 * belong to the same library and denote the same file.
 */
@CustomLog
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class FolderMember implements ILibraryMember
{

    @Getter
    @EqualsAndHashCode.Include
    private final FolderLibrary library;

    @EqualsAndHashCode.Include
    private final Path file;

    @Getter
    private final String name;

    private @Nullable List<DataTableColumnMeta> columns;

    /**
     * Creates the member for the given file. The file is not read here; its columns are read on the
     * first call to {@link #getColumns()}.
     *
     * @param aLibrary
     *            the library the member belongs to.
     * @param aFile
     *            the data file the member stands for.
     */
    public FolderMember(FolderLibrary aLibrary, Path aFile)
    {
        library = aLibrary;
        file = aFile;
        String fileName = aFile.getFileName() != null ? aFile.getFileName().toString()
                : aFile.toString();
        name = CDT.getBeforeLast(fileName, '.').toUpperCase(Locale.ROOT);
    }


    @Override
    public @Nullable String getLabel()
    {
        return null;
    }


    @Override
    public URI getUri()
    {
        return file.toUri();
    }


    public List<DataTableColumnMeta> getColumns()
    {
        if (columns == null)
        {
            columns = loadColumns();
        }
        return columns;
    }


    /**
     * Read the member's column metadata straight from the data file via the data-table provider.
     * Passes a {@code null} metadata library on purpose: the columns reflect the <b>actual
     * data</b>, not what an attached metadata library (e.g. a Define-XML) expects. Returns an empty
     * list if the file cannot be read as a data table (DL25: this used to be a stub that answered
     * an empty list for every member, where the internal twin reads the columns).
     */
    private List<DataTableColumnMeta> loadColumns()
    {
        try
        {
            DataTableMeta meta = DataTableProviderFactory.getFactory().provideMetaData(this,
                    getFileInfo(), null, Collections.emptyMap());
            if (meta != null)
            {
                return new ArrayList<>(Arrays.asList(meta.getColumns()));
            }
        }
        catch (IOException | RuntimeException ex)
        {
            // WARNING, not DEBUG: the shipped logging.properties runs the root logger at INFO, and
            // an empty column list is a legitimate-looking answer that flows into column pickers
            // and metadata comparisons — a member that cannot be read must not be
            // indistinguishable from one with no columns.
            LOGGER.log(Level.WARNING,
                    "Could not read columns for library member " + name + ": " + ex.getMessage(),
                    ex);
        }
        return new ArrayList<>();
    }

}
