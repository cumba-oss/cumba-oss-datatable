package net.cumba.cdisc.metadata.store;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The store's reference lists — the optional part {@value StoreFormat#ENTRY_REF_LISTS}
 * (PLAN-feature-store-iso3166-countries ISO-D2 / ISO-D3): code lists of external standards the
 * store ships beside the CDISC content, today one list, the ISO 3166-1 alpha-3 code elements
 * ({@value #ISO3166_1_ALPHA3}) compiled from Unicode CLDR (exception E17 of
 * {@code cdisc-library-access.md}). Never {@code null}.
 *
 * <p>
 * The lists hold IDENTIFIERS only — codes, never names or other free text: the code grammar is
 * checked per KNOWN list id ({@link #KNOWN_GRAMMARS}); a list id this build does not know (a later
 * build's extra list) is kept, hash-verified and held to the generic identifier grammar, but
 * {@link #codes(String)} never serves it. A part of a NEWER revision than {@link #REVISION} is not
 * bound at all: it reads as {@link ReferenceListState#FROM_NEWER_READER} carrying that revision, so
 * a surface can say "upgrade this tool" instead of "not seeded".
 * </p>
 *
 * <p>
 * ⚠ <b>The forward rule: what a later build may add without a revision bump</b> (RV-P56T2 LOW-4). A
 * build binds every part of revision {@link #REVISION} or lower, and a part of such a revision that
 * breaks the shape this build knows refuses the WHOLE store, not just the part. So at an unchanged
 * revision a later build may only add a list under a new id whose codes match the generic grammar
 * {@code [A-Z0-9]{1,16}} ({@code GENERIC_CODE}), in a document and entries that carry only the
 * allowlisted members ({@code ReferenceListsPart}). A list whose codes fall outside that grammar
 * (ISO 3166-2's {@code US-CA}, say), or a new member in the document or in an entry, needs
 * {@code REVISION + 1}: older builds then read the part as
 * {@link ReferenceListState#FROM_NEWER_READER} and keep opening the store.
 * {@code StoredReferenceListsTest} pins this revision-1 contract.
 * </p>
 *
 * <p>
 * ⚠ {@link ReferenceListState#NOT_SEEDED} is decided by the part's PRESENCE only, never by a
 * provenance line: an older build that re-seeds a shared store carries the baseline's provenance
 * (the {@code store-reference-lists} line included) while it drops the part — the codetables
 * precedent ({@link StoredCodetables}).
 * </p>
 *
 * @param state
 *            the part's state
 * @param revision
 *            0 without a part; the part's revision otherwise (above {@link #REVISION} for
 *            {@link ReferenceListState#FROM_NEWER_READER})
 * @param lists
 *            the lists, in the part's order, each id at most once; empty unless
 *            {@link ReferenceListState#SEEDED}
 */
public record StoredReferenceLists(ReferenceListState state, int revision, List<Entry> lists)
{

    /** The part revision this build writes and binds. */
    public static final int REVISION = 1;

    /** The id of the ISO 3166-1 alpha-3 list. */
    public static final String ISO3166_1_ALPHA3 = "ISO3166-1-ALPHA3";

    /**
     * The code grammar of every list id this build knows; {@link #codes(String)} serves only these.
     */
    public static final Map<String, Pattern> KNOWN_GRAMMARS = Map.of(ISO3166_1_ALPHA3,
            Pattern.compile("[A-Z]{3}"));

    /**
     * The grammar of a code of a list id this build does not know: an identifier, never free text
     * (CL-P56 LOW-6).
     */
    static final Pattern GENERIC_CODE = Pattern.compile("[A-Z0-9]{1,16}");

    /** The list id grammar. */
    static final Pattern LIST_ID = Pattern.compile("[A-Z0-9][A-Z0-9-]{0,63}");

    private static final StoredReferenceLists NOT_SEEDED = new StoredReferenceLists(
            ReferenceListState.NOT_SEEDED, 0, List.of());

    /** Checks the state / revision / lists combination; copies the lists. */
    public StoredReferenceLists
    {
        Objects.requireNonNull(state, "state");
        lists = List.copyOf(Objects.requireNonNull(lists, "lists"));
        switch (state)
        {
        case NOT_SEEDED -> require(revision == 0 && lists.isEmpty(),
                "a not-seeded value has revision 0 and no lists");
        case FROM_NEWER_READER -> require(revision > REVISION && lists.isEmpty(),
                "not a newer revision: " + revision);
        case SEEDED -> require(revision >= 1 && revision <= REVISION,
                "not a revision this build binds: " + revision);
        }
        Set<String> ids = new HashSet<>();
        for (Entry entry : lists)
        {
            require(ids.add(entry.id()), "duplicate reference list " + entry.id());
        }
    }


    /**
     * The value of a store without the part.
     *
     * @return the not-seeded value
     */
    public static StoredReferenceLists notSeeded()
    {
        return NOT_SEEDED;
    }


    /**
     * The value of a store whose part a newer build wrote, which this build does not bind.
     *
     * @param aRevision
     *            the part's revision, above {@link #REVISION}
     * @return the value naming that revision
     * @throws IllegalArgumentException
     *             for a revision this build binds
     */
    public static StoredReferenceLists fromNewerReader(int aRevision)
    {
        return new StoredReferenceLists(ReferenceListState.FROM_NEWER_READER, aRevision, List.of());
    }


    /**
     * A part of this build's revision holding {@code aLists}.
     *
     * @param aLists
     *            the lists, each id at most once
     * @return the seeded value
     */
    public static StoredReferenceLists seeded(List<Entry> aLists)
    {
        return new StoredReferenceLists(ReferenceListState.SEEDED, REVISION, aLists);
    }


    /**
     * Binds a reference-lists document — the part's bytes, or the shipped resource the seed writes
     * it from (both the same allowlisted shape).
     *
     * @param aBytes
     *            the JSON document
     * @return the bound value; {@link #fromNewerReader} for a revision above {@link #REVISION}
     * @throws IOException
     *             when the document is not the allowlisted shape
     */
    public static StoredReferenceLists fromJson(byte[] aBytes) throws IOException
    {
        return ReferenceListsPart.decode(aBytes);
    }


    /**
     * The codes of a list this build knows.
     *
     * @param aId
     *            the list id
     * @return the sorted codes; empty unless the part is {@link ReferenceListState#SEEDED}, the id
     *         is one of {@link #KNOWN_GRAMMARS} and the part holds it
     */
    public List<String> codes(String aId)
    {
        if (state != ReferenceListState.SEEDED || !KNOWN_GRAMMARS.containsKey(aId))
        {
            return List.of();
        }
        return entry(aId).map(Entry::codes).orElse(List.of());
    }


    /**
     * One list, known to this build or not.
     *
     * @param aId
     *            the list id
     * @return the list, or empty
     */
    public Optional<Entry> entry(String aId)
    {
        return lists.stream().filter(e -> e.id().equals(aId)).findFirst();
    }


    /**
     * The lowercase sha256 hex of the part's bytes as the writer writes them.
     *
     * @return the part digest
     * @throws IllegalStateException
     *             unless {@link ReferenceListState#SEEDED} (no other value has bytes)
     */
    public String partSha256()
    {
        return StoreFormat.sha256(ReferenceListsPart.encode(this));
    }


    private static void require(boolean aCondition, String aMessage)
    {
        if (!aCondition)
        {
            throw new IllegalArgumentException(aMessage);
        }
    }

    /**
     * One reference list.
     *
     * @param id
     *            the list id ({@code ISO3166-1-ALPHA3})
     * @param standard
     *            the external standard ({@code ISO 3166-1})
     * @param codeElement
     *            which code element the list holds ({@code alpha-3})
     * @param edition
     *            the edition of the source it was compiled from ({@code cldr-49})
     * @param source
     *            where it was compiled from, with the pinned file digests
     * @param licence
     *            the SPDX id of the source's licence ({@code Unicode-3.0})
     * @param codes
     *            the codes, strictly ascending, at least one
     */
    public record Entry(String id, String standard, String codeElement, String edition,
            String source, String licence, List<String> codes)
    {

        /** Checks the id, the descriptive members and every code against its grammar. */
        public Entry
        {
            require(id != null && LIST_ID.matcher(id).matches(), "malformed list id " + id);
            for (String member : new String[]
            {
                    standard, codeElement, edition, source, licence
            })
            {
                require(member != null && !member.isBlank()
                        && member.chars().noneMatch(Character::isISOControl),
                        "list " + id + ": a blank or control-character member");
            }
            codes = List.copyOf(Objects.requireNonNull(codes, "codes"));
            require(!codes.isEmpty(), "list " + id + " holds no code");
            Pattern grammar = KNOWN_GRAMMARS.getOrDefault(id, GENERIC_CODE);
            String previous = null;
            for (String code : codes)
            {
                require(grammar.matcher(code).matches(),
                        "list " + id + ": malformed code '" + code + "'");
                require(previous == null || previous.compareTo(code) < 0,
                        "list " + id + ": codes not strictly ascending at '" + code + "'");
                previous = code;
            }
        }
    }
}
