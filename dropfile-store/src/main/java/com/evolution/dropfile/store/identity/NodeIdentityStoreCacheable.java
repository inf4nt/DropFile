package com.evolution.dropfile.store.identity;

import com.evolution.dropfile.store.framework.CacheableKeyValueStore;
import com.evolution.dropfile.store.framework.single.CacheableDefaultSingleValueStore;

public class NodeIdentityStoreCacheable
        extends CacheableDefaultSingleValueStore<NodeIdentity>
        implements NodeIdentityStore {

    public NodeIdentityStoreCacheable(CacheableKeyValueStore<NodeIdentity> store) {
        super(store);
    }
}
