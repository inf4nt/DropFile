package com.evolution.dropfile.store.identity;

import com.evolution.dropfile.store.framework.KeyValueStore;
import com.evolution.dropfile.store.framework.single.DefaultSingleValueStore;

public class DefaultNodeIdentityStore
        extends DefaultSingleValueStore<NodeIdentity>
        implements NodeIdentityStore {

    public DefaultNodeIdentityStore(KeyValueStore<NodeIdentity> store) {
        super(store);
    }
}
