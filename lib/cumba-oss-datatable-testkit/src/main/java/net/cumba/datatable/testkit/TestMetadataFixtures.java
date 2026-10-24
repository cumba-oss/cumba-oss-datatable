package net.cumba.datatable.testkit;

// OSS-IDENTITY datatable-testkit: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import net.cumba.datatable.metadata.ICodeList;
import net.cumba.datatable.metadata.ICodelistEntry;
import net.cumba.datatable.metadata.IColumnMetadata;
import net.cumba.datatable.metadata.IDataTableMetadata;
import net.cumba.datatable.metadata.IMetadataLibrary;
import net.cumba.datatable.values.DataValueType;
import org.jspecify.annotations.Nullable;

/**
 * Lightweight in-memory {@link IMetadataLibrary} fixtures for tests in this package and sibling
 * test packages. No dependency on {@code datatable.impl}.
 */
public final class TestMetadataFixtures
{

    private TestMetadataFixtures()
    {
    }


    /**
     * Starts a metadata library fixture.
     *
     * @param aName
     *            the library name
     * @return a new library builder
     */
    public static LibBuilder lib(String aName)
    {
        return new LibBuilder(aName);
    }


    /**
     * Starts a dataset metadata fixture.
     *
     * @param aName
     *            the dataset name
     * @return a new dataset builder
     */
    public static TableBuilder table(String aName)
    {
        return new TableBuilder(aName);
    }


    /**
     * Starts a column metadata fixture.
     *
     * @param aName
     *            the column name
     * @param aIndex
     *            the ordinal index of the column in its dataset, reported by {@code getIndex()}
     * @param aType
     *            the column's value type
     * @return a new column builder
     */
    public static ColumnBuilder column(String aName, int aIndex, DataValueType aType)
    {
        return new ColumnBuilder(aName, aIndex, aType);
    }


    /**
     * Starts a codelist fixture; its value type is always {@link DataValueType#STRING}.
     *
     * @param aName
     *            the codelist name
     * @return a new codelist builder
     */
    public static CodelistBuilder codelist(String aName)
    {
        return new CodelistBuilder(aName);
    }


    /**
     * A codelist term without an NCI concept id (see {@link #entry(String, String, String)}), so it
     * never appears in a code map.
     *
     * @param aCode
     *            the submission value
     * @param aDecode
     *            the decoded value
     * @return the term, carrying no metadata of its own
     */
    public static ICodelistEntry entry(String aCode, String aDecode)
    {
        return new FixtureCodelistEntry(aCode, aDecode, null);
    }


    /**
     * A codelist term that also carries its NCI concept id.
     *
     * <p>
     * ⚠ {@code ICodelistEntry.getConceptId()} defaults to {@code null}, and
     * {@code MetadataLibraryProvider.getCodelistCodeMap} keeps only entries where <b>both</b>
     * {@code getCodeValue()} and {@code getConceptId()} are non-null. A fixture built with the
     * two-argument {@link #entry(String, String)} therefore yields an <b>empty</b> code map however
     * many terms it declares — so any test of that accessor built on it passes vacuously. Use this
     * overload whenever the assertion is about {@code getCodelistCodeMap}.
     * </p>
     */
    public static ICodelistEntry entry(String aCode, String aDecode, String aConceptId)
    {
        return new FixtureCodelistEntry(aCode, aDecode, aConceptId);
    }

    // ------------------------------------------------------------------
    // Builders
    // ------------------------------------------------------------------

    /**
     * Builds an {@link IMetadataLibrary} fixture. Its dataset lookup by name ignores case, its
     * codelist lookup does not, and it reports column names as case-insensitive.
     */
    public static final class LibBuilder
    {

        private final String name;

        private @Nullable String version;

        private final List<IDataTableMetadata> tables = new ArrayList<>();

        private final List<ICodeList> codelists = new ArrayList<>();

        private final Map<String, Object> meta = new LinkedHashMap<>();

        LibBuilder(String aName)
        {
            name = aName;
        }


        /**
         * Sets the library version; unset, the library reports {@code null}.
         *
         * @param aVersion
         *            the version
         * @return this builder
         */
        public LibBuilder version(String aVersion)
        {
            version = aVersion;
            return this;
        }


        /**
         * Adds a dataset; the library lists its datasets in the order added.
         *
         * @param aTable
         *            the dataset metadata
         * @return this builder
         */
        public LibBuilder table(IDataTableMetadata aTable)
        {
            tables.add(aTable);
            return this;
        }


