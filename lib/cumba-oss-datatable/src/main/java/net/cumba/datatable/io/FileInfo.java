package net.cumba.datatable.io;

// OSS-IDENTITY datatable-fileinfo: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.NonNull;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;
import net.cumba.datatable.help.CDT;
import org.jspecify.annotations.Nullable;

/**
 * A generic file info bean that can be used to build file filters in UIs or to simply understand
 * the file name conventions to be used for files to get handled correctly by a provider.
 * <p>
 * It crosses the remote protocol. Its {@code fileBased} mark says whether the type is opened from a
 * file; it was added after the other four properties, so an older peer's JSON lacks it (read as
 * {@code true}) and it takes no part in equality - see {@link #offeredForFiles(FileInfo)} for the
 * question a file chooser asks.
 */
@Value
@Builder(toBuilder = true, buildMethodName = "_build")
@Jacksonized
// Lombok @Value/@Builder all-args constructor trips NullAway's @NonNull-field init check
// (NullAway#917); the custom builder enforces a non-null uuid at build() time.
@SuppressWarnings("NullAway.Init")
public class FileInfo
{

    private static final Logger LOGGER = System.getLogger(FileInfo.class.getName());

    /** The pattern {@code createFor("", ...)} gives: the shape of a type that is not a file. */
    private static final String LEGACY_NON_FILE_PATTERN = "(?i).*\\.";

    /** A leading inline-flag group, {@code (?i)}, {@code (?iu)}, ...: no part of a glob. */
    private static final Pattern LEADING_FLAGS = Pattern.compile("^\\(\\?[a-z]+\\)");

    /** The bound of the compiled-pattern cache. */
    private static final int MAX_CACHED_PATTERNS = 512;

    /** Compiled name patterns by their text; empty for one that does not compile. */
    private static final Map<String, Optional<Pattern>> PATTERNS = new ConcurrentHashMap<>();

    /**
     * {@link #createCombined(List, String)} without a description prefix: a combined FileInfo that
     * matches all elements that would match at least one of the given {@link FileInfo}s that are
     * {@link #offeredForFiles offered for files}; a type that is not opened from a file, and a
     * folder-type info (blank extension), is left out.
     *
     * @param aFileInfos
     *            the list of file infos to combine.
     * @return a combined {@link FileInfo}
     */
    public static FileInfo createCombined(List<FileInfo> aFileInfos)
    {
        return createCombined(aFileInfos, null);
    }


    /**
     * Create a combined FileInfo that matches all elements that would match at least one of the
     * given {@link FileInfo}s that are {@link #offeredForFiles offered for files}; a type that is
     * not opened from a file, and a folder-type info (blank extension), is left out.
     * <p>
     * The pattern is {@code (?i).*\.(e1|e2|...)} over the types whose pattern is the standard one
     * of {@link #createFor(String, String, String)} - each extension once, compared ignoring case,
     * the first spelling kept, sorted - byte-identical to the pattern before non-standard patterns
     * were honoured (the folder library's member filter is built from it). Each distinct
     * non-standard pattern follows as a top-level alternative {@code |(?:<pattern>)} ({@code (?-i:}
     * for one without its own {@code (?i)}), so Define-XML's {@code (?i)define.*\.xml} adds
     * {@code define*.xml}, not every {@code *.xml}. When the alternatives compile one by one but
     * not together (two that declare the same named group), every non-standard type joins the
     * extension group instead, so the combination always compiles.
     * <p>
     * The label names globs: {@code *.<ext>} for a standard type, the glob spelled by a
     * non-standard pattern ({@code define*.xml}; a pattern outside that grammar contributes
     * {@code *.<ext>}), each glob once ignoring case (the first spelling kept; the standard ones
     * first, each group sorted ignoring case), the first five, then {@code ;...}. The UUID is
     * derived from the pattern and the description, so the same combination always has the same one
     * (UT-C8-7b: it used to be random, with a WARNING per call).
     *
     * @param aFileInfos
     *            the list of file infos to combine.
     * @param aDescriptionPrefix
     *            an optional custom description prefix to be used.
     * @return a combined {@link FileInfo}
     */
    public static FileInfo createCombined(List<FileInfo> aFileInfos,
            @Nullable String aDescriptionPrefix)
    {
        Combination combination = combine(aFileInfos, true);
        if (compiled(combination.pattern()) == null)
        {
            // each alternative compiles on its own, the combination does not (RV-UNCb: two that
            // declare the same named group): every non-standard type joins the extension group
            combination = combine(aFileInfos, false);
        }
        List<String> exts = combination.exts();
        String pattern = combination.pattern();

        Map<String, String> globs = new LinkedHashMap<>();
        for (String e : exts)
        {
            String glob = "*." + e;
            globs.putIfAbsent(glob.toLowerCase(Locale.ROOT), glob);
        }
        for (String glob : combination.otherGlobs())
        {
            globs.putIfAbsent(glob.toLowerCase(Locale.ROOT), glob);
        }
        String[] labels = globs.values().stream()//
                .limit(5)//
                .toArray(String[]::new);

        StringBuilder sb = new StringBuilder();
        if (CDT.isBlankOrNull(aDescriptionPrefix))
        {
            sb.append("All Supported types");
        }
        else
        {
            sb.append(aDescriptionPrefix);
        }
        sb.append(" (")//
                .append(String.join(";", labels));

        if (globs.size() > 5)
        {
            // we use only first 5 so we add a ;...
            sb.append(";...");
        }
        sb.append(")");

        String description = sb.toString();
        String uuid = UUID
                .nameUUIDFromBytes((pattern + "\n" + description).getBytes(StandardCharsets.UTF_8))
                .toString();
        return create("", pattern, description, uuid);
    }

