package com.railflow.favorites;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Opaque, authenticated keyset position. A restart invalidates old cursors. */
final class FavoriteCursor {
    record Position(LocalDateTime time, String id) {}

    private final SecureRandom random = new SecureRandom();
    private final SecretKey key = new SecretKeySpec(random.generateSeed(32), "AES");

    private Cipher cipher(int mode, byte[] nonce, long owner, String city) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD((owner + ":" + (city == null ? "" : city)).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    String encode(long owner, String city, FavoriteMapper.Row last) {
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        byte[] id = last.poiId().getBytes(StandardCharsets.UTF_8);
        long millis = last.createdAt().toInstant(ZoneOffset.UTC).toEpochMilli();
        byte[] data = ByteBuffer.allocate(8 + id.length).putLong(millis).put(id).array();
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, nonce, owner, city).doFinal(data);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array());
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException(failure);
        }
    }

    Position decode(long owner, String city, String cursor) {
        if (cursor == null) return new Position(null, null);
        if (cursor.length() > 512) throw Favorites.invalid();
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(cursor);
            if (bytes.length < 37 || !Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(cursor)) {
                throw Favorites.invalid();
            }
            byte[] nonce = new byte[12];
            ByteBuffer.wrap(bytes).get(nonce);
            byte[] data = cipher(Cipher.DECRYPT_MODE, nonce, owner, city)
                    .doFinal(bytes, nonce.length, bytes.length - nonce.length);
            long millis = ByteBuffer.wrap(data).getLong();
            return new Position(LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), ZoneOffset.UTC),
                    new String(data, 8, data.length - 8, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException | GeneralSecurityException invalid) {
            throw Favorites.invalid();
        }
    }
}
