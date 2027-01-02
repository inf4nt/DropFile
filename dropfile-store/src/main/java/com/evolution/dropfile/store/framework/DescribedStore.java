package com.evolution.dropfile.store.framework;

/**
 * Builds the messages of store errors: the error, the store name and an optional hint.
 */
public interface DescribedStore {

    /**
     * A hint for error messages, such as the file that a store keeps. Empty when there is nothing to add.
     */
    default String describe() {
        return "";
    }

    default String errorMessage(String error) {
        String message = "%s. Store %s".formatted(error, getClass().getSimpleName());
        String hint = describe();
        return hint.isEmpty() ? message : "%s. %s".formatted(message, hint);
    }
}
