package com.evolution.dropfile.store.framework.bootstrap;

import com.evolution.dropfile.store.framework.DescribedStore;
import java.util.NoSuchElementException;
import java.util.Optional;

public interface BootstrapStore<V> extends DescribedStore {

    default V getRequired() {
        return get().orElseThrow(() -> new NoSuchElementException(errorMessage("No value found")));
    }

    Optional<V> get();

    V save(V value);

    V remove();

    default void validate(V value) {

    }
}
