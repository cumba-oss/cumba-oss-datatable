package net.cumba.datatable.study;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.cumba.cdisc.metadata.store.standards.CustomDomainClassDetector;
import net.cumba.cdisc.metadata.store.standards.HeadFacts;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.metadata.IColumnMetadata;
import net.cumba.datatable.metadata.IDataTableMetadata;
import org.jspecify.annotations.Nullable;

/**
 * Reads a data set's head into the value facts the store's standards API takes ({@link HeadFacts}):
 * its CDISC domain code, its member name, its column names in order and whether it matches them
 * case-sensitively. A factory only — the record and every answer built from it live in
 * {@code cumba-cdisc} (PLAN-metadata-store-split P4, MS-Q4 / MS-Q6).
 *
 * <p>
 * Also the head side of the custom-domain class sniffer:
 * {@link #detectClass(IDataTableMetadata, String)} reads a metadata table's columns and asks the
 * value-keyed {@link CustomDomainClassDetector}.
 * </p>
 */
public final class HeadFactsOf
{

    private HeadFactsOf()
    {
    }


    /**
     * The head facts of {@code aHead}, its CDISC domain read as {@link DomainOfHead#of} reads it
     * with no declaration.
     *
     * @param aHead
     *            the data set
     * @return its head facts; a domain that cannot be resolved is {@code null}
     */
    public static HeadFacts of(IDataTable aHead)
    {
        String domain = DomainOfHead.of(aHead, null);
        return of(aHead, domain.isEmpty() ? null : domain);
    }


    /**
     * The head facts of {@code aHead} under the CDISC domain the caller resolved (the engine
     * resolves it against its run inventory).
     *
     * @param aHead
     *            the data set
     * @param aCdiscDomain
     *            the CDISC domain code, or {@code null} when none is known
     * @return its head facts
     */
    public static HeadFacts of(IDataTable aHead, @Nullable String aCdiscDomain)
    {
        DataTableMeta meta = aHead.getMetaData();
        int n = meta.getColumnCount();
        List<String> columns = new ArrayList<>(n);
        for (int i = 0; i < n; i++)
        {
            columns.add(meta.getColumn(i).getName());
        }
        return new HeadFacts(aCdiscDomain, meta.getName(), columns,
                meta.isColumnNameCaseSensitive());
    }


    /**
     * Fix #41 custom-domain sniff over a metadata table's columns: the value-keyed
     * {@link CustomDomainClassDetector#detectClass(Set, String)} over the table's column names.
     *
     * @param meta
     *            the dataset metadata, or {@code null} (answers {@code null})
     * @param domain
     *            the domain code used as the topic-variable prefix (e.g. {@code XX} matches
     *            {@code XXTERM})
     * @return the detected class, or {@code null} when no signature matches
     */
    public static @Nullable String detectClass(@Nullable IDataTableMetadata meta, String domain)
    {
        if (meta == null)
        {
            return null;
        }
        Set<String> names = new HashSet<>();
        for (IColumnMetadata col : meta.getColumns())
        {
            names.add(col.getName());
        }
        return CustomDomainClassDetector.detectClass(names, domain);
    }
}