    /**
     * The parts of a combined pattern: the extension group's extensions, the globs of the
     * non-standard alternatives, the pattern.
     */
    private record Combination(List<String> exts, List<String> otherGlobs, String pattern)
    {
    }

    /**
     * The combination of {@link #createCombined(List, String)}: with {@code aAlternatives}, each
     * non-standard pattern that {@link #joinsAsAlternative joins as an alternative} follows the
     * extension group; without, every type joins the extension group.
     */
    private static Combination combine(List<FileInfo> aFileInfos, boolean aAlternatives)
    {
        Map<String, String> unique = new TreeMap<>();
        Set<String> otherPatterns = new TreeSet<>();
        Map<String, String> otherGlobs = new TreeMap<>();
        for (FileInfo fi : aFileInfos)
        {
            String ext = fi.getFileExtension();
            if (!offeredForFiles(fi) || CDT.isBlankOrNull(ext))
            {
                continue;
            }
            String e = ext.strip();
            if (!aAlternatives || isStandardPattern(fi)
                    || !joinsAsAlternative(fi.getFileNamePattern()))
            {
                // the standard pattern; or none / no regular expression / one that cannot stand
                // as an alternative: the extension decides (matchesName), and a broken alternative
                // must not break the combination
                unique.putIfAbsent(e.toLowerCase(Locale.ROOT), e);
            }
            else
            {
                otherPatterns.add(fi.getFileNamePattern());
                String glob = globOf(fi, e);
                otherGlobs.putIfAbsent(glob.toLowerCase(Locale.ROOT), glob);
            }
        }
        List<String> exts = List.copyOf(unique.values());
        StringBuilder pb = new StringBuilder();
        if (!exts.isEmpty() || otherPatterns.isEmpty())
        {
            pb.append("(?i).*\\.(").append(String.join("|", exts)).append(')');
        }
        for (String other : otherPatterns)
        {
            if (pb.length() > 0)
            {
                pb.append('|');
            }
            pb.append(alternative(other));
        }
        return new Combination(exts, List.copyOf(otherGlobs.values()), pb.toString());
    }


    /**
     * Whether a type is offered where a FILE is chosen - the file choosers' type lists and the
     * combined filter: it is file based ({@code isFileBased()}) and not the legacy non-file shape,
     * a blank extension with the pattern {@code (?i).*\.} that {@code createFor("", ...)} produces.
     * The shape arm keeps a newer client right against an older peer, whose infos carry no mark
     * (the mark reads {@code true} when absent); it never matches the folder ({@code (?i)[^.]+}).
     * Static on purpose: an instance getter would become a sixth JSON property of this transported
     * bean.
     *
     * @param aFileInfo
     *            the type.
     * @return {@code true} when the type is opened from a file.
     */
    public static boolean offeredForFiles(FileInfo aFileInfo)
    {
        return aFileInfo.isFileBased() && !(CDT.isBlankOrNull(aFileInfo.getFileExtension())
                && LEGACY_NON_FILE_PATTERN.equals(aFileInfo.getFileNamePattern()));
    }


    /**
     * Create the info of a type that is not opened from a file (an API, a catalog, an environment):
     * extension, pattern, description and UUID exactly as {@code createFor("", aName, aUUID)}
     * builds them - so the info stays {@code equals} to the one an older peer knows - with
     * {@code isFileBased()} {@code false}.
     *
     * @param aName
     *            the type name.
     * @param aUUID
     *            the UUID identifying the type.
     * @return the created file info.
     */
    public static FileInfo createNonFile(String aName, String aUUID)
    {
        return createFor("", aName, aUUID).toBuilder().fileBased(false).build();
    }


    private static boolean isStandardPattern(FileInfo aFileInfo)
    {
        return ("(?i).*\\." + aFileInfo.getFileExtension()).equals(aFileInfo.getFileNamePattern());
    }