        /**
         * Adds a codelist; the library lists its codelists in the order added.
         *
         * @param aCodelist
         *            the codelist
         * @return this builder
         */
        public LibBuilder codelist(ICodeList aCodelist)
        {
            codelists.add(aCodelist);
            return this;
        }


        /**
         * Adds a library-level metadata value, replacing an earlier value of the same key.
         *
         * @param aKey
         *            the metadata key
         * @param aValue
         *            the value; not {@code null}, which {@link #build()} refuses
         * @return this builder
         */
        public LibBuilder meta(String aKey, Object aValue)
        {
            meta.put(aKey, aValue);
            return this;
        }


        /**
         * Builds the immutable library from the values set so far; the builder may be reused.
         *
         * @return the library fixture
         * @throws NullPointerException
         *             when a metadata value, or an element added to this builder, is {@code null}
         */
        public IMetadataLibrary build()
        {
            return new FixtureLibrary(name, version, List.copyOf(tables), List.copyOf(codelists),
                    Map.copyOf(meta));
        }
    }


    /**
     * Builds an {@link IDataTableMetadata} fixture. Its column lookup by name ignores case, and it
     * has no table URI.
     */
    public static final class TableBuilder
    {

        private final String name;

        private @Nullable String label;

        private @Nullable String className;

        private List<String> subClassNames = List.of();

        private @Nullable String structure;

        private final List<IColumnMetadata> columns = new ArrayList<>();

        private final Map<String, Object> meta = new LinkedHashMap<>();

        TableBuilder(String aName)
        {
            name = aName;
        }


        /**
         * Sets the dataset label; unset, the dataset reports {@code null}.
         *
         * @param aLabel
         *            the label
         * @return this builder
         */
        public TableBuilder label(String aLabel)
        {
            label = aLabel;
            return this;
        }


        /**
         * Sets the observation class name, for example {@code FINDINGS}; unset, the dataset reports
         * {@code null}.
         *
         * @param aClassName
         *            the class name
         * @return this builder
         */
        public TableBuilder className(String aClassName)
        {
            className = aClassName;
            return this;
        }


        /**
         * The study-declared {@code def:SubClass} names, most specific first — the tier
         * {@code AdamStructureContext.declaredSubClassesOf} and
         * {@code MetadataLibraryProvider.getDeclaredSubClasses} read.
         */
        public TableBuilder subClassNames(String... aSubClassNames)
        {
            subClassNames = List.of(aSubClassNames);
            return this;
        }


        /**
         * Sets the dataset structure description; unset, the dataset reports {@code null}.
         *
         * @param aStructure
         *            the structure description
         * @return this builder
         */
        public TableBuilder structure(String aStructure)
        {
            structure = aStructure;
            return this;
        }


        /**
         * Adds a column; the dataset lists its columns in the order added.
         *
         * @param aCol
         *            the column metadata
         * @return this builder
         */
        public TableBuilder column(IColumnMetadata aCol)
        {
            columns.add(aCol);
            return this;
        }


        /**
         * Adds a dataset-level metadata value, replacing an earlier value of the same key.
         *
         * @param aKey
         *            the metadata key
         * @param aValue
         *            the value; not {@code null}, which {@link #build()} refuses
         * @return this builder
         */
        public TableBuilder meta(String aKey, Object aValue)
        {
            meta.put(aKey, aValue);
            return this;
        }


        /**
         * Builds the immutable dataset metadata from the values set so far; the builder may be
         * reused.
         *
         * @return the dataset fixture
         * @throws NullPointerException
         *             when a metadata value, or an element added to this builder, is {@code null}
         */
        public IDataTableMetadata build()
        {
            return new FixtureTable(name, label, className, List.copyOf(subClassNames), structure,
                    List.copyOf(columns), Map.copyOf(meta));
        }
    }


    /**
     * Builds an {@link IColumnMetadata} fixture. It has no display format and no native type, a key
     * sequence of {@code 0} and is never a by-group column.
     */
    public static final class ColumnBuilder
    {

        private final String name;

        private final int index;

        private final DataValueType type;

        private @Nullable String label;

        private @Nullable String core;

        private @Nullable String role;

        private @Nullable String codelist;

        private int length;

        private final Map<String, Object> meta = new LinkedHashMap<>();

        ColumnBuilder(String aName, int aIndex, DataValueType aType)
        {
            name = aName;
            index = aIndex;
            type = aType;
        }


        /**
         * Sets the column label; unset, the column reports {@code null}.
         *
         * @param aLabel
         *            the label
         * @return this builder
         */
        public ColumnBuilder label(String aLabel)
        {
            label = aLabel;
            return this;
        }


