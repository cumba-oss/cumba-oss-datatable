package net.cumba.datatable.library.folder;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import lombok.CustomLog;
import lombok.Getter;
import net.cumba.datatable.impl.library.AbstractDataTableLibrary;
import net.cumba.datatable.impl.library.LibraryMemberComparator;
import net.cumba.datatable.impl.provider.DataTableProviderFactory;
import net.cumba.datatable.io.FileInfo;

/**
 * A data table library over a local folder: its members ({@link FolderMember}) are the data files
 * directly in the folder.
 */
@CustomLog
public class FolderLibrary extends AbstractDataTableLibrary
{

    @Getter
    private final Path folder;

    private final FileInfo fileInfo;

    private final Pattern fileInfoPattern;

    /**
     * Creates a library for the given folder, named after the folder's own name.
     *
     * @param aFolder
     *            the folder; it is not checked to exist or to be a directory.
     */
    public FolderLibrary(File aFolder)
    {
        this(aFolder.toPath(), aFolder.getName());
    }


    /**
     * Creates a library for the given folder, named after the last element of the path (the whole
     * path when it has none, as for a root).
     *
     * @param aFolder
     *            the folder; it is not checked to exist or to be a directory.
     */
    public FolderLibrary(Path aFolder)
    {
        this(aFolder, aFolder.getFileName() != null ? aFolder.getFileName().toString()
                : aFolder.toString());
    }


    /**
     * Creates a library for the given folder under the given name, which is also its label. The
     * file-name pattern members must match is taken from the data table providers registered at
     * this point.
     *
     * @param aFolder
     *            the folder; it is not checked to exist or to be a directory.
     * @param aName
     *            the library name and label.
     */
    public FolderLibrary(Path aFolder, String aName)
    {
        this(aFolder, aName, DataTableProviderFactory.getFactory().getFileInfos());
    }


    /**
     * {@link #FolderLibrary(Path, String)} over the given table types instead of the registered
     * ones (the member pattern is their combination).
     */
    FolderLibrary(Path aFolder, String aName, List<FileInfo> aTableInfos)
    {
        super(aName, aName, aFolder.toUri(), FolderLibrarySupplier.FI_FOLDER);
        folder = aFolder;
        fileInfo = FileInfo.createCombined(aTableInfos);
        fileInfoPattern = Pattern.compile(fileInfo.getFileNamePattern());
    }


    @Override
    public String getType()
    {
        return "folder";
    }


    /**
     * Lists the members of the library, read from the folder on every call. A member is every entry
     * directly in the folder that is not a directory (no subfolders, but any other entry type
     * counts) whose file name (as it is) matches the combined file-name pattern of the data table
     * providers registered when the library was created. The members are sorted by
     * {@code LibraryMemberComparator}.
     *
     * @return the members; empty, with a warning logged, when the folder cannot be opened for
     *         listing, never {@code null}. An I/O error while iterating the opened folder is not
     *         caught: its {@link java.nio.file.DirectoryIteratorException} propagates to the
     *         caller.
     */
    public Stream<FolderMember> getMembers()
    {
        List<FolderMember> members = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, this::acceptFile))
        {
            for (Path entry : stream)
            {
                members.add(new FolderMember(this, entry));
            }
        }
        catch (IOException ex)
        {
            LOGGER.log(System.Logger.Level.WARNING, "Failed to list folder: {0}", folder, ex);
            return Stream.empty();
        }
        members.sort(new LibraryMemberComparator());
        return members.stream();
    }


    private boolean acceptFile(Path aPath)
    {
        // Accept every entry that is not a directory and whose name matches the file pattern.
        // Files.isDirectory follows links and answers false when the type cannot be read (a
        // dangling or looping link, an entry removed since the listing, a folder without search
        // permission), so such an entry is accepted by its name. The default provider throws
        // nothing here; the catch only guards a provider that throws an unchecked exception.
        // Not refused via readAttributes: that would turn every unreadable entry into a hidden
        // member and a second system call per entry on the listing's hot path, for a case the
        // provider's own open then reports anyway.
        try
        {
            if (Files.isDirectory(aPath))
            {
                return false;
            }
        }
        catch (Exception _)
        {
            return false;
        }
        // the name as it is: the combined pattern carries each type's own case flags (the
        // extension group is (?i), a case-sensitive alternative keeps its case - RV-P08)
        return fileInfoPattern.matcher(aPath.getFileName().toString()).matches();
    }

}
