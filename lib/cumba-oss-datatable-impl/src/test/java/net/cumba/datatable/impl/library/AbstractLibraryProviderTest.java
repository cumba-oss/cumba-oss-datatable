package net.cumba.datatable.impl.library;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.util.List;
import java.util.stream.Stream;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryMember;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class AbstractLibraryProviderTest
{

    /** Sets name and description from its constructor, as every real provider does. */
    private static final class NamedProvider extends AbstractLibraryProvider
    {

        private NamedProvider()
        {
            setName("Named");
            setDescription("A named provider");
        }


        @Override
        public List<FileInfo> getSupportedFileInfos()
        {
            return List.of();
        }


        @Override
        public @Nullable IDataTableLibrary provide(URI aUri, @Nullable FileInfo aFileInfo)
        {
            return null;
        }


        @Override
        public Stream<? extends ILibraryMember> provideLibraryMembers(IDataTableLibrary aLibrary)
        {
            return Stream.empty();
        }


        @Override
        public Stream<? extends DataTableColumnMeta> provideLibraryMemberColumns(
                ILibraryMember aMember)
        {
            return Stream.empty();
        }
    }

    @Test
    void theConstructorSetNameAndDescriptionAreReturned()
    {
        NamedProvider provider = new NamedProvider();

        assertEquals("Named", provider.getName());
        assertEquals("A named provider", provider.getDescription());
    }
}
