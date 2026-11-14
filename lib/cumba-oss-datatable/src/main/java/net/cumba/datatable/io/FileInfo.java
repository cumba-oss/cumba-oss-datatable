package net.cumba.datatable.io;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import lombok.Builder;
import lombok.NonNull;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;
import net.cumba.datatable.help.CDT;
import org.jspecify.annotations.Nullable;

/**
 * A generic file info bean that can be used to build file filters in UIs or to simply understand
 * the file name conventions to be used for files to get handled correctly by a provider..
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

    /** The bound of the compiled-pattern cache. */
    private static final int MAX_CACHED_PATTERNS = 512;

    /** Compiled name patterns by their text; empty for one that does not compile. */
    private static final Map<String, Optional<Pattern>> PATTERNS = new ConcurrentHashMap<>();

    /**
     * Create a combined FileInfo that matches all elements that would match at least one of the
     * given {@link FileInfo}s.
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
     * given {@link FileInfo}s. Each extension is named once (compared ignoring case, the first
     * spelling kept) and blank extensions - folder-type infos - are left out, so the label lists
     * real extensions only. The UUID is derived from the pattern and the description, so the same
     * combination always has the same one (UT-C8-7b: it used to be random, with a WARNING per
     * call).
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
        Map<String, String> unique = new TreeMap<>();
        for (FileInfo fi : aFileInfos)
        {
            String ext = fi.getFileExtension();
            if (!CDT.isBlankOrNull(ext))
            {
                String e = ext.strip();
                unique.putIfAbsent(e.toLowerCase(Locale.ROOT), e);
            }
        }
        String[] exts = unique.values().toArray(String[]::new);
        String pattern = "(?i).*\\.(" + String.join("|", exts) + ")";

        String[] exts2 = Arrays.stream(exts)//
                .map(s -> ".*" + s)//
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
                .append(String.join(";", exts2));

        if (exts.length > 5)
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
