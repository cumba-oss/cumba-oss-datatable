package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * ⭐ {@link IDataValue#isMissingOrInvalid()}'s obligation, guarded over every implementation of this
 * package ({@code PLAN-bugfix-datavalues-missing-contract} DM-D3, T6): a value whose
 * {@link IDataValue#getValue()} is a {@link MissingValue} answers {@code true}. The engine asks a
 * cell this first and reads its value only when it answered {@code true}, so an implementation that
 * carried a {@code MissingValue} and answered {@code false} would be read as its present notation
 * text ({@code ".A"}, {@code "NA"}) — the defect the engine's {@code DataValues.of} wrapper had.
 *
 * <p>
 * The roster is EXACT against the package's compiled classes: a new {@link IDataValue} class reds
 * {@link #theRosterIsEveryValueClassOfThePackage} until it is listed here with the instances that
 * exercise it. A class that admits a {@code MissingValue} payload is exercised with every constant.
 * </p>
 *
 * <p>
 * ⚠ Per twin, not byte-shared: this (OSS) package holds six value classes, the internal one nine
 * ({@code DataValueComplex}, {@code DataValueVariable} and {@code DataValueFormatted} are internal
 * only). ⛔ Blind spot (g2): an {@link IDataValue} implementation in another package or repo is not
 * in this roster.
 * </p>
 */
class IDataValueMissingContractTest
{

    /** Present long values, the {@code Long} cache's edges and beyond it. */
    private static final long[] LONGS =
    {
            0L, 1L, -1L, 127L, 128L, -128L, -129L, 1000L, Long.MAX_VALUE, Long.MIN_VALUE
    };

    /**
     * The exact roster: every concrete {@link IDataValue} class of this package, with instances
     * that exercise it — every {@link MissingValue} constant where the class admits one.
     */
    private static Map<Class<?>, Supplier<List<IDataValue>>> roster()
    {
        Map<Class<?>, Supplier<List<IDataValue>>> r = new LinkedHashMap<>();
        r.put(DataValueBoolean.class,
                () -> List.of(new DataValueBoolean(true), new DataValueBoolean(false)));
        r.put(DataValueDouble.class, () ->
        {
            List<IDataValue> out = new ArrayList<>();
            out.add(new DataValueDouble(1.5));
            out.add(new DataValueDouble(Double.NaN));
            for (MissingValue m : MissingValue.values())
            {
                out.add(new DataValueDouble(m.asDouble()));
            }
            return out;
        });
        r.put(DataValueLong.class, () ->
        {
            List<IDataValue> out = new ArrayList<>();
            for (long l : LONGS)
            {
                out.add(new DataValueLong(l));
            }
            return out;
        });
        r.put(DataValueMissing.class, () ->
        {
            List<IDataValue> out = new ArrayList<>();
            for (MissingValue m : MissingValue.values())
            {
                out.add(new DataValueMissing(m));
            }
            return out;
        });
        r.put(DataValueOther.class, () ->
        {
            List<IDataValue> out = new ArrayList<>();
            out.add(new DataValueOther(new Object()));
            for (MissingValue m : MissingValue.values())
            {
                out.add(new DataValueOther(m));
            }
            return out;
        });
        r.put(DataValueString.class, () -> List.of(new DataValueString("x"),
                new DataValueString(""), new DataValueString(".A"), new DataValueString("NA")));
        return r;
    }


    @Test
    void theRosterIsEveryValueClassOfThePackage()
    {
        Set<String> listed = new TreeSet<>();
        roster().keySet().forEach(c -> listed.add(c.getName()));
        assertEquals(listed, valueClassesOfThePackage(),
                "the IDataValue classes of net.cumba.datatable.values moved — a new one is listed"
                        + " with the instances that exercise its isMissingOrInvalid() obligation");
        assertEquals(6, listed.size());
    }


    /** The obligation: {@code getValue() instanceof MissingValue ⇒ isMissingOrInvalid()}. */
    @Test
    void everyValueCarryingAMissingValueAnswersMissing()
    {
        List<IDataValue> all = new ArrayList<>();
        for (Map.Entry<Class<?>, Supplier<List<IDataValue>>> e : roster().entrySet())
        {
            List<IDataValue> instances = e.getValue().get();
            assertFalse(instances.isEmpty(), e.getKey().getSimpleName() + " has no instance");
            for (IDataValue v : instances)
            {
                assertSame(e.getKey(), v.getClass(), "an instance of its own roster row");
            }
            all.addAll(instances);
        }
        assertEquals(List.of(), breaches(all),
                "a value carrying a MissingValue answered isMissingOrInvalid() false");
        // DataValueMissing and DataValueOther, each over every constant: the obligation was
        // exercised, not vacuously true
        assertEquals(2L * MissingValue.values().length,
                all.stream().filter(v -> v.getValue() instanceof MissingValue).count());
    }


    /** The values among {@code aValues} that carry a {@code MissingValue} and answer false. */
    private static List<String> breaches(List<IDataValue> aValues)
    {
        List<String> out = new ArrayList<>();
        for (IDataValue v : aValues)
        {
            if (v.getValue() instanceof MissingValue m && !v.isMissingOrInvalid())
            {
                out.add(v.getClass().getName() + " carrying " + m.name());
            }
        }
        return out;
    }


    /** Each constant's own cell decodes to that constant (the identity the engine reads). */
    @Test
    void aMissingCellCarriesItsOwnConstant()
    {
        for (MissingValue m : MissingValue.values())
        {
            assertSame(m, new DataValueMissing(m).getValue());
            assertSame(m, new DataValueOther(m).getValue());
        }
    }


    /** A NaN-encoded double answers missing for every payload (the DOUBLE override). */
    @Test
    void aDoubleWithANaNPayloadAnswersMissing()
    {
        assertTrue(new DataValueDouble(Double.NaN).isMissingOrInvalid());
        for (MissingValue m : MissingValue.values())
        {
            assertTrue(new DataValueDouble(m.asDouble()).isMissingOrInvalid(), m::name);
        }
        assertFalse(new DataValueDouble(1.5).isMissingOrInvalid());
        assertFalse(new DataValueDouble(Double.POSITIVE_INFINITY).isMissingOrInvalid());
    }


    /** DM-D8: a long cell always holds a present number — false for every value. */
    @Test
    void aLongCellIsNeverMissing()
    {
        for (long l : LONGS)
        {
            DataValueLong v = new DataValueLong(l);
            assertFalse(v.isMissingOrInvalid(), () -> Long.toString(l));
            assertEquals(l, v.getValue().longValue(), "the value is the boxed long itself");
        }
    }


    /**
     * Sensitivity arm: the obligation check sees a breach — a value carrying a missing that answers
     * {@code false}, the shape the engine's wrapper had — so the green above is not the check being
     * blind; and the package scan sees a nested class (this anonymous one lives in the test
     * classes, so it is outside the main roster by construction).
     */
    @Test
    void theCheckSeesAValueThatBreaksTheObligation()
    {
        IDataValue breach = new DataValueOther(MissingValue.MIS_A)
        {

            @Override
            public boolean isMissingOrInvalid()
            {
                return false;
            }
        };
        assertEquals(List.of(breach.getClass().getName() + " carrying MIS_A"),
                breaches(List.of(new DataValueMissing(MissingValue.MIS_A), breach)));
        assertFalse(valueClassesOfThePackage().contains(breach.getClass().getName()));
    }


    /** Every concrete {@link IDataValue} class compiled into this package (nested ones too). */
    private static Set<String> valueClassesOfThePackage()
    {
        Path dir = codeSourceOf(IDataValue.class)
                .resolve(IDataValue.class.getPackageName().replace('.', '/'));
        TreeSet<String> out = new TreeSet<>();
        int seen = 0;
        try (Stream<Path> files = Files.list(dir))
        {
            for (Path p : files.filter(f -> f.getFileName().toString().endsWith(".class")).sorted()
                    .toList())
            {
                seen++;
                String simple = p.getFileName().toString();
                String binary = IDataValue.class.getPackageName() + "."
                        + simple.substring(0, simple.length() - ".class".length());
                Class<?> c;
                try
                {
                    c = Class.forName(binary, false, IDataValue.class.getClassLoader());
                }
                catch (ReflectiveOperationException | LinkageError e)
                {
                    throw new AssertionError(
                            "unreadable class " + binary + ", so the roster would be partial", e);
                }
                if (IDataValue.class.isAssignableFrom(c) && !c.isInterface()
                        && !Modifier.isAbstract(c.getModifiers()))
                {
                    out.add(c.getName());
                }
            }
        }
        catch (IOException e)
        {
            throw new AssertionError("cannot list " + dir, e);
        }
        assertTrue(seen >= 20, "only " + seen + " classes under " + dir
                + " — the scan is not seeing the package, the roster would pass vacuously");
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
                    root + " is not a classes directory — a jar would list nothing; refusing");
            return root;
        }
        catch (URISyntaxException e)
        {
            throw new AssertionError("un-parseable code source " + cs.getLocation(), e);
        }
    }
}
