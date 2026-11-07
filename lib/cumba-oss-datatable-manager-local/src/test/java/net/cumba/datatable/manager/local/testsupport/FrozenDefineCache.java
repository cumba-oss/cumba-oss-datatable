package net.cumba.datatable.manager.local.testsupport;

// OSS-IDENTITY manager-local-test-support: byte-identical in cumba-oss-datatable too.
// Edit in cumba-datatable-manager-local, then copy; check_oss_identity.py fails on any divergence.

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;
import net.cumba.cdisc.define.DefineCache;
import net.cumba.cdisc.define.DefineSupport;

/**
 * A {@link DefineCache} on a frozen clock, so every entry stays inside the 2 s window for the whole
 * test, with a loader that counts its loads, installed as {@code DefineCache.sharedInstance()}
 * until {@link #close()} restores the previous instance (PLAN-bugfix-define-cache-stamp, review
 * M1). A re-read inside the window can then only come from {@code revalidate}, and a control's red
 * is a load count, not a timing accident.
 */
public final class FrozenDefineCache extends DefineCache implements AutoCloseable
{

    private static final long FROZEN_NOW = 1_000_000L;

    private final AtomicInteger loads = new AtomicInteger();

    private final Field sharedField;

    private final Object previous;

    private FrozenDefineCache(Field aSharedField, Object aPrevious)
    {
        sharedField = aSharedField;
        previous = aPrevious;
    }


    /**
     * Installs a new frozen cache as the shared instance; close it to restore the previous one.
     *
     * @return the installed cache.
     * @throws ReflectiveOperationException
     *             when the shared instance field cannot be set.
     */
    public static FrozenDefineCache install() throws ReflectiveOperationException
    {
        Field field = DefineCache.class.getDeclaredField("sharedInstance");
        field.setAccessible(true);
        FrozenDefineCache cache = new FrozenDefineCache(field, sharedInstance());
        field.set(null, cache);
        return cache;
    }


    /**
     * The number of defines loaded (parsed) through this cache.
     *
     * @return the load count.
     */
    public int loads()
    {
        return loads.get();
    }


    @Override
    protected long clock()
    {
        return FROZEN_NOW;
    }


    @Override
    protected DefineSupport loadDefine(URI aUri) throws IOException
    {
        loads.incrementAndGet();
        return new DefineSupport(aUri);
    }


    @Override
    public void close() throws IllegalAccessException
    {
        sharedField.set(null, previous);
    }
}
