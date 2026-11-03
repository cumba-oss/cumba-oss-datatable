package net.cumba.cdisc.metadata.store.seed.codetable;

import java.util.List;
import net.cumba.cdisc.metadata.store.CodetableRole;
import org.jspecify.annotations.Nullable;

/**
 * The closed role roster (PLAN-corej-engine-sdtm-increment-gaps ENG-D15, review M2), keyed on the
 * paired codelist's SUBMISSION VALUE as the column header names it, measured over the CDISC
 * codetable mapping files (P0 (b) census). A codelist off the roster reads
 * {@link CodetableRole#UNCLASSIFIED} and the seed reports it.
 *
 * <p>
 * ⚠ Header words are NOT the classifier: the result headers of SC {@code SEX}, {@code EMPSTAT},
 * {@code LAT}, {@code SETTING}, {@code RISKSOC}, {@code PRITBCON}, {@code CCINVTYP},
 * {@code SEXORIRS}, RP {@code MODDLV} and TR {@code DPETSCRS} say neither "Response" nor "Result".
 * ⚠ The default fails toward silence: a column read as {@code RESULT} by mistake would make a test
 * paired only with units (DD {@code AGEDTH} → {@code AGEU}) fire on every number. A codetable's
 * "Additional Response Codelists" entries are results by the column's own definition and are not
 * looked up here.
 * </p>
 */
public final class CodetableRoles
{

    /** Unit codelists: the test's result unit. */
    public static final List<String> UNIT = List.of("AGEU", "UNIT", "VSRESU");

    /**
     * Codelists that pair a test with another variable: GF test detail ({@code GFTSTDTL}) and
     * analytical method ({@code GFANMET}), VS position ({@code VSPOS}) and location
     * ({@code VSLOC}).
     */
    public static final List<String> UNCLASSIFIED = List.of("GFANMET", "GFTSDTL", "LOC",
            "POSITION");

    /** Result codelists: the test's result values. */
    public static final List<String> RESULT = List.of("ACSPCAT", "CADPRSN", "CADSYMP", "CARTDOM",
            "CCINVTYP", "CMSPSTAT", "CONROL", "CRYDFMAN", "CSLVLNIM", "CTAUGRS", "CVFARS",
            "CVPRCIND", "CVSLDEXT", "DPETSCRS", "EGSTRESC", "EMPSTAT", "FDATSRS", "GENIDENT",
            "GRSTNLOC", "HESTRESC", "INTMODEL", "INTTYPE", "ISXDXRS", "LAT", "MARISTAT", "MCRCSPTM",
            "MDTSTAGE", "MODDLV", "MPSTATRS", "NORMABNM", "NSYSPCID", "NY", "OBSSMO", "OBSSSM",
            "OBSSTP", "ONCRSR", "PRITBCON", "PRURGNCY", "RISKSOC", "RSKASMT", "SDTHSDTP",
            "SDTMDVRS", "SDTMIGRS", "SDTMVRS", "SETTING", "SEX", "SEXABRTH", "SEXORIRS", "SEXPOP",
            "SIZE", "SKINCLAS", "SKINTYP", "SSTATRS", "STYPE", "TBLIND", "TCNTRL", "TINDTP",
            "TPHASE", "TRPROPRS", "TTYPE", "TUIDRS");

    private CodetableRoles()
    {
    }


    /**
     * The role of a paired codelist column.
     *
     * @param aSubmissionValue
     *            the codelist's submission value, or {@code null} when the header names none
     * @return its role; {@link CodetableRole#UNCLASSIFIED} off the roster
     */
    public static CodetableRole roleOf(@Nullable String aSubmissionValue)
    {
        if (aSubmissionValue != null && UNIT.contains(aSubmissionValue))
        {
            return CodetableRole.UNIT;
        }
        if (aSubmissionValue != null && RESULT.contains(aSubmissionValue))
        {
            return CodetableRole.RESULT;
        }
        return CodetableRole.UNCLASSIFIED;
    }


    /**
     * Whether a codelist is on the roster (in any of the three lists).
     *
     * @param aSubmissionValue
     *            the codelist's submission value, or {@code null}
     * @return {@code true} when the roster names it
     */
    public static boolean onRoster(@Nullable String aSubmissionValue)
    {
        return aSubmissionValue != null && (UNIT.contains(aSubmissionValue)
                || RESULT.contains(aSubmissionValue) || UNCLASSIFIED.contains(aSubmissionValue));
    }
}
