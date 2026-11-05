package net.cumba.cdisc.metadata.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader;
import org.jspecify.annotations.Nullable;

/**
 * The {@code ct/codetables.json} codec. The writer emits members in a fixed order with absent
 * values omitted, so the bytes depend on the content only. The reader is an ALLOWLIST loader
 * (review L4): every object may hold only its listed members, every identifier must match its
 * grammar, and anything else refuses the store as corrupt — the part holds identifiers only, so a
 * free-text member is refused because it is not listed, not because a denylist names it.
 *
 * <p>
 * A part written by a NEWER reader revision than this build's is hash-verified but not bound: this
 * build cannot know what that reader projects, so it answers
 * {@link StoredCodetables#fromNewerReader} — not seeded, naming the newer revision
 * ({@code PLAN-engine-corpus-unowned-gaps} UG-4; the rules then SKIP visibly, saying why). A seed
 * without a codetables folder refuses to drop such a part unless refresh is asked for (review REV-A
 * M1, the newer-format precedent).
 * </p>
 */
final class CodetablesPart
{

    private static final String READER_REVISION = "readerRevision";

    private static final String EDITIONS = "editions";

    private static final String SOURCES = "sources";

    private static final String ID = "id";

    private static final String EDITION = "edition";

    private static final String SHEETS = "sheets";

    private static final String NAME = "name";

    private static final String DOMAIN = "domain";

    private static final String KEY_VARIABLES = "keyVariables";

    private static final String SHEET_DATE = "sheetDate";

    private static final String PAIRINGS = "pairings";

    private static final String KEY_VALUES = "keyValues";

    private static final String CODELIST_CONCEPT_ID = "codelistConceptId";

    private static final String CODELIST_SUBMISSION_VALUE = "codelistSubmissionValue";

    private static final String TERM_CONCEPT_ID = "termConceptId";

    private static final String TERM_SUBMISSION_VALUE = "termSubmissionValue";

    private static final String ROLE = "role";

    private static final String FILE = "file";

    private static final String SHA256 = "sha256";

    private static final Set<String> TOP = Set.of(READER_REVISION, EDITIONS, SOURCES);

    private static final Set<String> EDITION_MEMBERS = Set.of(ID, EDITION, SHEETS);

    private static final Set<String> SHEET_MEMBERS = Set.of(NAME, DOMAIN, KEY_VARIABLES, SHEET_DATE,
            PAIRINGS);

    private static final Set<String> PAIRING_MEMBERS = Set.of(KEY_VALUES, CODELIST_CONCEPT_ID,
            CODELIST_SUBMISSION_VALUE, TERM_CONCEPT_ID, TERM_SUBMISSION_VALUE, ROLE);

    private static final Set<String> SOURCE_MEMBERS = Set.of(FILE, SHA256);

    private static final Pattern CODETABLE_ID = Pattern.compile("[A-Z][A-Z-]*");

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private static final Pattern C_CODE = Pattern.compile("C\\d+");

    private static final Pattern VARIABLE = Pattern.compile("[A-Z][A-Z0-9]{0,7}");

    private static final Pattern SHA = Pattern.compile("[0-9a-f]{64}");

    private CodetablesPart()
    {
    }


