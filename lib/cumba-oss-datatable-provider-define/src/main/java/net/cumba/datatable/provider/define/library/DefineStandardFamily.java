package net.cumba.datatable.provider.define.library;

// OSS-IDENTITY provider-define: byte-identical in cumba-datatable-cdisc and cumba-oss-datatable.
// Edit in cumba-datatable-cdisc, then copy; check_oss_identity.py fails on any divergence.

import java.util.List;
import java.util.Locale;
import net.cumba.cdisc.define.DefineSupport;
import net.cumba.cdisc.define.MetaDataVersion;
import net.cumba.cdisc.define.Standard;
import net.cumba.cdisc.define.Standards;
import net.cumba.cdisc.define.Study;
import net.cumba.datatable.help.CDT;
import org.jspecify.annotations.Nullable;

/**
 * The library name a Define-XML proposes: the <b>family</b> of its standard — {@link #SDTM},
 * {@link #ADAM}, {@link #SEND} or {@link #CDASH} — and {@link #DATA} when it names none.
 *
 * <p>
 * The owner's request (2026-11-09): a define containing SDTM / SDTMIG proposes {@code SDTM}, one
 * containing ADaM / ADaMIG proposes {@code ADAM}, and so on; these four are the only proposed
 * names, and a define without a standard proposes {@code DATA}. Every spelling of a family maps to
 * it ({@code SDTM-IG}, {@code SDTMIG-MD}, {@code ADaM-OCCDS}, {@code SENDIG-DART}, {@code cdashig},
 * …): the name is compared by its prefix after removing every character outside {@code A-Z0-9} and
 * folding to upper case ({@link #familyOf(String)}). A define naming two families proposes the
 * family of the <b>first implementation guide listed</b> ({@link #of(DefineSupport)}). Study name
 * and version are not part of the proposal; a name already taken by an open library is made unique
 * by the client ({@code _2}, {@code _3}, …), not here.
 * </p>
 *
 * <p>
 * ⚠ The family follows the document order of the implementation guides, while the library's
 * {@code StandardName} meta value names the first <b>base</b> IG (a name without a hyphen). The two
 * differ in one shape only: a hyphenated IG of one family listed before the base IG of another
 * ({@code SDTMIG-MD}, then {@code ADaMIG}) proposes {@code SDTM} while the library's standard is
 * {@code ADaMIG}. Within one family both agree. The proposal is a label; the library's standard is
 * unchanged.
 * </p>
 */
public final class DefineStandardFamily
{

    /** The SDTM family ({@code SDTM}, {@code SDTMIG}, {@code SDTMIG-MD}, …). */
    public static final String SDTM = "SDTM";

    /** The ADaM family ({@code ADaM}, {@code ADaMIG}, {@code ADaM-OCCDS}, …). */
    public static final String ADAM = "ADAM";

    /** The SEND family ({@code SEND}, {@code SENDIG}, {@code SENDIG-DART}, …). */
    public static final String SEND = "SEND";

    /** The CDASH family ({@code CDASH}, {@code CDASHIG}). */
    public static final String CDASH = "CDASH";

    /** The proposal of a define naming no standard of a family (or that cannot be read). */
    public static final String DATA = "DATA";

    /** The families, in the order their prefixes are tested (no prefix is another's prefix). */
    private static final List<String> FAMILIES = List.of(SDTM, ADAM, SEND, CDASH);

    private DefineStandardFamily()
    {
    }


    /**
     * The family a standard name belongs to: the name stripped, folded to upper case
     * ({@link Locale#ROOT}) and cleared of every character outside {@code A-Z0-9}, then matched by
     * its <b>prefix</b> against {@code SDTM}, {@code ADAM}, {@code SEND} and {@code CDASH}. A
     * prefix (not a containment) keeps an unrelated name such as {@code TIG} or {@code XSDTM} out.
     *
     * @param aStandardName
     *            a standard's name, e.g. {@code SDTMIG} or {@code ADaM-IG}; may be {@code null}.
     * @return the family, or {@code null} when the name is {@code null}, blank or of no family.
     */
    static @Nullable String familyOf(@Nullable String aStandardName)
    {
        if (aStandardName == null || aStandardName.isBlank())
        {
            return null;
        }
        String normalised = aStandardName.strip().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]",
                "");
        for (String family : FAMILIES)
        {
            if (normalised.startsWith(family))
            {
                return family;
            }
        }
        return null;
    }


    /**
     * The proposed library name of a define: the family ({@link #familyOf(String)}) of
     * <ol>
     * <li>the <b>first</b> {@code def:Standard} with {@code Type="IG"} (case-insensitive) in
     * document order whose name has a family — an IG of no family is skipped, a {@code Type="CT"}
     * entry never counts (Define-XML 2.1);</li>
     * <li>else the MetaDataVersion's {@code def:StandardName} attribute (Define-XML 2.0);</li>
     * <li>else {@link #DATA}.</li>
     * </ol>
     * Only Study 0 / MetaDataVersion 0 is read, as the library's metadata reads them; a define
     * without either proposes {@link #DATA}.
     *
     * @param aDefine
     *            the loaded define.
     * @return one of {@link #SDTM}, {@link #ADAM}, {@link #SEND}, {@link #CDASH}, {@link #DATA}.
     */
    public static String of(DefineSupport aDefine)
    {
        List<Study> studies = aDefine.getOdm().getStudies();
        if (CDT.isEmptyOrNull(studies))
        {
            return DATA;
        }
        List<MetaDataVersion> mdvs = studies.get(0).getMetaDataVersions();
        if (CDT.isEmptyOrNull(mdvs))
        {
            return DATA;
        }
        MetaDataVersion mdv = mdvs.get(0);
        String family = firstImplementationGuideFamily(mdv.getStandards());
        if (family == null)
        {
            family = familyOf(mdv.getStandardName());
        }
        return family != null ? family : DATA;
    }


    /**
     * The family of the first {@code Type="IG"} standard, in document order, that has one.
     */
    private static @Nullable String firstImplementationGuideFamily(@Nullable Standards aStandards)
    {
        if (aStandards == null || aStandards.getStandards() == null)
        {
            return null;
        }
        for (Standard s : aStandards.getStandards())
        {
            if (s != null && "IG".equalsIgnoreCase(s.getType()))
            {
                String family = familyOf(s.getName());
                if (family != null)
                {
                    return family;
                }
            }
        }
        return null;
    }
}
