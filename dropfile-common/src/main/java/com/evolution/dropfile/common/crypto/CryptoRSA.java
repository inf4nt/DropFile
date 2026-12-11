package com.evolution.dropfile.common.crypto;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Objects;

public class CryptoRSA {

    private static final String SHA256_WITH_RSA_ALGORITHM = "SHA256withRSA";

    private static final String RSA_ALGORITHM = "RSA";

    public static KeyPair generateKeyPair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(RSA_ALGORITHM);
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    public static PublicKey getPublicKey(byte[] publicKey) throws GeneralSecurityException {
        return KeyFactory.getInstance(RSA_ALGORITHM)
                .generatePublic(new X509EncodedKeySpec(publicKey));
    }

    public static PrivateKey getPrivateKey(byte[] privateKey) throws GeneralSecurityException {
        return KeyFactory.getInstance(RSA_ALGORITHM)
                .generatePrivate(new PKCS8EncodedKeySpec(privateKey));
    }

    // TODO Add domain separation to avoid accidental signature verification with the wrong data type
    // public static byte[] sign(String info, byte[] data, PrivateKey privateKey) throws GeneralSecurityException

    @Deprecated
    public static byte[] sign(byte[] data, PrivateKey privateKey) throws GeneralSecurityException {
        Signature signature = Signature.getInstance(SHA256_WITH_RSA_ALGORITHM);
        signature.initSign(privateKey);
        signature.update(data);
        return signature.sign();
    }

    public static byte[] sign(String info, byte[] data, PrivateKey privateKey) throws GeneralSecurityException {
        Objects.requireNonNull(info);
        Objects.requireNonNull(data);
        Objects.requireNonNull(privateKey);

        Signature signature = Signature.getInstance(SHA256_WITH_RSA_ALGORITHM);
        signature.initSign(privateKey);
        signature.update(info.getBytes(StandardCharsets.UTF_8));
        signature.update(data);
        return signature.sign();
    }

    public static void verify(String info, byte[] data, byte[] signature, PublicKey publicKey) throws GeneralSecurityException {
        Objects.requireNonNull(info);
        Objects.requireNonNull(data);
        Objects.requireNonNull(publicKey);
        Objects.requireNonNull(signature);

        Signature sig = Signature.getInstance(SHA256_WITH_RSA_ALGORITHM);
        sig.initVerify(publicKey);
        sig.update(info.getBytes(StandardCharsets.UTF_8));
        sig.update(data);
        boolean verify = sig.verify(signature);
        if (!verify) {
            throw new SecurityException("Signature verification failed for: " + info);
        }
    }

    @Deprecated
    public static void verify(byte[] data, byte[] signature, PublicKey publicKey) throws GeneralSecurityException {
        Signature sig = Signature.getInstance(SHA256_WITH_RSA_ALGORITHM);
        sig.initVerify(publicKey);
        sig.update(data);
        boolean verify = sig.verify(signature);
        if (!verify) {
            throw new SecurityException("Signature verification failed");
        }
    }
}
