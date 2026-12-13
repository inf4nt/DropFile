package com.evolution.dropfiledaemon.bootstrap.procedure;

import com.evolution.dropfile.store.secret.DaemonSecret;
import com.evolution.dropfile.store.secret.DaemonSecretStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class DaemonSecretsSingleValueStoreInitializationProcedureTest {

    private DaemonSecretStore store;

    private DaemonSecretsSingleValueStoreInitializationProcedure underTest;

    @BeforeEach
    void before() {
        store = Mockito.mock(DaemonSecretStore.class);
        underTest = new DaemonSecretsSingleValueStoreInitializationProcedure(store);
    }

    @Test
    void initSavesSecretWithTokenOnce() throws Exception {
        underTest.init();

        ArgumentCaptor<DaemonSecret> captor = ArgumentCaptor.forClass(DaemonSecret.class);
        verify(store, times(1)).save(captor.capture());
        assertThat(captor.getValue().daemonToken(), is(notNullValue()));
    }

    @Test
    void initTwiceSavesDifferentTokens() throws Exception {
        underTest.init();
        underTest.init();

        ArgumentCaptor<DaemonSecret> captor = ArgumentCaptor.forClass(DaemonSecret.class);
        verify(store, times(2)).save(captor.capture());
        List<DaemonSecret> saved = captor.getAllValues();
        assertThat(saved.get(0).daemonToken(), is(not(saved.get(1).daemonToken())));
    }

    @Test
    void initDoesNotReadTheStore() throws Exception {
        underTest.init();

        verify(store, never()).get();
        verify(store, never()).getRequired();
    }

    @Test
    void daemonSecretRejectsNullToken() {
        assertThrows(NullPointerException.class, () -> new DaemonSecret(null));
    }
}
