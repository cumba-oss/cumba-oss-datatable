package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * ⭐ The producer-population ratchet of the datatable API module (R8 of
 * {@code PLAN-null-free-value-channel}, row D3 of
 * {@code PLAN-feature-null-free-value-channel-target}): every main-source method whose return type
 * is an {@link IDataValue} (or a subtype) and carries JSpecify's {@code @Nullable} is named here,
 * and the roster is an EXACT set.
 *
 * <p>
 * Why: the owner's target is that nothing in a value channel is ever {@code null} (NF §1). The
 * engine has its own ratchet ({@code ScalarSemanticsComputedMissingTest}); this module had none, so
 * a new {@code @Nullable IDataValue} producer could appear without anyone looking at it. A new one
 * reds because the set grew; a removed one reds because it shrank, and the author updates the
 * roster after looking at what moved. The roster may only shrink unless the new member is plumbing
 * (a control-flow {@code null} that never reaches a value channel) and says so.
 * </p>
 *
 * <p>
 * ⚠ What the roster holds today (2026-11-01): the {@code getAsDataValue*} converters of
 * {@link DataValueSupport} — control-flow plumbing whose {@code null} means "this converter does
 * not apply, try the next" and never leaves {@code getAsDataValue} (census bucket A, a non-goal of
 * the plan). This twin's own roster: the reduced datatable has five converters and no compare view.
 * </p>
 *
 * <p>
 * ⛔ Blind spots, stated: the walk covers this module's {@code target/classes} only (not
 * {@code cumba-oss-datatable-impl}, the providers or another repo), and sees only methods whose
 * {@code @Nullable} is the JSpecify one on the return type (runtime-retained, so reflection reads
 * it); a {@code null} returned through a non-annotated signature is NullAway's job, not this
 * test's.
 * </p>
 */
class NullableValueProducerCensusTest
{

    /** The exact roster: {@code class#method(parameter simple names)}. */
    private static final List<String> EXPECTED = List.of(
            "net.cumba.datatable.values.DataValueSupport#getAsDataValueBoolean(Object)",
            "net.cumba.datatable.values.DataValueSupport#getAsDataValueDouble(Object)",
            "net.cumba.datatable.values.DataValueSupport#getAsDataValueLong(Object)",
            "net.cumba.datatable.values.DataValueSupport#getAsDataValueMissing(Object)",
            "net.cumba.datatable.values.DataValueSupport#getAsDataValueString(Object)");

    /** Well below the module's class count, well above any partial scan. */
    private static final int MIN_CLASSES = 150;

    @Test
    void theNullableValueProducersAreExactlyTheRoster()
    {
        List<String> found = nullableValueProducers(classesOfModule(DataValueSupport.class));
        assertEquals(EXPECTED, found,
                "the @Nullable IDataValue producers of this module moved — a new one must be "
                        + "plumbing that never reaches a value channel (NF §1), and the roster is "
                        + "updated after looking at it; a removed one is taken off the roster");
        assertEquals(5, found.size());
    }


    /**
     * Sensitivity arm: the predicate finds a {@code @Nullable IDataValue} method (and a nullable
     * subtype return), and ignores a non-null one and a nullable non-value return — so a green
     * roster is not the predicate being blind to JSpecify's annotation.
     */
    @Test
    void thePredicateSeesANullableValueProducer()
    {
        assertEquals(
                List.of(Control.class.getName() + "#maybe(String)",
                        Control.class.getName() + "#maybeString()"),
                nullableValueProducers(List.of(Control.class)));
    }


    static List<String> nullableValueProducers(List<Class<?>> aClasses)
    {
        List<String> out = new ArrayList<>();
        for (Class<?> c : aClasses)
        {
            for (Method m : c.getDeclaredMethods())
            {
                if (m.isSynthetic() || m.isBridge()
                        || !IDataValue.class.isAssignableFrom(m.getReturnType()))
                {
                    continue;
                }
                if (m.getAnnotatedReturnType().isAnnotationPresent(Nullable.class))
                {
                    out.add(c.getName()
                            + "#" + m.getName() + "(" + Arrays.stream(m.getParameterTypes())
                                    .map(Class::getSimpleName).collect(Collectors.joining(","))
                            + ")");
                }
            }
        }
        out.sort(null);
        return out;
    }


    private static List<Class<?>> classesOfModule(Class<?> anAnchor)
    {
        Path root = codeSourceOf(anAnchor);
        List<Class<?>> out = new ArrayList<>();
        List<String> unreadable = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root))
        {
            for (Path p : files.filter(Files::isRegularFile)
                    .filter(f -> f.getFileName().toString().endsWith(".class")).sorted().toList())
            {
                String rel = root.relativize(p).toString();
                String binary = rel.substring(0, rel.length() - ".class".length()).replace('/', '.')
                        .replace('\\', '.');
                if (binary.endsWith("package-info") || binary.endsWith("module-info"))
                {
                    continue;
                }
                try
                {
                    // a class whose methods cannot be resolved later fails the census loudly
                    out.add(Class.forName(binary, false, anAnchor.getClassLoader()));
                }
                catch (ReflectiveOperationException | LinkageError e)
                {
                    unreadable.add(binary + " (" + e.getClass().getSimpleName() + ")");
                }
            }
        }
        catch (IOException e)
        {
            throw new AssertionError("cannot walk " + root, e);
        }
        // A class the scan cannot read is reported, never skipped: a silently partial population
        // would let the roster pass over what it did not see.
        assertTrue(unreadable.isEmpty(),
                "unreadable classes, so the census is partial: " + unreadable);
        assertTrue(out.size() >= MIN_CLASSES, "only " + out.size() + " classes under " + root
                + " — the scan is not seeing the module, the roster would pass vacuously");
        return out;
    }


    private static Path codeSourceOf(Class<?> anAnchor)
    {
        var cs = anAnchor.getProtectionDomain().getCodeSource();
        if (cs == null || cs.getLocation() == null)
        {
            return fail("no code source for " + anAnchor.getName());
        }
        try
        {
            Path root = Path.of(cs.getLocation().toURI());
            assertTrue(Files.isDirectory(root),
                    root + " is not a classes directory — a jar would enumerate nothing; refusing");
            return root;
        }
        catch (URISyntaxException e)
        {
            throw new AssertionError("un-parseable code source " + cs.getLocation(), e);
        }
    }

    /** The sensitivity arm's fixture: two nullable value producers, two that are not. */
    static final class Control
    {

        private Control()
        {
        }


        static @Nullable IDataValue maybe(String aText)
        {
            return aText.isEmpty() ? null : new DataValueString(aText);
        }


        static @Nullable DataValueString maybeString()
        {
            return null;
        }


        static IDataValue always()
        {
            return new DataValueString("x");
        }


        static @Nullable String notAValue()
        {
            return null;
        }
    }
}
