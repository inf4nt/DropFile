package com.evolution.dropfile.client;

/** Whether the daemon can be used, and if not, why. */
public enum DaemonState {
    RUNNING, NOT_RUNNING, REJECTED, TOKEN_UNREADABLE, NO_ANSWER
}
