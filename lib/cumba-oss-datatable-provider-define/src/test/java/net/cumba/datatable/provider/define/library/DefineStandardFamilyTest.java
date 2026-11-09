package net.cumba.datatable.provider.define.library;

// OSS-IDENTITY provider-define: byte-identical in cumba-datatable-cdisc and cumba-oss-datatable.
// Edit in cumba-datatable-cdisc, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.cumba.cdisc.define.DefineSupport;
import net.cumba.cdisc.define.MetaDataVersion;
import net.cumba.cdisc.define.ODM;
import net.cumba.cdisc.define.Standard;
import net.cumba.cdisc.define.Standards;
import net.cumba.cdisc.define.Study;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link DefineStandardFamily}: the family rule ({@code familyOf}, SN-T1) and which standard of a
 * define names the proposal ({@code of}, SN-T2) — the owner's request of 2026-11-09 (SDTM, ADAM,
 * SEND, CDASH, else DATA; two families: the first implementation guide listed).
 */
class DefineStandardFamilyTest
{

    private static final URI URI_DEFINE = URI.create("file:///study/define.xml");

    // ==================== familyOf (SN-T1) ====================

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("familyCases")
    void familyOf_mapsEverySpellingOfAFamily(String aName, String aFamily)
    {
        assertEquals(aFamily, DefineStandardFamily.familyOf(aName), aName);
    }


    private static Stream<Arguments> familyCases()
    {
        List<Arguments> cases = new ArrayList<>();
        for (String n : List.of("SDTM", "SDTMIG", "SDTM-IG", "SDTMIG-AP", "SDTMIG-MD", "sdtmig",
                "Sdtm-Ig", " SDTMIG "))
        {
            cases.add(Arguments.of(n, DefineStandardFamily.SDTM));
        }
        for (String n : List.of("ADaM", "ADaMIG", "ADaM-IG", "ADAMIG", "adamig", "ADaM-OCCDS"))
        {
            cases.add(Arguments.of(n, DefineStandardFamily.ADAM));
        }
        for (String n : List.of("SEND", "SENDIG", "SEND-IG", "SENDIG-DART", "SENDIG-GENETOX",
                "sendig-dart"))
        {
            cases.add(Arguments.of(n, DefineStandardFamily.SEND));
        }
        for (String n : List.of("CDASH", "CDASHIG", "CDASH-IG", "cdashig"))
        {
            cases.add(Arguments.of(n, DefineStandardFamily.CDASH));
        }
        return cases.stream();
    }


    @ParameterizedTest(name = "\"{0}\" -> none")
    @NullSource
    @ValueSource(strings =
    {
            "", "  ", "TIG", "CDISC", "XSDTM", "DEFINE"
    })
    void familyOf_noFamily(String aName)
    {
        assertNull(DefineStandardFamily.familyOf(aName), String.valueOf(aName));
    }

    // ==================== of (SN-T2) ====================


    private static Standard ig(String aName)
    {
        return Standard.builder().oid("STD." + aName).name(aName).type("IG").version("1.0").build();
    }


    private static Standard std(String aName, String aType)
    {
        return Standard.builder().oid("STD." + aName).name(aName).type(aType).version("1.0")
                .build();
    }


    private static DefineSupport define21(Standard... aStandards)
    {
        return support(MetaDataVersion.builder().oid("M.1").name("V1").defineVersion("2.1.0")
                .standards(Standards.builder().standards(List.of(aStandards)).build()).build());
    }


    private static DefineSupport define20(String aStandardName)
    {
        return support(MetaDataVersion.builder().oid("M.1").name("V1").defineVersion("2.0.0")
                .standardName(aStandardName).standardVersion("3.1").build());
    }


    private static DefineSupport support(MetaDataVersion aMdv)
    {
        Study study = Study.builder().oid("S.1").metaDataVersions(List.of(aMdv)).build();
        return new DefineSupport(URI_DEFINE,
                ODM.builder().fileOID("f1").studies(List.of(study)).build());
    }


    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("oneIgCases")
    void of_oneImplementationGuide_isItsFamily(String aIg, String aFamily)
    {
        assertEquals(aFamily, DefineStandardFamily.of(define21(ig(aIg))));
    }


    private static Stream<Arguments> oneIgCases()
    {
        return Stream.of(Arguments.of("SDTMIG", DefineStandardFamily.SDTM),
                Arguments.of("ADaMIG", DefineStandardFamily.ADAM),
                Arguments.of("SENDIG", DefineStandardFamily.SEND),
                Arguments.of("CDASHIG", DefineStandardFamily.CDASH));
    }


