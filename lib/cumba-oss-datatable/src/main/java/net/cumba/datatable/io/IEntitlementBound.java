package net.cumba.datatable.io;

// OSS-IDENTITY datatable-entitlement: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.List;

/**
 * Something that is loaded only when every entitlement it names is granted
 * ({@link net.cumba.entitlement.Entitlements}). A {@link GenericServiceFactory} drops such a
 * supplier when one of its entitlements is not granted, as if its jar were not installed. Without a
 * provider (the open-source builds, the licence-free clients) everything is granted.
 */
public interface IEntitlementBound
{

    /**
     * The entitlement names ({@link net.cumba.entitlement.EntitledFeature}) this needs.
     *
     * @return the names; empty (the default) means it is always loaded.
     */
    default List<String> requiredEntitlements()
    {
        return List.of();
    }
}
