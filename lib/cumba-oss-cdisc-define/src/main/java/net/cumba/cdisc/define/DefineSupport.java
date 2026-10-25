package net.cumba.cdisc.define;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

import lombok.Getter;
import lombok.NonNull;
import net.cumba.datatable.help.CDT;
import org.jspecify.annotations.Nullable;

/**
 * Some support functions when working with the ODM structure of a define XML.
 */
public class DefineSupport
{

    private static Predicate<INamedElement> getNamePredicate(@Nullable String aName,
            boolean aCompareCaseInsensitive)
    {
        if (aCompareCaseInsensitive)
        {
            return e -> CDT.equalsIgnoreCase(e.getName(), aName);
        }
        else
        {
            return e -> Objects.equals(e.getName(), aName);
        }
    }


    /**
     * Finds an element of the given stream whose {@code Name} equals the given name. {@code null}
     * elements are skipped, and a {@code null} name matches nothing (DL26: it used to match an
     * element that has no {@code Name}, a defect of the define, never what a caller meant). When
     * several elements match, the first in stream — document — order is returned. The stream is
     * consumed.
     *
     * @param <T>
     *            the type of the named elements.
     * @param aStream
     *            the elements to search; {@code null} is treated as an empty stream.
     * @param aName
     *            the name to look for; may be {@code null}.
     * @param aCompareCaseInsensitive
     *            {@code true} to compare names ignoring case, {@code false} to compare them
     *            exactly.
     * @return a matching element, or an empty optional when none matches.
     */
    public static <T extends INamedElement> Optional<T> filterByName(@Nullable Stream<T> aStream,
            @Nullable String aName, boolean aCompareCaseInsensitive)
    {
        if (aStream == null || aName == null)
        {
            return Optional.empty();
        }

        return aStream//
                .filter(Objects::nonNull)//
                .filter(getNamePredicate(aName, aCompareCaseInsensitive))//
                .findFirst();
    }


    /**
     * Returns the description text of the given element, as
     * {@link #getDescriptionString(Description)} reads it.
     *
     * @param aElement
     *            the element whose description to read; may be {@code null}.
     * @return the text of the first {@link TranslatedText} of the element's description, or {@code
     *         null} when the element is {@code null} or has no description or no translated text.
     */
    public static @Nullable String getDescriptionString(@Nullable IDescribedElement aElement)
    {
        if (aElement == null)
        {
            return null;
        }
        return getDescriptionString(aElement.getDescription());
    }


    /**
     * Returns the text of the first {@link TranslatedText} of the given description, whatever its
     * language. Text written directly in the {@code Description} element (without a {@code
     * TranslatedText}) is not read.
     *
     * @param aDescription
     *            the description to read; may be {@code null}.
     * @return the first translated text, or {@code null} when the description is {@code null}, has
     *         no translated text, or the first one has no text.
     */
    public static @Nullable String getDescriptionString(@Nullable Description aDescription)
    {
        if (aDescription == null)
        {
            return null;
        }
        List<TranslatedText> translations = aDescription.getTranslatedTexts();
        // Explicit null + empty guard (instead of CDT.isEmptyOrNull) so NullAway can see that
        // translations is non-null at the dereference below.
        if (translations == null || translations.isEmpty())
        {
            return null;
        }
        return translations.get(0).getValue();
    }

    /**
     *
     */
    @Getter
    @NonNull
    private final URI uri;

    @Getter
    @NonNull
    private final ODM odm;

    private static final boolean NAMES_CASE_INSENSITIVE = true;

    /**
     * Create a new instance from the given file.
     *
     * @param aFile
     *            the file to load the {@link ODM} element from and use the URI from.
     * @throws IOException
     *             in case loading failed.
     */
    public DefineSupport(File aFile) throws IOException
    {
        this(aFile.toURI());
    }


    /**
     * Create a new instance from the given URI. This method uses the {@link DefineXmlParser} to
     * parse the content of the element referenced by the given URI.
     *
     * @param aURI
     *            the uri to load the {@link ODM} element from.
     * @throws IOException
     *             in case loading failed.
     */
    public DefineSupport(URI aURI) throws IOException
    {
        this(aURI, new DefineXmlParser().parse(aURI));
    }


    /**
     * Create a new instance from the give ODM and file.
     *
     * @param aFile
     *            the file to derive the URI from.
     * @param aOdm
     *            the ODM element to use as define xml.
     */
    public DefineSupport(File aFile, ODM aOdm)
    {
        this(aFile.toURI(), aOdm);
    }


