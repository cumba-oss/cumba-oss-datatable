package net.cumba.datatable.study;

import java.util.Locale;
import java.util.function.Function;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.IDataValue;
import org.jspecify.annotations.Nullable;

/**
 * The CDISC domain code of a data set's head — the one implementation for the validation engine
 * (its {@code CdiscDomainResolver.cdiscDomainOf} delegates here, Fix #59) and the data browser's
 * managers ({@code PLAN-metadata-store-split} MS-Q4, a shared reader below the engine).
 *
 * <p>
 * Two concepts get confused under {@code IDataTable.getMetaData().getName()}:
 * </p>
 * <ul>
 * <li><b>CDISC domain code</b> — value of the {@code DOMAIN} column on row 0 (e.g. {@code LB}).
 * Authoritative for class lookup in the SDTM Model, Library-API queries, the custom-domain
 * sniffer's {@code <domain>TERM}-style topic checks, scope matching and {@code --} wildcard
 * substitution.</li>
 * <li><b>Library member name</b> — the physical file/member identifier (e.g. {@code LBHE},
 * {@code LBCH}, {@code LB1}/{@code LB2}, or just {@code LB} for non-split data). Authoritative for
 * a rule's {@code dataset_name}, runtime listener events and report rows.</li>
 * </ul>
 *
 * <p>
 * {@link #of} resolves the first. When the head has no usable {@code DOMAIN} cell (no or a blank
 * {@code DOMAIN} column, or zero rows) it asks the caller's declaration (a Define-XML's
 * {@code Domain} of the member), then falls back to {@link SplitDatasets#unsplitName(String)} on
 * the member name — which handles digit-suffix splits ({@code LB1} → {@code LB}) and SUPP/AP
 * letter-suffix splits ({@code SUPPLBHM} → {@code SUPPLBH}). For LBHE-style splits the name
 * heuristic does not recognise, the member name is returned unchanged; there the {@code DOMAIN}
 * column is the only reliable source.
 * </p>
 *
 * <p>
 * Stateless and thread-safe.
 * </p>
 */
public final class DomainOfHead
{

    private DomainOfHead()
    {
    }


    /**
     * Returns the CDISC domain code of a data set's head.
     *
     * <ol>
     * <li>The {@code DOMAIN} cell on row 0 (when the column exists, the table has a row, and the
     * value is non-missing and non-empty).</li>
     * <li>When there is no such cell and {@code aDeclaredDomain} answers a non-blank domain for the
     * member name, that declared domain ({@code PLAN-bugfix-engine-leftovers} EB2, ruling EB-Q2
     * (c), 2026-10-24) — a zero-row {@code FACE} with {@code Domain="FA"} is part of {@code FA}. ⚠
     * The declaration is <b>never</b> read for a supplemental or relationship data set (one with an
     * {@code RDOMAIN} column, or named {@code SUPP…} / {@code SQ…} in any case): Define-XML 2.1
     * requires its {@code Domain} to be the PARENT's ({@code SUPPFA} → {@code FA}), so reading it
     * would make the supplemental data set a member of its parent domain.</li>
     * <li>Else {@link SplitDatasets#unsplitName(String)} of the member name — no declaration: the
     * member stays what its name says, never a guessed prefix.</li>
     * </ol>
     *
     * @param aTable
     *            the data set; may be {@code null} (returns the empty string)
     * @param aDeclaredDomain
     *            the declared domain of a member, by member name ({@code null} answer: none
     *            declared), or {@code null} when the caller has no declaration — the engine passes
     *            the declared-domain lookup of its run inventory ({@code DatasetResolver})
     * @return the CDISC domain code, or {@code ""} when nothing can be resolved (no table, or a
     *         nameless one without a {@code DOMAIN} cell)
     */
    public static String of(@Nullable IDataTable aTable,
            @Nullable Function<String, @Nullable String> aDeclaredDomain)
    {
        if (aTable == null)
        {
            return "";
        }
        DataTableMeta meta = aTable.getMetaData();
        int domainCol = meta.getColumnIndex("DOMAIN");
        if (domainCol >= 0 && aTable.getRowCount() > 0)
        {
            IDataValue dv = aTable.getColumn(domainCol).getDataValue(0);
            if (!dv.isMissingOrInvalid())
            {
                String val = dv.getValueAsString();
                if (val != null && !val.isEmpty())
                {
                    return val;
                }
            }
        }
        String name = meta.getName();
        if (name == null || name.isEmpty())
        {
            return "";
        }
        if (aDeclaredDomain != null && !isSupplementalOrRelationship(aTable, name))
        {
            String declared = aDeclaredDomain.apply(name);
            if (declared != null && !declared.isBlank())
            {
                return declared;
            }
        }
        return SplitDatasets.unsplitName(name);
    }


    /**
     * A supplemental qualifiers or relationship data set: it carries {@code RDOMAIN}, or is named
     * {@code SUPP…} / {@code SQ…}. Its Define {@code Domain} names the parent, so it is no member
     * of that domain.
     */
    private static boolean isSupplementalOrRelationship(IDataTable aTable, String aName)
    {
        String upper = aName.toUpperCase(Locale.ROOT);
        return aTable.getMetaData().getColumnIndex("RDOMAIN") >= 0 || upper.startsWith("SUPP")
                || upper.startsWith("SQ");
    }

}
