package net.cumba.cdisc.metadata.store.standards;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Parsed wildcard pattern: the original name, a compiled regex, and the ordered list of capture
 * group names (*, xx, zz, y, w) — the ADaM naming-template grammar of the published variable names
 * ({@code TRTxxP}, {@code AVALCATy}, {@code *SDT}). The store's template resolution
 * ({@link LibraryTemplates}) reads published names through {@link #indexTemplate}; the rule
 * engine's wildcard expansion parses its rules' names with the same {@link #parse}, so a template
 * names the same concrete columns on both sides (moved from the engine's {@code WildcardExpander},
 * PLAN-metadata-store-split P4).
 *
 * <p>
 * A fourth {@code literals} component used to track the literal segments between the capture
 * groups. Nothing ever read it — the accessor had no caller anywhere in the reactor — so it was
 * removed along with the bookkeeping that maintained it; the compiled {@code regex} is the only
 * product of that walk.
 * </p>
 */
public record WildcardPattern(String original, Pattern regex, List<String> groupNames)
{

    public WildcardPattern
    {
        groupNames = List.copyOf(groupNames); // immutable: the accessor exposes nothing mutable
    }


    /**
     * The index markers a concrete column name binds under this pattern, marker → captured digits
     * in group order ({@code TRT01P} under {@code TRTxxP} → {@code {xx=01}}; {@code P02S1SDT} under
     * {@code PxxSwSDT} → {@code {xx=02, w=1}}), or {@code null} when the column does not match. A
     * marker that appears twice in one name must capture the same digits both times, else the
     * column does not match it (there is no such published name today; the rule keeps the
     * substitution well defined).
     *
     * @param column
     *            the dataset's column name, matched case-insensitively
     * @return the captured markers, or {@code null} when the column does not match
     */
    public @Nullable Map<String, String> capture(String column)
    {
        Matcher m = regex.matcher(column);
        if (!m.matches() || m.groupCount() != groupNames.size())
        {
            return null;
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < groupNames.size(); i++)
        {
            String marker = groupNames.get(i);
            String value = m.group(i + 1);
            String previous = out.putIfAbsent(marker, value);
            if (previous != null && !previous.equals(value))
            {
                return null;
            }
        }
        return out;
    }


    /**
     * The index-template view of a <b>published</b> variable name
     * ({@code PLAN-library-template-label-resolution}): the compiled pattern and its marker list
     * for a name that carries at least one of the index markers ({@code xx}, {@code zz}, {@code y},
     * {@code w}) and no {@code *} root — {@code TRTxxP}, {@code PxxSw}, {@code AVALCATy}.
     * {@code null} for a literal name ({@code TRTSDT}), for a stem ({@code *SDT}: a stem resolves
     * by suffix, never by pattern — see {@link LibraryTemplates}) and for a mixed-case literal
     * whose lowercase runs are no marker ({@code TRTyyP}, which {@link #parse} quotes).
     *
     * <p>
     * It is the SAME compiled pattern the rule engine's scope gate and core-variable walks match
     * concrete columns with ({@link #parse}), so the three cannot disagree about which concrete
     * columns a template names. ⚠ A published name is a CDISC name: it never carries the rule
     * language's own spellings (a {@code $}-name, a lower-case name, a {@code /regex/}, a qualified
     * {@code J.NAME}), which the engine judges before it parses a name; this view, which reads
     * published names only, does not (PLAN-metadata-store-split P4).
     * </p>
     *
     * @param publishedName
     *            a name as the CDISC Library publishes it
     * @return the template, or {@code null} when the name is not an index template
     */
    public static @Nullable WildcardPattern indexTemplate(@Nullable String publishedName)
    {
        if (publishedName == null || publishedName.isEmpty() || publishedName.startsWith("*"))
        {
            return null;
        }
        WildcardPattern pat = parse(publishedName);
        return pat.groupNames().isEmpty() ? null : pat;
    }


    /**
     * Parses a wildcard name into a regex pattern.
     * <p>
     * The name is scanned left to right. Uppercase characters, digits, and underscores are literal.
     * Lowercase sequences and {@code *} are replaced with capture groups.
     * <p>
     * The compiled regex is {@link Pattern#CASE_INSENSITIVE}: column names match case-insensitively
     * on every surface (owner ruling 2026-09-28, {@code PLAN-case-insensitive-templates} — the
     * rulings register entry {@code CIT §1}), so {@code TRTxxP} matches {@code trt01p} exactly as
     * the datatable lookup, a {@code /regex/} entry and a glob already did. What is bound is the
     * dataset's <em>actual</em> column name; the captured marker digits are unaffected. ⛔ A
     * revision of the case rule changes every surface together, never this one alone.
     * </p>
     */
    public static WildcardPattern parse(String name)
    {
        StringBuilder regex = new StringBuilder("^");
        List<String> groups = new ArrayList<>();
        int i = 0;

        if (name.startsWith("*"))
        {
            regex.append("(.+)");
            groups.add("*");
            i = 1;
        }

        while (i < name.length())
        {
            char c = name.charAt(i);
            if (Character.isLowerCase(c))
            {
                // Collect the full lowercase sequence: c itself, then the run behind it
                int start = i++;
                while (i < name.length() && Character.isLowerCase(name.charAt(i)))
                {
                    i++;
                }
                String marker = name.substring(start, i);
                switch (marker)
                {
                case "xx", "zz" ->
                {
                    regex.append("(\\d{2})");
                    groups.add(marker);
                }
                case "y" ->
                {
                    regex.append("(\\d+)");
                    groups.add("y");
                }
                case "w" ->
                {
                    regex.append("(\\d)");
                    groups.add("w");
                }
                default ->
                {
                    // Unknown lowercase sequence — treat as literal
                    // (should not happen with well-formed ADaM wildcards)
                    regex.append(Pattern.quote(marker));
                }
                }
            }
            else
            {
                regex.append(Pattern.quote(String.valueOf(c)));
                i++;
            }
        }
        regex.append("$");
        return new WildcardPattern(name,
                Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE), groups);
    }


    /**
     * Reconstructs a concrete variable name from a tuple key. The tuple key is the capture group
     * values joined by {@code '\0'}.
     */
    public @Nullable String buildConcreteName(String tupleKey)
    {
        String[] values = tupleKey.split("\0", -1);
        if (values.length != groupNames.size())
        {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        int groupIdx = 0;
        int i = 0;

        if (original.startsWith("*"))
        {
            sb.append(values[groupIdx++]);
            i = 1;
        }

        while (i < original.length())
        {
            char c = original.charAt(i);
            if (Character.isLowerCase(c))
            {
                int start = i++;
                while (i < original.length() && Character.isLowerCase(original.charAt(i)))
                {
                    i++;
                }
                String marker = original.substring(start, i);
                if ("xx".equals(marker) || "zz".equals(marker) || "y".equals(marker)
                        || "w".equals(marker))
                {
                    if (groupIdx < values.length)
                    {
                        sb.append(values[groupIdx++]);
                    }
                }
                else
                {
                    sb.append(marker);
                }
            }
            else
            {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }
}