    /**
     * Create a new instance from the give ODM and URI.
     *
     * @param aURI
     *            the URI that is the reference to the define.
     * @param aOdm
     *            the ODM element to use as define xml.
     */
    public DefineSupport(@NonNull URI aURI, @NonNull ODM aOdm)
    {
        uri = aURI;
        odm = aOdm;
    }


    /**
     * Internal null save helper method that converts a List into a Stream.
     *
     * @param <T>
     *            the type of the list and stream elements.
     * @param aList
     *            the list
     * @return the stream. This might be an empty stream if given List is null.
     */
    private <T> Stream<T> list2Stream(@Nullable List<T> aList)
    {
        return aList == null ? Stream.empty() : aList.stream();
    }


    /**
     * Internal null save helper method to retrieve a stream of {@link Standard}s from the given
     * element.
     *
     * @param aMdv
     *            the metadata element to retrieve the stream of standards from.
     * @return the stream of standards, that might be empty, but never null.
     */
    private Stream<Standard> map2Standard(@Nullable MetaDataVersion aMdv)
    {
        if (aMdv == null)
        {
            return Stream.empty();
        }
        Standards stds = aMdv.getStandards();
        if (stds == null)
        {
            return Stream.empty();
        }
        return list2Stream(stds.getStandards());
    }


