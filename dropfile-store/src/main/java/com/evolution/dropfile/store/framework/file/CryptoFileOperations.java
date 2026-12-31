package com.evolution.dropfile.store.framework.file;

import com.evolution.dropfile.common.CommonUtils;
import com.evolution.dropfile.common.crypto.CryptoTunnel;
import com.evolution.dropfile.common.function.OutputStreamConsumer;
import com.evolution.dropfile.common.io.CloseShieldOutputStream;
import com.evolution.dropfile.common.io.InputStreamPipeline;
import com.evolution.dropfile.store.seed.InstallationSeedBootstrapStore;
import lombok.RequiredArgsConstructor;

import javax.crypto.AEADBadTagException;
import javax.crypto.SecretKey;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.UUID;

@RequiredArgsConstructor
public class CryptoFileOperations implements FileOperations {

    private static final byte[] CRYPTO_AAD = "crypto-file-operation-v1-aad".getBytes(StandardCharsets.UTF_8);

    private static final String CRYPTO_INFO = "crypto-file-operation-v1-info";

    private final FileOperations delegate;

    private final CryptoTunnel cryptoTunnel;

    private final InstallationSeedBootstrapStore installationSeedBootstrapStore;

    @Override
    public void removeAll(Path destination) throws IOException {
        delegate.removeAll(destination);
    }

    @Override
    public void write(Path destination, OutputStreamConsumer outputStreamConsumer) throws IOException {
        SecretKey secretKey = getSecretKey();

        delegate.write(destination, delegateOutputStream -> {
            CloseShieldOutputStream closeShieldOutputStream = CloseShieldOutputStream.stream(delegateOutputStream);

            try (OutputStream cipherOutputStream = cryptoTunnel.encryptWrapper(closeShieldOutputStream, CRYPTO_AAD, secretKey)) {
                outputStreamConsumer.accept(cipherOutputStream);
            } catch (GeneralSecurityException e) {
                throw new IOException(e.getMessage(), e);
            }
        });
    }

    @Override
    public InputStream read(Path destination) throws NoContentFoundException, IOException {
        return InputStreamPipeline.from(delegate.read(destination))
                .add(in -> {
                    SecretKey secretKey = getSecretKey();
                    return cryptoTunnel.decryptStreaming(in, CRYPTO_AAD, secretKey);
                })
                .add(in -> explainDecryptionFailure(in, destination))
                .get();
    }

    // The authentication tag is checked while the stream is read, so a wrong key shows up here and not in read().
    private InputStream explainDecryptionFailure(InputStream decrypted, Path source) {
        return new FilterInputStream(decrypted) {
            @Override
            public int read() throws IOException {
                try {
                    return super.read();
                } catch (IOException e) {
                    throw explain(e, source);
                }
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                try {
                    return super.read(buffer, offset, length);
                } catch (IOException e) {
                    throw explain(e, source);
                }
            }

            private IOException explain(IOException e, Path source) {
                if (!(e.getCause() instanceof AEADBadTagException)) {
                    return e;
                }
                return new IOException("Cannot decrypt " + source + ". Most likely the installation seed is not the one " +
                        "the file was encrypted with (check DROPFILE_DAEMON_INSTALLATION_SEED_DIRECTORY), " +
                        "or the file is damaged", e);
            }
        };
    }

    private SecretKey getSecretKey() throws IOException {
        byte[] rawSecret = getFingerprint();
        try {
            return cryptoTunnel.deriveSecretKey(rawSecret, CRYPTO_INFO);
        } catch (GeneralSecurityException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    private byte[] getFingerprint() {
        UUID seed = installationSeedBootstrapStore.getRequired();
        String string = cryptoTunnel.getAlgorithm() +
                CryptoFileOperations.class.getName() +
                seed;
        return CommonUtils.getFingerprint(string.getBytes(StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
    }
}
