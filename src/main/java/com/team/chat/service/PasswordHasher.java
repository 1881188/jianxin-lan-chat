package com.team.chat.service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** PBKDF2 password hashing using only the Java standard library. */
public final class PasswordHasher {
    private static final int SALT_BYTES = 16;
    private static final int ITERATIONS = 120_000;
    private static final int KEY_BITS = 256;

    private final SecureRandom random;

    public PasswordHasher() {
        this(new SecureRandom());
    }

    PasswordHasher(SecureRandom random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    public HashResult hash(String password) {
        requirePassword(password);
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        return new HashResult(
                Base64.getEncoder().encodeToString(derive(password, salt)),
                Base64.getEncoder().encodeToString(salt));
    }

    public boolean verify(String password, String expectedHash, String encodedSalt) {
        requirePassword(password);
        Objects.requireNonNull(expectedHash, "expectedHash");
        Objects.requireNonNull(encodedSalt, "encodedSalt");
        try {
            byte[] expected = Base64.getDecoder().decode(expectedHash);
            byte[] salt = Base64.getDecoder().decode(encodedSalt);
            byte[] actual = derive(password, salt);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Stored password hash is not valid Base64", exception);
        }
    }

    private static byte[] derive(String password, byte[] salt) {
        char[] chars = password.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, ITERATIONS, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException exception) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 is unavailable", exception);
        } finally {
            spec.clearPassword();
            Arrays.fill(chars, '\0');
        }
    }

    private static void requirePassword(String password) {
        Objects.requireNonNull(password, "password");
        if (password.isBlank()) throw new IllegalArgumentException("password must not be blank");
    }

    public record HashResult(String hash, String salt) { }
}
