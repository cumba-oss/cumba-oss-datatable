package net.cumba.datatable.provider.xlsx.library;

import java.net.URI;
import java.util.List;
import java.util.stream.Stream;
import lombok.Setter;
import net.cumba.datatable.impl.library.AbstractDataTableLibrary;
import net.cumba.datatable.io.FileInfo;
import org.jspecify.annotations.Nullable;

/**
 * A library view of one {@code .xlsx} workbook; each sheet is one {@link ExcelLibraryMember}.
 */
public class ExcelLibrary extends AbstractDataTableLibrary
{

    @Setter
    private @Nullable List<ExcelLibraryMember> members;

    /**
     * Creates the library. The members are empty until set through {@code setMembers}.
     *
     * @param aName
     *            the library name
     * @param aLabel
     *            the library label
     * @param aUri
     *            the URI of the workbook; the library's identity
     * @param aFileInfo
     *            the file type the library was opened as
     */
    public ExcelLibrary(String aName, String aLabel, URI aUri, FileInfo aFileInfo)
    {
        super(aName, aLabel, aUri, aFileInfo);
    }


    @Override
    public String getType()
    {
        return "Excel";
    }


    public Stream<ExcelLibraryMember> getMembers()
    {
        return members != null ? members.stream() : Stream.empty();
    }

}
