package net.cumba.datatable.io;

// OSS-IDENTITY datatable-entitlement: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.cumba.entitlement.Entitlements;
import net.cumba.entitlement.TestEntitlements;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The factory drops a supplier whose entitlements are not all granted (PLAN-license-feature-gating
 * LF1). Each test builds a FRESH factory: the shared singletons cache their suppliers for the life
 * of the JVM.
 */
class GenericServiceFactoryEntitlementTest
{

    /** The supplier type of this test, registered in this module's test services file. */
    public interface Bound extends IEntitlementBound
    {

        String id();
    }


    /** Names no entitlement: always loaded. */
    public static class Free implements Bound
    {

        @Override
        public String id()
        {
            return "free";
        }
    }


    /** Needs {@code test-a}. */
    public static class NeedsA implements Bound
    {

        @Override
        public String id()
        {
            return "a";
        }


        @Override
        public List<String> requiredEntitlements()
        {
            return List.of("test-a");
        }
    }


    /** Needs {@code test-a} and {@code test-b}. */
    public static class NeedsAandB implements Bound
    {

        @Override
        public String id()
        {
            return "ab";
        }


        @Override
        public List<String> requiredEntitlements()
        {
            return List.of("test-a", "test-b");
        }
    }


    private static final class Factory extends GenericServiceFactory<Bound, Object>
    {

        Factory()
        {
            super(Bound.class);
        }


        List<String> ids()
        {
            return getSuppliers().stream().map(Bound::id).toList();
        }
    }

    @AfterEach
    void restore()
    {
        TestEntitlements.resolveFromServices();
    }


    @Test
    void withNoProviderEverySupplierLoads()
    {
        TestEntitlements.install(null);
        assertEquals(List.of("free", "a", "ab"), new Factory().ids());
    }


    @Test
    void everythingGrantedLoadsEverySupplier()
    {
        TestEntitlements.grantAll();
        assertEquals(List.of("free", "a", "ab"), new Factory().ids());
        assertEquals(List.of(), List.copyOf(Entitlements.denied()));
    }


    @Test
    void aDeniedEntitlementDropsEverySupplierThatNeedsIt()
    {
        TestEntitlements.deny("test-a");
        assertEquals(List.of("free"), new Factory().ids());
        assertEquals(List.of("test-a"), List.copyOf(Entitlements.denied()));
    }


    @Test
    void aSupplierNeedingTwoIsDroppedWhenEitherIsDenied()
    {
        TestEntitlements.deny("test-b");
        assertEquals(List.of("free", "a"), new Factory().ids());
    }


    @Test
    void everyMissingNameIsAskedSoEveryRefusalIsRecorded()
    {
        TestEntitlements.deny("test-a", "test-b");
        assertEquals(List.of("free"), new Factory().ids());
        assertEquals(List.of("test-a", "test-b"), List.copyOf(Entitlements.denied()));
    }


    @Test
    void aQuestionBeforeTheLicenceGateFailsLoudlyAndCachesNothing()
    {
        // T2 review L1: the provider's "asked before the gate" is a defect to catch loudly
        // (PLAN-license-feature-gating 2.2), never a truncated list cached for the JVM's life
        TestEntitlements.install(aFeature ->
        {
            throw new IllegalStateException("entitlements asked before the licence gate");
        });
        Factory f = new Factory();
        IllegalStateException ex = assertThrows(IllegalStateException.class, f::ids);
        assertEquals("entitlements asked before the licence gate", ex.getMessage());
        TestEntitlements.grantAll();
        assertEquals(List.of("free", "a", "ab"), f.ids());
    }


    @Test
    void aSupplierThatIsNotEntitlementBoundIsAlwaysKept()
    {
        TestEntitlements.deny("test-a", "test-b");
        assertTrue(GenericServiceFactory.isEntitled(new Object()));
        assertFalse(GenericServiceFactory.isEntitled(new NeedsA()));
        assertTrue(GenericServiceFactory.isEntitled(new Free()));
    }


    @Test
    void theDefaultDeclarationIsEmpty()
    {
        assertEquals(List.of(), new IEntitlementBound()
        {
        }.requiredEntitlements());
    }
}