    /**
     * The top-level alternative a non-standard pattern becomes: {@code (?:<pattern>)}, or
     * {@code (?-i:<pattern>)} for one without its own {@code (?i)} - it keeps its case, the leading
     * {@code (?i)} of the extension group would widen it.
     */
    private static String alternative(String aPattern)
    {
        return (aPattern.startsWith("(?i)") ? "(?:" : "(?-i:") + aPattern + ")";
    }


    /**
     * Whether a non-standard pattern can join the combination as its own alternative (RV-P08): it
     * compiles WRAPPED - an unterminated {@code \Q} or comments mode {@code (?x)} compiles alone
     * but swallows the closing parenthesis - and has no numbered backreference, which would refer
     * to the extension group (group 1) once combined.
     */
    private static boolean joinsAsAlternative(@Nullable String aPattern)
    {
        if (aPattern == null || compiled(aPattern) == null)
        {
            return false;
        }
        return !hasNumberedBackreference(aPattern) && compiled(alternative(aPattern)) != null;
    }


    /** Whether a pattern holds {@code \1} .. {@code \9} outside an escaped backslash. */
    private static boolean hasNumberedBackreference(String aPattern)
    {
        int i = 0;
        while (i < aPattern.length() - 1)
        {
            if (aPattern.charAt(i) == '\\')
            {
                char next = aPattern.charAt(i + 1);
                if (next >= '1' && next <= '9')
                {
                    return true;
                }
                // the escaped character is consumed: \\1 is a backslash and a digit
                i += 2;
            }
            else
            {
                i++;
            }
        }
        return false;
    }


    /**
     * The glob a non-standard pattern spells: an optional leading inline-flag group ({@code (?i)},
     * {@code (?iu)}, ...), then {@code .*} (becomes {@code *}), {@code \.} (becomes {@code .}),
     * letters, digits, {@code _} and {@code -}; any other pattern gives {@code *.<extension>}.
     */
    private static String globOf(FileInfo aFileInfo, String aExtension)
    {
        String p = aFileInfo.getFileNamePattern();
        String rest = LEADING_FLAGS.matcher(p).replaceFirst("");
        StringBuilder glob = new StringBuilder();
        int i = 0;
        while (i < rest.length())
        {
            char c = rest.charAt(i);
            if (rest.startsWith(".*", i))
            {
                glob.append('*');
                i += 2;
            }
            else if (rest.startsWith("\\.", i))
            {
                glob.append('.');
                i += 2;
            }
            else if (Character.isLetterOrDigit(c) || c == '_' || c == '-')
            {
                glob.append(c);
                i++;
            }
            else
            {
                return "*." + aExtension;
            }
        }
        return glob.length() == 0 ? "*." + aExtension : glob.toString();
    }


    /**
     * Create a standard implementation for the given file name extension and File Type Name.
     *
     * @param aExtension
     *            the file name extension (e.g. json or csv).
     * @param aName
     *            the file type name. This is a short explanatory name that makes this info unique.
     * @return the created file info.
     */
    public static FileInfo createFor(String aExtension, String aName)
    {
        return createFor(aExtension, aName, null);
    }


    /**
     * Create a standard implementation for the given file name extension and File Type Name, with a
     * fixed UUID. The file name pattern matches any name ending in {@code .<extension>} (case
     * insensitive); the description is {@code "<name> (*.<extension>)"}.
     *
     * @param aExtension
     *            the file name extension (e.g. json or csv), used as is inside the regular
     *            expression of the pattern.
     * @param aName
     *            the file type name. This is a short explanatory name that makes this info unique.
     * @param aUUID
     *            the UUID identifying the file info; if this is {@code null} or blank, a random
     *            UUID is generated (see {@link #create(String, String, String, String)}).
     * @return the created file info.
     */
    public static FileInfo createFor(String aExtension, String aName, @Nullable String aUUID)
    {
        String pattern = "(?i).*\\." + aExtension;
        String descr = aName + " (*." + aExtension + ")";
        return create(aExtension, pattern, descr, aUUID);
    }


    /**
     * Find the first {@link FileInfo} in the given list whose extension matches the extension of
     * the given file name (case insensitive) <b>and</b> whose {@link #matchesName name pattern}
     * matches the whole name: {@code pom.xml} is not a Define-XML ({@code (?i)define\.xml}),
     * {@code Define.XML} is (PLAN-explorer-view T2 M-H1). Returns {@code null} when the file name
     * has no extension or when no matching FileInfo is found. With ambiguous extensions the first
     * match in iteration order wins.
     *
     * @param aFileName
     *            the file name to inspect (may be {@code null}).
     * @param aInfos
     *            the candidate file infos.
     * @return the matching FileInfo, or {@code null}.
     */
    public static @Nullable FileInfo findByFileName(@Nullable String aFileName,
            @Nullable List<FileInfo> aInfos)
    {
        if (aFileName == null || aInfos == null)
        {
            return null;
        }
        int dot = aFileName.lastIndexOf('.');
        if (dot < 0 || dot == aFileName.length() - 1)
        {
            return null;
        }
        String ext = aFileName.substring(dot + 1);
        for (FileInfo fi : aInfos)
        {
            if (ext.equalsIgnoreCase(fi.getFileExtension()) && fi.matchesName(aFileName))
            {
                return fi;
            }
        }
        return null;
    }


