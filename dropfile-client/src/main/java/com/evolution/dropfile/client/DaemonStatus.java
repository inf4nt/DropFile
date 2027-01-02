package com.evolution.dropfile.client;

/** @param detail the reason in words, empty for RUNNING and NOT_RUNNING */
public record DaemonStatus(DaemonState state, String detail) {
}
