package com.evolution.dropfiletui.screen;

import com.evolution.dropfiletui.app.BackgroundTasks;
import com.evolution.dropfiletui.app.UiContext;
import com.evolution.dropfiletui.component.FormDialog;
import com.evolution.dropfiletui.component.FormField;
import com.evolution.dropfiletui.daemon.DaemonApi;
import com.evolution.dropfiletui.daemon.DaemonException;
import com.evolution.dropfiletui.daemon.TrustedPeer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** "connections connect": with an access key, or as one more address of a peer that is trusted already. */
public class ConnectForm {

    private interface Request {
        void send() throws DaemonException;
    }

    private final UiContext ui;

    private final DaemonApi daemon;

    private final Failures failures;

    private final Runnable onConnected;

    private final FormDialog dialog;

    /**
     * @param peer       a trusted peer to offer, if any
     * @param hasCurrent true if there is a current peer
     */
    public ConnectForm(UiContext ui, DaemonApi daemon, Failures failures, String address, Optional<TrustedPeer> peer,
                       boolean hasCurrent, Runnable onConnected) {
        this(ui, daemon, failures, address, peer, hasCurrent, onConnected, Optional.empty());
    }

    /** @param chosen the peer that is chosen in "Connect with" at the start, instead of the access key */
    public ConnectForm(UiContext ui, DaemonApi daemon, Failures failures, String address, Optional<TrustedPeer> peer,
                       boolean hasCurrent, Runnable onConnected, Optional<TrustedPeer> chosen) {
        this.ui = ui;
        this.daemon = daemon;
        this.failures = failures;
        this.onConnected = onConnected;

        List<String> options = new ArrayList<>(List.of("access key"));
        peer.ifPresent(value -> options.add("peer " + value.fingerprint()
                .substring(0, Math.min(12, value.fingerprint().length()))));
        if (hasCurrent) {
            options.add("current peer");
        }
        FormField.Text target = new FormField.Text("Address", address, false)
                .checkedBy(value -> value.isBlank() ? "Address cannot be empty" : null);
        FormField.Choice with = new FormField.Choice("Connect with", options, chosen.isPresent() ? 1 : 0);
        FormField.Text key = new FormField.Text("Access key", "", true)
                .checkedBy(value -> value.isBlank() ? "Access key cannot be empty" : null);
        key.visibleWhen(() -> with.index() == 0);

        this.dialog = new FormDialog(ui.screens(), "connections connect", List.of(), List.of(target, with, key), 13,
                "Connect", target, () -> {
            String where = target.value().strip();
            if (with.index() == 0) {
                send(where, () -> daemon.connect(where, key.value().strip()));
            } else if (peer.isPresent() && with.index() == 1) {
                send(where, () -> daemon.connectKnown(where, peer.get().fingerprint()));
            } else {
                send(where, () -> daemon.connectCurrent(where));
            }
        });
    }

    public void open() {
        ui.screens().push(dialog);
    }

    private void send(String address, Request request) {
        BackgroundTasks.Task task = ui.tasks().run(
                () -> {
                    request.send();
                    return address;
                },
                connected -> {
                    dialog.close();
                    ui.messages().show("Connected: " + connected);
                    onConnected.run();
                },
                failure -> {
                    dialog.showReady();
                    failures.show("connections connect", failure);
                });
        dialog.showBusy("Connecting...", task::cancel);
    }
}
