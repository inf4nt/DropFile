package com.evolution.dropfile.client;

/** Where the daemon listens and how long to wait for an answer. */
public record DaemonClientSettings(String host, int port, long requestTimeoutMillis) {
}