    @Test
    void of_twoFamilies_takesTheFirstImplementationGuideListed()
    {
        // document order, not the base IG: SDTMIG-MD is listed before ADaMIG
        assertEquals(DefineStandardFamily.SDTM,
                DefineStandardFamily.of(define21(ig("SDTMIG-MD"), ig("ADaMIG"))));
        assertEquals(DefineStandardFamily.ADAM,
                DefineStandardFamily.of(define21(ig("ADaMIG"), ig("SDTMIG"))));
    }


    @Test
    void of_supplementBeforeItsBaseOfTheSameFamily()
    {
        assertEquals(DefineStandardFamily.SDTM,
                DefineStandardFamily.of(define21(ig("SDTMIG-MD"), ig("SDTMIG"))));
    }


    @Test
    void of_skipsAnImplementationGuideOfNoFamily()
    {
        assertEquals(DefineStandardFamily.SEND,
                DefineStandardFamily.of(define21(ig("TIG"), ig("SENDIG"))));
        assertEquals(DefineStandardFamily.DATA, DefineStandardFamily.of(define21(ig("TIG"))));
    }


    @Test
    void of_controlledTerminologyNeverCounts()
    {
        // only CT entries: no standard of a family
        assertEquals(DefineStandardFamily.DATA,
                DefineStandardFamily.of(define21(std("CDISC/NCI", "CT"), std("MedDRA", "CT"))));
        // a CT entry named like a family is not an implementation guide
        assertEquals(DefineStandardFamily.ADAM,
                DefineStandardFamily.of(define21(std("SDTM", "CT"), ig("ADaMIG"))));
        assertEquals(DefineStandardFamily.DATA,
                DefineStandardFamily.of(define21(std("SDTM", "CT"))));
    }


    @Test
    void of_implementationGuideTypeIsCaseInsensitive()
    {
        assertEquals(DefineStandardFamily.CDASH,
                DefineStandardFamily.of(define21(std("CDASHIG", "ig"))));
    }


    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("define20Cases")
    void of_define20StandardName_isItsFamily(String aStandardName, String aFamily)
    {
        assertEquals(aFamily, DefineStandardFamily.of(define20(aStandardName)));
    }


    private static Stream<Arguments> define20Cases()
    {
        return Stream.of(Arguments.of("SDTM-IG", DefineStandardFamily.SDTM),
                Arguments.of("ADaM-IG", DefineStandardFamily.ADAM),
                Arguments.of("SEND-IG", DefineStandardFamily.SEND));
    }


    @Test
    void of_implementationGuideWinsOverTheDefine20Attribute()
    {
        MetaDataVersion mdv = MetaDataVersion.builder().oid("M.1").name("V1")
                .standardName("ADaM-IG")
                .standards(Standards.builder().standards(List.of(ig("SENDIG"))).build()).build();
        assertEquals(DefineStandardFamily.SEND, DefineStandardFamily.of(support(mdv)));
    }


    @Test
    void of_noStandardAtAll_isData()
    {
        assertEquals(DefineStandardFamily.DATA, DefineStandardFamily
                .of(support(MetaDataVersion.builder().oid("M.1").name("V1").build())));
        // an empty def:Standards and no attribute
        assertEquals(DefineStandardFamily.DATA, DefineStandardFamily.of(define21()));
    }


    @Test
    void of_noStudyOrNoMetaDataVersion_isData()
    {
        assertEquals(DefineStandardFamily.DATA, DefineStandardFamily
                .of(new DefineSupport(URI_DEFINE, ODM.builder().fileOID("f1").build())));
        assertEquals(DefineStandardFamily.DATA,
                DefineStandardFamily.of(new DefineSupport(URI_DEFINE,
                        ODM.builder().fileOID("f1").studies(List.of()).build())));
        Study bare = Study.builder().oid("S.1").build();
        assertEquals(DefineStandardFamily.DATA,
                DefineStandardFamily.of(new DefineSupport(URI_DEFINE,
                        ODM.builder().fileOID("f1").studies(List.of(bare)).build())));
    }


    @Test
    void of_readsOnlyTheFirstMetaDataVersion()
    {
        MetaDataVersion first = MetaDataVersion.builder().oid("M.1").name("V1").build();
        MetaDataVersion second = MetaDataVersion.builder().oid("M.2").name("V2")
                .standards(Standards.builder().standards(List.of(ig("SDTMIG"))).build()).build();
        Study study = Study.builder().oid("S.1").metaDataVersions(List.of(first, second)).build();
        assertEquals(DefineStandardFamily.DATA,
                DefineStandardFamily.of(new DefineSupport(URI_DEFINE,
                        ODM.builder().fileOID("f1").studies(List.of(study)).build())));
    }
}