        /**
         * Sets the CDISC core designation, for example {@code Req}, {@code Exp} or {@code Perm};
         * unset, the column reports {@code null}.
         *
         * @param aCore
         *            the core designation
         * @return this builder
         */
        public ColumnBuilder core(String aCore)
        {
            core = aCore;
            return this;
        }


        /**
         * Sets the column role, for example {@code Identifier} or {@code Timing}; unset, the column
         * reports {@code null}.
         *
         * @param aRole
         *            the role
         * @return this builder
         */
        public ColumnBuilder role(String aRole)
        {
            role = aRole;
            return this;
        }


        /**
         * Sets the name of the codelist the column refers to; unset, the column reports
         * {@code null}.
         *
         * @param aCodelist
         *            the codelist name
         * @return this builder
         */
        public ColumnBuilder codelist(String aCodelist)
        {
            codelist = aCodelist;
            return this;
        }


        /**
         * Sets the column length; unset, the column reports {@code 0}, meaning no length specified.
         *
         * @param aLength
         *            the length
         * @return this builder
         */
        public ColumnBuilder length(int aLength)
        {
            length = aLength;
            return this;
        }


        /**
         * Adds a column-level metadata value, replacing an earlier value of the same key.
         *
         * @param aKey
         *            the metadata key
         * @param aValue
         *            the value; not {@code null}, which {@link #build()} refuses
         * @return this builder
         */
        public ColumnBuilder meta(String aKey, Object aValue)
        {
            meta.put(aKey, aValue);
            return this;
        }


        /**
         * Builds the immutable column metadata from the values set so far; the builder may be
         * reused.
         *
         * @return the column fixture
         * @throws NullPointerException
         *             when a metadata value, or an element added to this builder, is {@code null}
         */
        public IColumnMetadata build()
        {
            return new FixtureColumn(name, label, index, type, core, role, codelist, length,
                    Map.copyOf(meta));
        }
    }


    /**
     * Builds an {@link ICodeList} fixture whose value type is always {@link DataValueType#STRING}.
     */
    public static final class CodelistBuilder
    {

        private final String name;

        private static final DataValueType TYPE = DataValueType.STRING;

        private @Nullable Boolean extensible;

        private final List<ICodelistEntry> entries = new ArrayList<>();

        private final Map<String, Object> meta = new LinkedHashMap<>();

        CodelistBuilder(String aName)
        {
            name = aName;
        }


        /**
         * Sets whether the codelist is extensible; unset, the codelist reports {@code null},
         * meaning unknown.
         *
         * @param aExt
         *            {@code true} for extensible, {@code false} for non-extensible, {@code null}
         *            for unknown
         * @return this builder
         */
        public CodelistBuilder extensible(Boolean aExt)
        {
            extensible = aExt;
            return this;
        }


        /**
         * Adds a term; the codelist lists its terms in the order added.
         *
         * @param aEntry
         *            the term
         * @return this builder
         */
        public CodelistBuilder entry(ICodelistEntry aEntry)
        {
            entries.add(aEntry);
            return this;
        }


        /**
         * Adds a term without a concept id, see {@link TestMetadataFixtures#entry(String, String)}.
         *
         * @param aCode
         *            the submission value
         * @param aDecode
         *            the decoded value
         * @return this builder
         */
        public CodelistBuilder entry(String aCode, String aDecode)
        {
            return entry(TestMetadataFixtures.entry(aCode, aDecode));
        }


        /**
         * See {@link TestMetadataFixtures#entry(String, String, String)} — needed for code maps.
         */
        public CodelistBuilder entry(String aCode, String aDecode, String aConceptId)
        {
            return entry(TestMetadataFixtures.entry(aCode, aDecode, aConceptId));
        }


        /**
         * Adds a codelist-level metadata value, replacing an earlier value of the same key.
         *
         * @param aKey
         *            the metadata key
         * @param aValue
         *            the value; not {@code null}, which {@link #build()} refuses
         * @return this builder
         */
        public CodelistBuilder meta(String aKey, Object aValue)
        {
            meta.put(aKey, aValue);
            return this;
        }


        /**
         * Builds the immutable codelist from the values set so far; the builder may be reused.
         *
         * @return the codelist fixture
         * @throws NullPointerException
         *             when a metadata value, or an element added to this builder, is {@code null}
         */
        public ICodeList build()
        {
            return new FixtureCodelist(name, TYPE, extensible, List.copyOf(entries),
                    Map.copyOf(meta));
        }
    }

