package com.evolution.dropfiledaemon.bootstrap.procedure;

import com.evolution.dropfile.common.crypto.CryptoRSA;
import com.evolution.dropfile.store.identity.NodeIdentity;
import com.evolution.dropfile.store.identity.NodeIdentityStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.security.KeyPair;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NodeIdentityStoreInitializationProcedureTest {

    private NodeIdentityStore store;

    private NodeIdentityStoreInitializationProcedure underTest;

    @BeforeEach
    void before() {
        store = Mockito.mock(NodeIdentityStore.class);
        underTest = new NodeIdentityStoreInitializationProcedure(store);
    }

    @Test
    void initGeneratesAndSavesIdentityWhenStoreIsEmpty() throws Exception {
        when(store.get()).thenReturn(Optional.empty());

        underTest.init();

        ArgumentCaptor<NodeIdentity> captor = ArgumentCaptor.forClass(NodeIdentity.class);
        verify(store, times(1)).save(captor.capture());
        NodeIdentity saved = captor.getValue();
        // The keys must parse as RSA keys.
        CryptoRSA.getPublicKey(saved.publicKey());
        CryptoRSA.getPrivateKey(saved.privateKey());
    }

    @Test
    void initDoesNotSaveWhenIdentityExists() throws Exception {
        KeyPair keyPair = CryptoRSA.generateKeyPair();
        NodeIdentity existing = new NodeIdentity(
                keyPair.getPublic().getEncoded(),
                keyPair.getPrivate().getEncoded()
        );
        when(store.get()).thenReturn(Optional.of(existing));

        underTest.init();

        verify(store, never()).save(any());
    }

    @Test
    void secondInitDoesNotReplaceIdentityCreatedByFirst() throws Exception {
        AtomicReference<NodeIdentity> holder = new AtomicReference<>();
        when(store.get()).thenAnswer(invocation -> Optional.ofNullable(holder.get()));
        when(store.save(any())).thenAnswer(invocation -> {
            NodeIdentity value = invocation.getArgument(0);
            holder.set(value);
            return value;
        });

        underTest.init();
        NodeIdentity first = holder.get();
        underTest.init();

        verify(store, times(1)).save(any());
        assertThat(holder.get() == first, is(true));
    }

    @Test
    void initPropagatesExceptionFromStoreAndDoesNotSave() {
        IllegalStateException failure = new IllegalStateException("cannot read file");
        when(store.get()).thenThrow(failure);

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> underTest.init());

        assertThat(thrown == failure, is(true));
        verify(store, never()).save(any());
    }

    @Test
    void nodeIdentityRejectsNullKeys() {
        assertThrows(NullPointerException.class, () -> new NodeIdentity(null, new byte[]{1}));
        assertThrows(NullPointerException.class, () -> new NodeIdentity(new byte[]{1}, null));
    }
}