    /** The part's bytes: compact JSON, members in a fixed order, absent values omitted. */
    static byte[] encode(StoredCodetables.Seeded aCodetables)
    {
        JsonNodeFactory f = JsonNodeFactory.instance;
        ObjectNode root = f.objectNode();
        root.put(READER_REVISION, aCodetables.readerRevision());
        ArrayNode editions = root.putArray(EDITIONS);
        for (CodetableEdition edition : aCodetables.editions())
        {
            ObjectNode e = editions.addObject();
            e.put(ID, edition.id());
            e.put(EDITION, edition.edition());
            ArrayNode sheets = e.putArray(SHEETS);
            for (CodetableSheet sheet : edition.sheets())
            {
                ObjectNode s = sheets.addObject();
                s.put(NAME, sheet.name());
                s.put(DOMAIN, sheet.domain());
                ArrayNode keys = s.putArray(KEY_VARIABLES);
                sheet.keyVariables().forEach(keys::add);
                putIfPresent(s, SHEET_DATE, sheet.sheetDate());
                ArrayNode pairings = s.putArray(PAIRINGS);
                for (CodetablePairing pairing : sheet.pairings())
                {
                    ObjectNode p = pairings.addObject();
                    ArrayNode values = p.putArray(KEY_VALUES);
                    pairing.keyValues().forEach(values::add);
                    p.put(CODELIST_CONCEPT_ID, pairing.codelistConceptId());
                    putIfPresent(p, CODELIST_SUBMISSION_VALUE, pairing.codelistSubmissionValue());
                    putIfPresent(p, TERM_CONCEPT_ID, pairing.termConceptId());
                    putIfPresent(p, TERM_SUBMISSION_VALUE, pairing.termSubmissionValue());
                    p.put(ROLE, pairing.role().name());
                }
            }
        }
        ArrayNode sources = root.putArray(SOURCES);
        for (CodetableSource source : aCodetables.sources())
        {
            ObjectNode s = sources.addObject();
            s.put(FILE, source.file());
            s.put(SHA256, source.sha256());
        }
        try
        {
            return StoreFormat.mapper().writeValueAsBytes(root);
        }
        catch (JsonProcessingException e)
        {
            throw new UncheckedIOException("cannot serialise the codetables part", e);
        }
    }


    /**
     * Binds the part's bytes.
     *
     * @throws IOException
     *             when the part is not the allowlisted shape — the store is then corrupt
     */
    static StoredCodetables decode(byte[] aBytes) throws IOException
    {
        JsonNode root = StoreFormat.mapper().readTree(aBytes);
        if (root == null || !root.isObject())
        {
            throw corrupt("not a JSON object");
        }
        JsonNode revision = root.path(READER_REVISION);
        if (!revision.isInt() || revision.intValue() < 0)
        {
            throw corrupt("no non-negative integer " + READER_REVISION);
        }
        if (revision.intValue() > CodetableFolderReader.REVISION)
        {
            // Written by a newer reader: verified (by the caller), never bound; see the class note.
            // UG-4: the not-seeded value names that reader's revision, so a surface says so
            return StoredCodetables.fromNewerReader(revision.intValue());
        }
        members(root, TOP, "the part");
        List<CodetableEdition> editions = new ArrayList<>();
        for (JsonNode e : array(root, EDITIONS, "the part"))
        {
            members(e, EDITION_MEMBERS, "an edition");
            String id = text(e, ID, CODETABLE_ID, "an edition");
            String date = text(e, EDITION, DATE, "edition " + id);
            String where = id + "@" + date;
            List<CodetableSheet> sheets = new ArrayList<>();
            for (JsonNode s : array(e, SHEETS, where))
            {
                sheets.add(sheet(s, where));
            }
            editions.add(new CodetableEdition(id, date, sheets));
        }
        List<CodetableSource> sources = new ArrayList<>();
        for (JsonNode s : array(root, SOURCES, "the part"))
        {
            members(s, SOURCE_MEMBERS, "a source");
            sources.add(new CodetableSource(text(s, FILE, null, "a source"),
                    text(s, SHA256, SHA, "a source")));
        }
        try
        {
            return new StoredCodetables.Seeded(revision.intValue(), editions, sources);
        }
        catch (IllegalArgumentException e)
        {
            throw corrupt(e.getMessage(), e);
        }
    }