    /**
     * Returns the {@link Study} elements of the define's root {@link ODM} element, in document
     * order.
     *
     * @return the studies; the stream may be empty but is never {@code null}; {@code null} entries
     *         are skipped.
     */
    public Stream<Study> getStudies()
    {
        List<Study> studies = odm.getStudies();
        if (studies == null)
        {
            return Stream.empty();
        }
        return studies.stream()//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the {@link GlobalVariables} of every study of the define, in document order; studies
     * without them contribute nothing.
     *
     * @return the global variables; the stream may be empty but is never {@code null}.
     */
    public Stream<GlobalVariables> getGlobalVariables()
    {
        return getStudies()//
                .map(Study::getGlobalVariables)//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the {@link MetaDataVersion} elements of every study of the define, in document order.
     *
     * @return the metadata versions; the stream may be empty but is never {@code null}; {@code
     *         null} entries are skipped.
     */
    public Stream<MetaDataVersion> getMetaDataVersions()
    {
        return getStudies()//
                .flatMap(s -> list2Stream(s.getMetaDataVersions()))//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the dataset definitions ({@link ItemGroupDef}) of every metadata version of every
     * study of the define, in document order.
     *
     * @return the dataset definitions; the stream may be empty but is never {@code null}; {@code
     *         null} entries are skipped.
     */
    public Stream<ItemGroupDef> getItemGroupDefs()
    {
        return getMetaDataVersions()//
                .flatMap(m -> list2Stream(m.getItemGroupDefs()))//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the variable definitions ({@link ItemDef}) of every metadata version of every study
     * of the define, in document order.
     *
     * @return the variable definitions; the stream may be empty but is never {@code null}; {@code
     *         null} entries are skipped.
     */
    public Stream<ItemDef> getItemDefs()
    {
        return getMetaDataVersions()//
                .flatMap(m -> list2Stream(m.getItemDefs()))//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the variable definition ({@link ItemDef}) whose {@code OID} equals the given one,
     * searched across all metadata versions. A {@code null} OID matches nothing (DL26).
     *
     * @param aOid
     *            the OID to look for; may be {@code null}.
     * @return the matching variable definition ({@link ItemDef}), or an empty optional when there
     *         is none.
     */
    public Optional<ItemDef> getItemDefByOid(@Nullable String aOid)
    {
        return getItemDefs()//
                .filter(i -> aOid != null && aOid.equals(i.getOid()))//
                .findFirst();
    }


    /**
     * Finds a variable definition ({@link ItemDef}) by its {@code Name}, searched across all
     * metadata versions. Names are compared case-insensitively
     * ({@link net.cumba.datatable.help.CDT#equalsIgnoreCase(String, String)}). A {@code null} name
     * matches an element that has no {@code Name}. Variables of different datasets can share a
     * name; which match is returned is then not specified.
     *
     * @param aName
     *            the variable name to look for; may be {@code null}.
     * @return a matching variable definition, or an empty optional when none matches.
     */
    public Optional<ItemDef> getItemDefByName(@Nullable String aName)
    {
        return getItemDefByName(aName, NAMES_CASE_INSENSITIVE);
    }


    /**
     * Finds a variable definition ({@link ItemDef}) by its {@code Name}, searched across all
     * metadata versions. A {@code null} name matches an element that has no {@code Name}. Variables
     * of different datasets can share a name; which match is returned is then not specified.
     *
     * @param aName
     *            the variable name to look for; may be {@code null}.
     * @param aCompareCaseInsensitive
     *            {@code true} to compare names ignoring case, {@code false} to compare them
     *            exactly.
     * @return a matching variable definition, or an empty optional when none matches.
     */
    public Optional<ItemDef> getItemDefByName(@Nullable String aName,
            boolean aCompareCaseInsensitive)
    {
        return filterByName(getItemDefs(), aName, aCompareCaseInsensitive);
    }


    /**
     * Returns the codelists ({@link CodeList}) of every metadata version of every study of the
     * define, in document order.
     *
     * @return the codelists; the stream may be empty but is never {@code null}; {@code null}
     *         entries are skipped.
     */
    public Stream<CodeList> getCodeLists()
    {
        return getMetaDataVersions()//
                .flatMap(m -> list2Stream(m.getCodeLists()))//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the method definitions ({@link MethodDef}) of every metadata version of every study
     * of the define, in document order.
     *
     * @return the method definitions; the stream may be empty but is never {@code null}; {@code
     *         null} entries are skipped.
     */
    public Stream<MethodDef> getMethodDefs()
    {
        return getMetaDataVersions()//
                .flatMap(m -> list2Stream(m.getMethodDefs()))//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the value list definitions ({@link ValueListDef}) of every metadata version of every
     * study of the define, in document order.
     *
     * @return the value list definitions; the stream may be empty but is never {@code null}; {@code
     *         null} entries are skipped.
     */
    public Stream<ValueListDef> getValueListDefs()
    {
        return getMetaDataVersions()//
                .flatMap(m -> list2Stream(m.getValueListDefs()))//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the where clause definitions ({@link WhereClauseDef}) of every metadata version of
     * every study of the define, in document order.
     *
     * @return the where clause definitions; the stream may be empty but is never {@code null};
     *         {@code null} entries are skipped.
     */
    public Stream<WhereClauseDef> getWhereClauseDefs()
    {
        return getMetaDataVersions()//
                .flatMap(m -> list2Stream(m.getWhereClauseDefs()))//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the comment definitions ({@link CommentDef}) of every metadata version of every study
     * of the define, in document order.
     *
     * @return the comment definitions; the stream may be empty but is never {@code null}; {@code
     *         null} entries are skipped.
     */
    public Stream<CommentDef> getCommentDefs()
    {
        return getMetaDataVersions()//
                .flatMap(m -> list2Stream(m.getCommentDefs()))//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the {@link Standard} elements of the {@code def:Standards} of every metadata version
     * of every study of the define, in document order. A Define-XML document before 2.1 has none.
     *
     * @return the standards; the stream may be empty but is never {@code null}; {@code null}
     *         entries are skipped.
     */
    public Stream<Standard> getStandards()
    {
        return getMetaDataVersions()//
                .flatMap(this::map2Standard)//
                .filter(Objects::nonNull);
    }


    /**
     * Returns the codelist ({@link CodeList}) whose {@code OID} equals the given one, searched
     * across all metadata versions. A {@code null} OID matches nothing (DL26).
     *
     * @param aOid
     *            the OID to look for; may be {@code null}.
     * @return the matching codelist ({@link CodeList}), or an empty optional when there is none.
     */
    public Optional<CodeList> getCodeListByOid(@Nullable String aOid)
    {
        return getCodeLists()//
                .filter(cdl -> aOid != null && aOid.equals(cdl.getOid()))//
                .findFirst();
    }


    /**
     * Returns the method definition ({@link MethodDef}) whose {@code OID} equals the given one,
     * searched across all metadata versions. A {@code null} OID matches nothing (DL26).
     *
     * @param aOid
     *            the OID to look for; may be {@code null}.
     * @return the matching method definition ({@link MethodDef}), or an empty optional when there
     *         is none.
     */
    public Optional<MethodDef> getMethodDefByOID(@Nullable String aOid)
    {
        return getMethodDefs()//
                .filter(md -> aOid != null && aOid.equals(md.getOid()))//
                .findFirst();
    }


    /**
     * Returns the comment definition ({@link CommentDef}) whose {@code OID} equals the given one,
     * searched across all metadata versions. A {@code null} OID matches nothing (DL26).
     *
     * @param aOid
     *            the OID to look for; may be {@code null}.
     * @return the matching comment definition ({@link CommentDef}), or an empty optional when there
     *         is none.
     */
    public Optional<CommentDef> getCommentDefByOID(@Nullable String aOid)
    {
        return getCommentDefs()//
                .filter(cd -> aOid != null && aOid.equals(cd.getOid()))//
                .findFirst();
    }


    /**
     * Returns the standard ({@link Standard}) whose {@code OID} equals the given one, searched
     * across all metadata versions. A {@code null} OID matches nothing (DL26).
     *
     * @param aOid
     *            the OID to look for; may be {@code null}.
     * @return the matching standard ({@link Standard}), or an empty optional when there is none.
     */
    public Optional<Standard> getStandardByOID(@Nullable String aOid)
    {
        return getStandards()//
                .filter(std -> aOid != null && aOid.equals(std.getOid()))//
                .findFirst();
    }


    /**
     * Returns the where clause definition ({@link WhereClauseDef}) whose {@code OID} equals the
     * given one, searched across all metadata versions. A {@code null} OID matches an element that
     * has no {@code OID}.
     *
     * @param aOid
     *            the OID to look for; may be {@code null}.
     * @return the matching where clause definition ({@link WhereClauseDef}), or an empty optional
     *         when there is none.
     */
    public Optional<WhereClauseDef> getWhereClauseDefByOid(@Nullable String aOid)
    {
        return getWhereClauseDefs()//
                .filter(wc -> aOid != null && aOid.equals(wc.getOid()))//
                .findFirst();
    }


    /**
     * Returns the value list definition ({@link ValueListDef}) whose {@code OID} equals the given
     * one, searched across all metadata versions. A {@code null} OID matches nothing (DL26).
     *
     * @param aOid
     *            the OID to look for; may be {@code null}.
     * @return the matching value list definition ({@link ValueListDef}), or an empty optional when
     *         there is none.
     */
    public Optional<ValueListDef> getValueListDefByOid(@Nullable String aOid)
    {
        return getValueListDefs()//
                .filter(vl -> aOid != null && aOid.equals(vl.getOid()))//
                .findFirst();
    }


    /**
     * Finds a dataset definition ({@link ItemGroupDef}) by its {@code Name}, searched across all
     * metadata versions. Names are compared case-insensitively
     * ({@link net.cumba.datatable.help.CDT#equalsIgnoreCase(String, String)}). A {@code null} name
     * matches an element that has no {@code Name}.
     *
     * @param aName
     *            the dataset name to look for; may be {@code null}.
     * @return a matching dataset definition, or an empty optional when none matches.
     */
    public Optional<ItemGroupDef> getItemGroupDefByName(@Nullable String aName)
    {
        return getItemGroupDefByName(aName, NAMES_CASE_INSENSITIVE);
    }


    /**
     * Finds a dataset definition ({@link ItemGroupDef}) by its {@code Name}, searched across all
     * metadata versions. A {@code null} name matches an element that has no {@code Name}.
     *
     * @param aName
     *            the dataset name to look for; may be {@code null}.
     * @param aCompareCaseInsensitive
     *            {@code true} to compare names ignoring case, {@code false} to compare them
     *            exactly.
     * @return a matching dataset definition, or an empty optional when none matches.
     */
    public Optional<ItemGroupDef> getItemGroupDefByName(@Nullable String aName,
            boolean aCompareCaseInsensitive)
    {
        return filterByName(getItemGroupDefs(), aName, aCompareCaseInsensitive);
    }


    /**
     * Returns the dataset definition ({@link ItemGroupDef}) whose {@code OID} equals the given one,
     * searched across all metadata versions. A {@code null} OID matches nothing (DL26).
     *
     * @param aOid
     *            the OID to look for; may be {@code null}.
     * @return the matching dataset definition ({@link ItemGroupDef}), or an empty optional when
     *         there is none.
     */
    public Optional<ItemGroupDef> getItemGroupDefByOid(@Nullable String aOid)
    {
        return getItemGroupDefs()//
                .filter(v -> aOid != null && aOid.equals(v.getOid()))//
                .findFirst();
    }


    /**
     * Finds the dataset definition ({@link ItemGroupDef}) whose data file, as resolved by
     * {@link #getUriFor(ItemGroupDef)}, equals the given URI. The URIs are compared with
     * {@link URI#equals(Object)}, without normalisation. A {@code null} URI matches nothing, and a
     * dataset definition whose {@code href} is no valid URI reference is skipped (DL26).
     *
     * @param aUri
     *            the data file URI to look for; may be {@code null}.
     * @return a matching dataset definition, or an empty optional when none matches.
     */
    public Optional<ItemGroupDef> getItemGroupDefByURI(@Nullable URI aUri)
    {
        if (aUri == null)
        {
            return Optional.empty();
        }
        return getItemGroupDefs()//
                .filter(v -> aUri.equals(uriForOrNull(v)))//
                .findFirst();
    }


    /**
     * {@link #getUriFor(ItemGroupDef)}, with an {@code href} that is no valid URI reference
     * answered as {@code null}: such a dataset definition cannot be the one a URI names (DL26: the
     * lookup used to throw through for an unrelated definition's bad href).
     */
    private @Nullable URI uriForOrNull(ItemGroupDef aItemGroup)
    {
        try
        {
            return getUriFor(aItemGroup);
        }
        catch (IllegalArgumentException e)
        {
            return null;
        }
    }


    /**
     * Returns the variable definitions ({@link ItemDef}) of the given dataset, in the order of its
     * {@link ItemRef}s. Each reference is resolved by its {@code ItemOID} with
     * {@link #getItemDefByOid(String)}; a reference whose variable definition is not found is
     * skipped.
     *
     * @param aGroup
     *            the dataset definition; may be {@code null}.
     * @return the variable definitions; empty when the dataset is {@code null} or has no item
     *         references, never {@code null}.
     */
    public Stream<ItemDef> getItemsForItemGroup(@Nullable ItemGroupDef aGroup)
    {
        if (aGroup == null)
        {
            return Stream.empty();
        }
        return list2Stream(aGroup.getItemRefs())//
                .map(ItemRef::getItemOID)//
                .map(this::getItemDefByOid)//
                .filter(Optional::isPresent)//
                .map(Optional::get)//
        ;
    }


    /**
     * Finds a variable of the given dataset by its {@code Name}, among the variables
     * {@link #getItemsForItemGroup(ItemGroupDef)} returns. Names are compared case-insensitively
     * ({@link net.cumba.datatable.help.CDT#equalsIgnoreCase(String, String)}). A {@code null} name
     * matches an element that has no {@code Name}.
     *
     * @param aGroup
     *            the dataset definition; may be {@code null}, which matches nothing.
     * @param aName
     *            the variable name to look for; may be {@code null}.
     * @return a matching variable definition, or an empty optional when none matches.
     */
    public Optional<ItemDef> getItemForName(@Nullable ItemGroupDef aGroup, @Nullable String aName)
    {
        return getItemForName(aGroup, aName, NAMES_CASE_INSENSITIVE);
    }


    /**
     * Finds a variable of the given dataset by its {@code Name}, among the variables
     * {@link #getItemsForItemGroup(ItemGroupDef)} returns. A {@code null} name matches a variable
     * that has no {@code Name}.
     *
     * @param aGroup
     *            the dataset definition; may be {@code null}, which matches nothing.
     * @param aName
     *            the variable name to look for; may be {@code null}.
     * @param aCompareCaseInsensitive
     *            {@code true} to compare names ignoring case, {@code false} to compare them
     *            exactly.
     * @return a matching variable definition, or an empty optional when none matches.
     */
    public Optional<ItemDef> getItemForName(@Nullable ItemGroupDef aGroup, @Nullable String aName,
            boolean aCompareCaseInsensitive)
    {
        return filterByName(getItemsForItemGroup(aGroup), aName, aCompareCaseInsensitive);
    }


    /**
     * Returns the location of the given dataset's data file: the {@code href} of its {@code
     * def:leaf}, resolved against the URI of this define.
     *
     * @param aItemGroup
     *            the dataset definition; may be {@code null}.
     * @return the resolved data file URI, or {@code null} when the dataset definition is {@code
     *         null} or has no {@code def:leaf} or no {@code href}.
     * @throws IllegalArgumentException
     *             when the {@code href} is not a valid URI reference (for example an unescaped
     *             space), see {@link URI#create(String)}.
     */
    public @Nullable URI getUriFor(@Nullable ItemGroupDef aItemGroup)
    {
        if (aItemGroup == null)
        {
            return null;
        }
        Leaf l = aItemGroup.getLeaf();
        if (l == null)
        {
            return null;
        }
        String href = l.getHref();
        if (href == null)
        {
            return null;
        }
        return uri.resolve(href);
    }

}
