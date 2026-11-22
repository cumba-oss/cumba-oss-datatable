package net.cumba.datatable.study;

import java.util.Locale;
import java.util.Set;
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
 * ⚠ A data set the SDTM Model names — {@code SUPP…} / {@code SQ…} or one of
 * {@link #MODEL_NAMED_DATASETS} — has no {@code DOMAIN} variable at any SDTM version, so its
 * {@code DOMAIN} cell is an extra variable, never its identity ({@link #namedByTheModel};
 * {@code PLAN-engine-gap-model-column-order-supp-relrec} MCO-D3): a RELREC carrying
 * {@code DOMAIN=AE} stays RELREC. The engine's scope reader
 * ({@code DatasetIdentity.unsplitNameFromData}) asks the same predicate.
 * </p>
 *
 * <p>
 * Stateless and thread-safe.
 * </p>
 */
public final class DomainOfHead
{

    /**
     * The SDTM Model's datasets that list no {@code DOMAIN} variable at any version that defines
     * them, SUPPQUAL aside (the {@code SUPP…} / {@code SQ…} prefix family): SDTM 1.2 RELREC; 1.3
     * POOLDEF; 1.4 RELSUB, APRELSUB; 2.0 RELSPEC; 2.1 RELREF. DR, though a Relationship-class
     * dataset from SDTM 1.7, lists {@code DOMAIN} and is a domain. Recomputed per Model version
     * from the store by the corpus's {@code ModelNamedDatasetsRosterTest}
     * ({@code PLAN-engine-gap-model-column-order-supp-relrec} MCO-D4 / MCO-T7).
     */
    public static final Set<String> MODEL_NAMED_DATASETS = Set.of("APRELSUB", "POOLDEF", "RELREC",
            "RELREF", "RELSPEC", "RELSUB");

    private DomainOfHead()
    {
    }


    /**
     * Whether a data set named {@code aName} is one the SDTM Model names, whose {@code DOMAIN} cell
     * (an extra variable: no Model version gives it one) never re-identifies it: a {@code SUPP…} /
     * {@code SQ…} name in any case, or an unsplit name in {@link #MODEL_NAMED_DATASETS}
     * ({@code RELREC}, {@code RELREC1}, {@code relsub}).
     *
     * @param aName
     *            the member name; {@code null} or empty answers {@code false}
     * @return {@code true} for a Model-named data set
     */
    public static boolean namedByTheModel(@Nullable String aName)
    {
        if (aName == null || aName.isEmpty())
        {
            return false;
        }
        String upper = aName.toUpperCase(Locale.ROOT);
        return upper.startsWith("SUPP") || upper.startsWith("SQ")
                || MODEL_NAMED_DATASETS.contains(SplitDatasets.unsplitName(upper));
    }


    /**
     * Returns the CDISC domain code of a data set's head.
     *
     * <ol>
     * <li>The {@code DOMAIN} cell on row 0 (when the column exists, the table has a row, and the
     * value is non-missing and non-empty) — never for a data set the SDTM Model names
     * ({@link #namedByTheModel}: {@code SUPP…}, {@code SQ…}, RELREC, RELSUB, …), which has no
     * {@code DOMAIN} variable; there the cell is an extra variable.</li>
     * <li>When there is no such cell and {@code aDeclaredDomain} answers a non-blank domain for the
     * member name, that declared domain ({@code PLAN-bugfix-engine-leftovers} EB2, ruling EB-Q2
     * (c), 2026-10-24) — a zero-row {@code FACE} with {@code Domain="FA"} is part of {@code FA}. ⚠
     * The declaration is <b>never</b> read for a supplemental or relationship data set (one with an
     * {@code RDOMAIN} column, or named {@code SUPP…} / {@code SQ…} in any case, or another data set
     * the SDTM Model names, {@link #namedByTheModel}): Define-XML 2.1 requires its {@code Domain}
     * to be the PARENT's ({@code SUPPFA} → {@code FA}), so reading it would make the supplemental
     * data set a member of its parent domain.</li>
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
        String name = meta.getName();
        int domainCol = meta.getColumnIndex("DOMAIN");
        if (domainCol >= 0 && aTable.getRowCount() > 0 && !namedByTheModel(name))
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
     * A supplemental qualifiers or relationship data set: it carries {@code RDOMAIN}, or is one the
     * SDTM Model names ({@link #namedByTheModel}: {@code SUPP…} / {@code SQ…}, RELREC, RELSUB,
     * RELSPEC, RELREF, POOLDEF, APRELSUB — the relationship data sets without an {@code RDOMAIN}
     * column too, MCO-D3). Its Define {@code Domain} names the parent, so it is no member of that
     * domain.
     */
    private static boolean isSupplementalOrRelationship(IDataTable aTable, String aName)
    {
        return aTable.getMetaData().getColumnIndex("RDOMAIN") >= 0 || namedByTheModel(aName);
    }

}
