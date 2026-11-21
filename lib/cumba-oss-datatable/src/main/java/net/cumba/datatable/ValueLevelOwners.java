package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Which dataset a value-level where clause's check variable belongs to
 * (PLAN-bugfix-vlm-matcher-missing-ne section 4.2, BF-C13), model-free so that both define readers
 * &mdash; the engine's and the one below it &mdash; classify alike.
 *
 * <p>
 * A {@code RangeCheck/@def:ItemOID} may name another dataset's variable (Define-XML 2.1 section
 * 5.3.10.2), while the readers compile a value list once and read a check variable by its
 * {@code ItemDef/@Name} from the evaluated row. The <b>owner set</b> of a value list, per domain,
 * is the union of the {@code ItemRef/@ItemOID}s of every {@code ItemGroupDef} of that domain that
 * has an {@code ItemRef} to an {@code ItemDef} whose {@code def:ValueListRef} names the list. A
 * check {@code ItemOID} is then:
 * </p>
 * <ul>
 * <li><b>own</b> when it is in the owner set, or when no group references it: read by its plain
 * name;</li>
 * <li><b>foreign</b> when only other groups reference it: qualified as
 * {@code <@Name of the first such ItemGroupDef in define order>.<Name>}, e.g. {@code DM.ARMCD},
 * which {@link ValueLevelMatch} reads as unread (owner ruling BF-Q1 (ii): no cross-dataset
 * lookup).</li>
 * </ul>
 * <p>
 * A list shared by groups of <b>different domains</b> therefore compiles once per (list, domain):
 * {@link #domainKey(Group)} is the readers' cache key beside the list. Immutable and thread-safe.
 * </p>
 */
public final class ValueLevelOwners
{

    /**
     * One {@code ItemGroupDef}, as the classification needs it.
     *
     * @param name
     *            its {@code @Name} ({@code null} when the define gives none).
     * @param domain
     *            its {@code @Domain} ({@code null} when the define gives none).
     * @param itemOids
     *            the {@code @ItemOID}s of its {@code ItemRef}s, in order.
     */
    public record Group(@Nullable String name, @Nullable String domain, List<String> itemOids)
    {

        /** Copies the item OIDs. */
        public Group
        {
            itemOids = List.copyOf(itemOids);
        }
    }

    private final List<Group> groups;

    /** item OID -&gt; the indexes of the groups that reference it, in define order. */
    private final Map<String, List<Integer>> groupsOfItem;

    /** value list OID -&gt; domain key -&gt; the owner set. */
    private final Map<String, Map<String, Set<String>>> owners;

    private ValueLevelOwners(List<Group> aGroups, Map<String, List<Integer>> aGroupsOfItem,
            Map<String, Map<String, Set<String>>> aOwners)
    {
        groups = aGroups;
        groupsOfItem = aGroupsOfItem;
        owners = aOwners;
    }


    /**
     * Indexes a define's groups (the pre-pass, run once before any value list compiles).
     *
     * @param aGroups
     *            the {@code ItemGroupDef}s in define order.
     * @param aValueListOf
     *            the {@code def:ValueListRef/@ValueListOID} of an {@code ItemDef} by its OID, or
     *            {@code null} when it has none (or does not resolve).
     * @return the index.
     */
    public static ValueLevelOwners of(List<Group> aGroups,
            Function<String, @Nullable String> aValueListOf)
    {
        List<Group> groups = List.copyOf(aGroups);
        Map<String, List<Integer>> groupsOfItem = new HashMap<>();
        Map<String, Map<String, Set<String>>> owners = new HashMap<>();
        for (int g = 0; g < groups.size(); g++)
        {
            Group group = groups.get(g);
            String key = domainKey(group);
            for (String oid : group.itemOids())
            {
                List<Integer> refs = groupsOfItem.computeIfAbsent(oid, _ -> new ArrayList<>(1));
                if (refs.isEmpty() || refs.get(refs.size() - 1) != g)
                {
                    refs.add(g);
                }
                String list = aValueListOf.apply(oid);
                if (list != null)
                {
                    owners.computeIfAbsent(list, _ -> new HashMap<>())
                            .computeIfAbsent(key, _ -> new HashSet<>()).addAll(group.itemOids());
                }
            }
        }
        return new ValueLevelOwners(groups, groupsOfItem, owners);
    }


    /**
     * The domain a group's value lists compile for: its {@code @Domain}, else its {@code @Name},
     * else {@code ""}.
     *
     * @param aGroup
     *            the group.
     * @return the key.
     */
    public static String domainKey(Group aGroup)
    {
        String d = aGroup.domain() != null ? aGroup.domain() : aGroup.name();
        return d != null ? d : "";
    }


    /**
     * The variable a check reads when its value list is compiled for a domain.
     *
     * @param aValueList
     *            the value list's OID.
     * @param aDomainKey
     *            the domain the list compiles for ({@link #domainKey(Group)}).
     * @param aCheckItemOid
     *            the check's {@code def:ItemOID}.
     * @param aCheckName
     *            the {@code @Name} of the {@code ItemDef} it names, or {@code null} when it does
     *            not resolve or has no name.
     * @return the plain name (own), {@code <group>.<name>} (foreign), or {@code null} when
     *         {@code aCheckName} is {@code null}.
     */
    public @Nullable String variable(String aValueList, String aDomainKey, String aCheckItemOid,
            @Nullable String aCheckName)
    {
        if (aCheckName == null)
        {
            return null;
        }
        Set<String> own = owners.getOrDefault(aValueList, Map.of()).getOrDefault(aDomainKey,
                Set.of());
        List<Integer> refs = groupsOfItem.get(aCheckItemOid);
        if (own.contains(aCheckItemOid) || refs == null)
        {
            return aCheckName;
        }
        String first = groups.get(refs.get(0)).name();
        return first == null || first.isEmpty() ? aCheckName : first + "." + aCheckName;
    }
}
