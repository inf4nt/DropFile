package com.evolution.dropfile.store.framework.single;

import com.evolution.dropfile.store.framework.DescribedStore;
import java.util.NoSuchElementException;
import java.util.Optional;

public interface SingleValueStore<V> extends DescribedStore {

    Optional<V> get();

    default V getRequired() {
        return get().orElseThrow(() -> new NoSuchElementException(errorMessage("No value found")));
    }

    V save(V value);

    V remove();

    default void validate(V value) {

    }
}
