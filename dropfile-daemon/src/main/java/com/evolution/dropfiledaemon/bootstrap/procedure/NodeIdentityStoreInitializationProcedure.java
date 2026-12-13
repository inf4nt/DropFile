package com.evolution.dropfiledaemon.bootstrap.procedure;

import com.evolution.dropfile.common.crypto.CryptoRSA;
import com.evolution.dropfile.store.framework.single.SingleValueStoreInitializationProcedure;
import com.evolution.dropfile.store.identity.NodeIdentity;
import com.evolution.dropfile.store.identity.NodeIdentityStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.security.KeyPair;

@Slf4j
@Component
@RequiredArgsConstructor
public class NodeIdentityStoreInitializationProcedure
        implements SingleValueStoreInitializationProcedure {

    private final NodeIdentityStore store;

    @Override
    public void init() throws Exception {
        if (store.get().isEmpty()) {
            log.info("No node identity found. Initializing");
            KeyPair keyPair = CryptoRSA.generateKeyPair();
            store.save(new NodeIdentity(
                    keyPair.getPublic().getEncoded(),
                    keyPair.getPrivate().getEncoded()
            ));
        }
    }
}