    /**
     * Whether a file name matches this info's file name pattern ({@code fileNamePattern}) as a
     * whole (a regular expression, as the file filters of the choosers use it). A blank pattern, or
     * one that is not a valid regular expression, matches every name: the extension alone then
     * decides, as it did before the pattern was honoured.
     *
     * @param aFileName
     *            the file name (no folder).
     * @return the answer.
     */
    public boolean matchesName(String aFileName)
    {
        Pattern p = compiled(fileNamePattern);
        return p == null || p.matcher(aFileName).matches();
    }


    private static @Nullable Pattern compiled(@Nullable String aPattern)
    {
        if (aPattern == null || aPattern.isBlank())
        {
            return null;
        }
        if (PATTERNS.size() > MAX_CACHED_PATTERNS)
        {
            // patterns come from the registered suppliers (and a remote server's): a few dozen;
            // the bound only keeps a misbehaving peer from growing the cache without end
            PATTERNS.clear();
        }
        return PATTERNS.computeIfAbsent(aPattern, FileInfo::compile).orElse(null);
    }


    private static Optional<Pattern> compile(String aPattern)
    {
        try
        {
            return Optional.of(Pattern.compile(aPattern));
        }
        catch (PatternSyntaxException e)
        {
            LOGGER.log(Level.WARNING,
                    "FileInfo pattern \"{0}\" is not a regular expression; its extension alone decides: {1}",
                    aPattern, e.getMessage());
            return Optional.empty();
        }
    }


    /**
     * Create a new instance.
     *
     * @param aExtension
     *            the value to be used as file name extension.
     * @param aPattern
     *            the value to be used as pattern.
     * @param aDescription
     *            the value to be used as description.
     * @param aUUID
     *            the value to be used as UUID. If this is null, a random UUID will be generated on
     *            the fly. This random id will change after application restart, so it can't be used
     *            to identify a instance permanently.
     * @return the new generated FileInfo.
     */
    public static FileInfo create(String aExtension, String aPattern, String aDescription,
            @Nullable String aUUID)
    {
        String uuid;
        if (CDT.isBlankOrNull(aUUID))
        {
            uuid = UUID.randomUUID().toString();
            LOGGER.log(Level.WARNING,
                    "No UUID given for FileInfo: extension=\"{0}\" pattern=\"{1}\" description=\"{2}\". Will use random UUID=\"{3}\".",
                    aExtension, aPattern, aDescription, uuid);
        }
        else
        {
            // isBlankOrNull(aUUID) was false, so aUUID is non-null here.
            uuid = Objects.requireNonNull(aUUID);
        }

        return FileInfo.builder().fileExtension(aExtension).fileNamePattern(aPattern)
                .description(aDescription).uuid(uuid).build();
    }

    /**
     * The file name extension, this file info is about.
     */
    private final String fileExtension;

    /**
     * A file name pattern that can be used to filter for valid file names.
     */
    private final String fileNamePattern;

    /**
     * A human understandable type description.
     */
    private final String description;

    /**
     * A system wide unique ID for this instance.
     */
    @NonNull
    private final String uuid;

    /**
     * Whether the type is opened from a file; {@code false} for an API, a catalog or an environment
     * ({@link #createNonFile(String, String)}). Outside {@code equals} / {@code hashCode}: the mark
     * is a property of the type the UUID already identifies, so a marked info and an older peer's
     * unmarked one stay equal. Defaults to {@code true}, also when JSON from an older peer lacks
     * the property. Choosers ask {@link #offeredForFiles(FileInfo)}, not this mark alone.
     */
    @Builder.Default
    @EqualsAndHashCode.Exclude
    private final boolean fileBased = true;

    @Override
    public String toString()
    {
        return description;
    }

    /**
     * The builder for {@link FileInfo} (completed by Lombok); its {@link #build()} requires a UUID.
     */
    public static class FileInfoBuilder
    {

        /**
         * Build the file info.
         *
         * @return the new file info.
         * @throws IllegalStateException
         *             if the UUID is {@code null} or blank.
         */
        public FileInfo build()
        {
            if (CDT.isBlankOrNull(uuid))
            {
                throw new IllegalStateException("UUID must not be empty or null!");
            }
            return _build();
        }
    }
}