    private static CodetableSheet sheet(JsonNode aSheet, String aWhere) throws IOException
    {
        members(aSheet, SHEET_MEMBERS, "a sheet of " + aWhere);
        String name = text(aSheet, NAME, null, "a sheet of " + aWhere);
        String where = aWhere + " sheet " + name;
        String domain = text(aSheet, DOMAIN, VARIABLE, where);
        List<String> keys = texts(array(aSheet, KEY_VARIABLES, where), VARIABLE, where);
        String date = optionalText(aSheet, SHEET_DATE, DATE, where);
        List<CodetablePairing> pairings = new ArrayList<>();
        for (JsonNode p : array(aSheet, PAIRINGS, where))
        {
            members(p, PAIRING_MEMBERS, "a pairing of " + where);
            List<String> values = texts(array(p, KEY_VALUES, where), null, where);
            String role = text(p, ROLE, null, where);
            CodetableRole parsed;
            try
            {
                parsed = CodetableRole.valueOf(role);
            }
            catch (IllegalArgumentException e)
            {
                throw corrupt(where + ": unknown role " + role, e);
            }
            pairings.add(new CodetablePairing(values, text(p, CODELIST_CONCEPT_ID, C_CODE, where),
                    optionalText(p, CODELIST_SUBMISSION_VALUE, null, where),
                    optionalText(p, TERM_CONCEPT_ID, C_CODE, where),
                    optionalText(p, TERM_SUBMISSION_VALUE, null, where), parsed));
        }
        try
        {
            return new CodetableSheet(name, domain, keys, date, pairings);
        }
        catch (IllegalArgumentException e)
        {
            throw corrupt(e.getMessage(), e);
        }
    }


    private static void putIfPresent(ObjectNode aNode, String aName, @Nullable String aValue)
    {
        if (aValue != null)
        {
            aNode.put(aName, aValue);
        }
    }


    private static void members(JsonNode aNode, Set<String> aAllowed, String aWhere)
        throws IOException
    {
        if (!aNode.isObject())
        {
            throw corrupt(aWhere + " is not a JSON object");
        }
        Iterator<String> names = aNode.fieldNames();
        while (names.hasNext())
        {
            String name = names.next();
            if (!aAllowed.contains(name))
            {
                throw corrupt(aWhere + " holds the member " + name
                        + ", which is not on the part's allowlist");
            }
        }
    }


    private static JsonNode array(JsonNode aNode, String aName, String aWhere) throws IOException
    {
        JsonNode value = aNode.get(aName);
        if (value == null || !value.isArray())
        {
            throw corrupt(aWhere + ": no array " + aName);
        }
        return value;
    }


    private static List<String> texts(JsonNode aArray, @Nullable Pattern aGrammar, String aWhere)
        throws IOException
    {
        List<String> out = new ArrayList<>(aArray.size());
        for (JsonNode value : aArray)
        {
            if (!value.isTextual() || value.textValue().isBlank()
                    || (aGrammar != null && !aGrammar.matcher(value.textValue()).matches()))
            {
                throw corrupt(aWhere + ": malformed list element " + value);
            }
            out.add(value.textValue());
        }
        return out;
    }


    private static String text(JsonNode aNode, String aName, @Nullable Pattern aGrammar,
            String aWhere)
        throws IOException
    {
        String value = optionalText(aNode, aName, aGrammar, aWhere);
        if (value == null)
        {
            throw corrupt(aWhere + ": no " + aName);
        }
        return value;
    }


    private static @Nullable String optionalText(JsonNode aNode, String aName,
            @Nullable Pattern aGrammar, String aWhere)
        throws IOException
    {
        JsonNode value = aNode.get(aName);
        if (value == null)
        {
            return null;
        }
        if (!value.isTextual() || value.textValue().isBlank()
                || (aGrammar != null && !aGrammar.matcher(value.textValue()).matches()))
        {
            throw corrupt(aWhere + ": malformed " + aName + " " + value);
        }
        return value.textValue();
    }


    private static IOException corrupt(@Nullable String aWhy)
    {
        return new IOException("metadata store part " + StoreFormat.ENTRY_CT_CODETABLES
                + " is malformed: " + aWhy);
    }


    private static IOException corrupt(@Nullable String aWhy, Throwable aCause)
    {
        IOException e = corrupt(aWhy);
        e.initCause(aCause);
        return e;
    }
}
