package net.cumba.datatable.provider.sas.xpt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.List;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryMember;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryProvider;
import org.junit.jupiter.api.Test;

/**
 * PLAN-bugfix-label-trimming-backlog LBT-2: a leading blank of an XPT label reaches the column and
 * table metadata, through the table provider (load and metadata read) and the library provider
 * alike. Oracle: SAS 9.4 wrote {@code lead_blank_labels.xpt} and reads its labels back as asserted
 * here (the fixture's source directory in {@code cumba-formats} has the programme and the README);
 * ReadStat ({@code pyreadstat.read_xport}) reads the same labels, as the {@code 01_plain} fixtures
 * require ({@link XptRealFileValueTest}).
 */
class XptLabelBlanksTest
{

    private static File fixture()
    {
        File f = new File(System.getProperty("repoRoot"),
                "testdata/xpt/01_plain/lead_blank_labels.xpt");
        assertTrue(f.isFile(), f::getAbsolutePath);
        return f;
    }


    @Test
    void theTableProviderDeliversTheLabelsAsSasReadsThem() throws IOException
    {
        IDataTable table = new XptTableProvider().provide(fixture().toURI(),
                XptProviderSupplier.FI_XPT);
        assertLabels(table.getMetaData());
        assertLabels(new XptTableProvider().provideMetaData(fixture().toURI(),
                XptProviderSupplier.FI_XPT));
    }


    @Test
    void theLibraryProviderDeliversTheLabelsAsSasReadsThem() throws IOException
    {
        try (IDataTableLibrary lib = new XptLibraryProvider().provide(fixture().toURI(),
                XptProviderSupplier.FI_XPT))
        {
            List<XptLibraryMember> members = ((XptLibrary) lib).getMembers().toList();
            assertEquals(1, members.size());
            assertEquals("  Lead DS sas", members.get(0).getLabel(), "the member label");
            DataTableColumnMeta[] columns = members.get(0).getColumns();
            assertEquals("  Lead x sas", columns[0].getLabel());
            assertEquals("Trail y sas", columns[1].getLabel());
        }
    }


    private static void assertLabels(DataTableMeta aMeta)
    {
        assertEquals("  Lead DS sas", aMeta.getLabel(), "the data set label keeps its blanks");
        assertEquals("X", aMeta.getColumn(0).getName());
        assertEquals("  Lead x sas", aMeta.getColumn(0).getLabel(), "a leading blank is content");
        assertEquals("Trail y sas", aMeta.getColumn(1).getLabel(), "trailing blanks are padding");
    }
}
