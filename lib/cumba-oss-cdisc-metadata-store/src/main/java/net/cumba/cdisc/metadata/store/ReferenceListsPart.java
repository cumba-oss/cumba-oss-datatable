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
import org.jspecify.annotations.Nullable;

/**
 * The {@value StoreFormat#ENTRY_REF_LISTS} codec (PLAN-feature-store-iso3166-countries ISO-D3, the
 * {@link CodetablesPart} shape). The writer emits members in a fixed order, so the bytes depend on
 * the content only. The reader is an ALLOWLIST loader: the document and every list may hold only
 * their listed members (a {@code name} member — country names — is refused because it is not
 * listed, not because a denylist names it), and every code must match its list's grammar
 * ({@link StoredReferenceLists.Entry}); anything else refuses the store as corrupt.
 *
 * <p>
 * A part of a NEWER revision than {@link StoredReferenceLists#REVISION} is hash-verified (by the
 * caller) but not bound: this build cannot know what that revision means, so it answers
 * {@link StoredReferenceLists#fromNewerReader} — its members are not read at all.
 * </p>
 */
final class ReferenceListsPart
{

    private static final String REVISION = "revision";

    private static final String LISTS = "lists";

    private static final String ID = "id";

    private static final String STANDARD = "standard";

    private static final String CODE_ELEMENT = "codeElement";

    private static final String EDITION = "edition";

    private static final String SOURCE = "source";

    private static final String LICENCE = "licence";

    private static final String CODES = "codes";

    /**
     * The document's allowlisted members (the revision-1 contract,
     * {@code StoredReferenceListsTest}).
     */
    static final Set<String> TOP = Set.of(REVISION, LISTS);

    /**
     * An entry's allowlisted members (the revision-1 contract, {@code StoredReferenceListsTest}).
     */
    static final Set<String> ENTRY_MEMBERS = Set.of(ID, STANDARD, CODE_ELEMENT, EDITION, SOURCE,
            LICENCE, CODES);

    private ReferenceListsPart()
    {
    }


    /**
     * The part's bytes: compact JSON, members in a fixed order.
     *
     * @throws IllegalStateException
     *             for a value that is not {@link ReferenceListState#SEEDED} — only a bound part has
     *             content to write
     */
    static byte[] encode(StoredReferenceLists aLists)
    {
        if (aLists.state() != ReferenceListState.SEEDED)
        {
            throw new IllegalStateException(
                    "only a seeded reference-lists value is written, not " + aLists.state());
        }
        JsonNodeFactory f = JsonNodeFactory.instance;
        ObjectNode root = f.objectNode();
        root.put(REVISION, aLists.revision());
        ArrayNode lists = root.putArray(LISTS);
        for (StoredReferenceLists.Entry entry : aLists.lists())
        {
            ObjectNode e = lists.addObject();
            e.put(ID, entry.id());
            e.put(STANDARD, entry.standard());
            e.put(CODE_ELEMENT, entry.codeElement());
            e.put(EDITION, entry.edition());
            e.put(SOURCE, entry.source());
            e.put(LICENCE, entry.licence());
            ArrayNode codes = e.putArray(CODES);
            entry.codes().forEach(codes::add);
        }
        try
        {
            return StoreFormat.mapper().writeValueAsBytes(root);
        }
        catch (JsonProcessingException e)
        {
            throw new UncheckedIOException("cannot serialise the reference-lists part", e);
        }
    }


    /**
     * Binds the part's bytes.
     *
     * @throws IOException
     *             when the part is not the allowlisted shape — the store is then corrupt
     */
    static StoredReferenceLists decode(byte[] aBytes) throws IOException
    {
        JsonNode root = StoreFormat.mapper().readTree(aBytes);
        if (root == null || !root.isObject())
        {
            throw corrupt("not a JSON object");
        }
        JsonNode revision = root.path(REVISION);
        if (!revision.isInt() || revision.intValue() < 1)
        {
            throw corrupt("no positive integer " + REVISION);
        }
        if (revision.intValue() > StoredReferenceLists.REVISION)
        {
            // Written by a newer build: verified (by the caller), never bound; see the class note
            return StoredReferenceLists.fromNewerReader(revision.intValue());
        }
        members(root, TOP, "the part");
        List<StoredReferenceLists.Entry> lists = new ArrayList<>();
        for (JsonNode e : array(root, LISTS, "the part"))
        {
            members(e, ENTRY_MEMBERS, "a list");
            String id = text(e, ID, "a list");
            String where = "list " + id;
            List<String> codes = new ArrayList<>();
            for (JsonNode code : array(e, CODES, where))
            {
                if (!code.isTextual())
                {
                    throw corrupt(where + ": malformed code " + code);
                }
                codes.add(code.textValue());
            }
            try
            {
                lists.add(new StoredReferenceLists.Entry(id, text(e, STANDARD, where),
                        text(e, CODE_ELEMENT, where), text(e, EDITION, where),
                        text(e, SOURCE, where), text(e, LICENCE, where), codes));
            }
            catch (IllegalArgumentException x)
            {
                throw corrupt(x.getMessage(), x);
            }
        }
        try
        {
            return new StoredReferenceLists(ReferenceListState.SEEDED, revision.intValue(), lists);
        }
        catch (IllegalArgumentException x)
        {
            throw corrupt(x.getMessage(), x);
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


    private static String text(JsonNode aNode, String aName, String aWhere) throws IOException
    {
        JsonNode value = aNode.get(aName);
        if (value == null || !value.isTextual())
        {
            throw corrupt(aWhere + ": no text member " + aName);
        }
        return value.textValue();
    }


    private static IOException corrupt(@Nullable String aWhy)
    {
        return new IOException(
                "metadata store part " + StoreFormat.ENTRY_REF_LISTS + " is malformed: " + aWhy);
    }


    private static IOException corrupt(@Nullable String aWhy, Throwable aCause)
    {
        IOException e = corrupt(aWhy);
        e.initCause(aCause);
        return e;
    }
}