    // ------------------------------------------------------------------
    // Immutable records backing the builders
    // ------------------------------------------------------------------


    private record FixtureLibrary(String name, @Nullable String version,
            List<IDataTableMetadata> tables, List<ICodeList> codelists,
            Map<String, Object> meta) implements IMetadataLibrary
    {

        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public @Nullable String getVersion()
        {
            return version;
        }


        @Override
        public boolean isColumnNameCaseSensitive()
        {
            return false;
        }


        @Override
        public List<IDataTableMetadata> getDataTables()
        {
            return tables;
        }


        @Override
        public Optional<IDataTableMetadata> getDataTable(String aName)
        {
            for (IDataTableMetadata t : tables)
            {
                if (t.getName().equalsIgnoreCase(aName))
                {
                    return Optional.of(t);
                }
            }
            return Optional.empty();
        }


        @Override
        public List<ICodeList> getCodelists()
        {
            return codelists;
        }


        @Override
        public Optional<ICodeList> getCodelist(String aName)
        {
            for (ICodeList c : codelists)
            {
                if (c.getName().equals(aName))
                {
                    return Optional.of(c);
                }
            }
            return Optional.empty();
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return Collections.unmodifiableSet(meta.keySet());
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.ofNullable(meta.get(aKey));
        }
    }


    private record FixtureTable(String name, @Nullable String label, @Nullable String className,
            List<String> subClassNames, @Nullable String structure, List<IColumnMetadata> columns,
            Map<String, Object> meta) implements IDataTableMetadata
    {

        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public @Nullable String getLabel()
        {
            return label;
        }


        @Override
        public @Nullable URI getTableURI()
        {
            return null;
        }


        @Override
        public List<IColumnMetadata> getColumns()
        {
            return columns;
        }


        @Override
        public Optional<IColumnMetadata> getColumn(String aName)
        {
            for (IColumnMetadata c : columns)
            {
                if (c.getName().equalsIgnoreCase(aName))
                {
                    return Optional.of(c);
                }
            }
            return Optional.empty();
        }


        @Override
        public @Nullable String getClassName()
        {
            return className;
        }


        @Override
        public List<String> getSubClassNames()
        {
            return subClassNames;
        }


        @Override
        public @Nullable String getStructure()
        {
            return structure;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return Collections.unmodifiableSet(meta.keySet());
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.ofNullable(meta.get(aKey));
        }
    }


    private record FixtureColumn(String name, @Nullable String label, int index, DataValueType type,
            @Nullable String core, @Nullable String role, @Nullable String codelist, int length,
            Map<String, Object> meta) implements IColumnMetadata
    {

        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public @Nullable String getLabel()
        {
            return label;
        }


        @Override
        public @Nullable String getDisplayFormat()
        {
            return null;
        }


        @Override
        public int getIndex()
        {
            return index;
        }


        @Override
        public DataValueType getType()
        {
            return type;
        }


        @Override
        public int getLength()
        {
            return length;
        }


        @Override
        public @Nullable String getNativeType()
        {
            return null;
        }


        @Override
        public int getKeySequence()
        {
            return 0;
        }


        @Override
        public boolean isByGroup()
        {
            return false;
        }


        @Override
        public @Nullable String getCore()
        {
            return core;
        }


        @Override
        public @Nullable String getRole()
        {
            return role;
        }


        @Override
        public @Nullable String getCodelist()
        {
            return codelist;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return Collections.unmodifiableSet(meta.keySet());
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.ofNullable(meta.get(aKey));
        }
    }


    private record FixtureCodelist(String name, DataValueType type, @Nullable Boolean extensible,
            List<ICodelistEntry> entries, Map<String, Object> meta) implements ICodeList
    {

        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public DataValueType getValueType()
        {
            return type;
        }


        @Override
        public List<ICodelistEntry> getEntries()
        {
            return entries;
        }


        @Override
        public @Nullable Boolean isExtensible()
        {
            return extensible;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return Collections.unmodifiableSet(meta.keySet());
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.ofNullable(meta.get(aKey));
        }
    }


    /** A codelist entry; the fixtures never give an entry metadata of its own. */
    private record FixtureCodelistEntry(String code, String decode,
            @Nullable String conceptId) implements ICodelistEntry
    {

        @Override
        public String getCodeValue()
        {
            return code;
        }


        @Override
        public @Nullable String getConceptId()
        {
            return conceptId;
        }


        @Override
        public String getDecodeValue()
        {
            return decode;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return Collections.emptySet();
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.empty();
        }
    }

}
