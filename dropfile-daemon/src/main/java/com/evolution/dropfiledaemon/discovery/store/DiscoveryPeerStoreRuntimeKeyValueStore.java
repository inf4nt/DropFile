package com.evolution.dropfiledaemon.discovery.store;

import com.evolution.dropfile.store.framework.RuntimeKeyValueStore;
import org.springframework.stereotype.Component;

@Component
public class DiscoveryPeerStoreRuntimeKeyValueStore
        extends RuntimeKeyValueStore<DiscoveryPeer>
        implements DiscoveryPeerStore {

}
