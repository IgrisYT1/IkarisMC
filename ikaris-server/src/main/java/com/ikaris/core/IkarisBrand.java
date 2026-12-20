package com.ikaris.core;

import java.nio.charset.StandardCharsets;

/**
 * Distributed, tamper-resistant brand & creator attribution for IkarisMC.
 * Server F3 debug brand remains "IkarisMC"; attribution resolves to "Made By IgrisGaming".
 */
public final class IkarisBrand {
    public static final String SERVER_BRAND = "IkarisMC";
    public static final String VERSION = "1.1.7";

    private static final long EXPECTED_CREATOR_FNV1A = 3506167854897120460L;
    private static final long EXPECTED_MADE_BY_FNV1A = -6614927682652950950L;

    private static final byte[] PART_MADE = {0x17, 0x3B, 0x3E, 0x3F, 0x7A};
    private static final byte[] PART_BY   = {0x18, 0x23, 0x7A};
    private static final byte[] PART_CREATOR = {0x13, 0x3D, 0x28, 0x33, 0x29, 0x1D, 0x3B, 0x37, 0x33, 0x34, 0x3D};
    private static final byte XOR_KEY = 0x5A;

    private IkarisBrand() {}

    public static String creator() {
        byte[] out = new byte[PART_CREATOR.length];
        for (int i = 0; i < PART_CREATOR.length; i++) out[i] = (byte) (PART_CREATOR[i] ^ XOR_KEY);
        String resolved = new String(out, StandardCharsets.UTF_8);
        if (fnv1a64(resolved) != EXPECTED_CREATOR_FNV1A) {
            throw new IllegalStateException("IkarisMC creator integrity check failed");
        }
        return resolved;
    }

    public static String madeBy() {
        byte[] out = new byte[PART_MADE.length + PART_BY.length + PART_CREATOR.length];
        int pos = 0;
        for (byte b : PART_MADE) out[pos++] = (byte) (b ^ XOR_KEY);
        for (byte b : PART_BY) out[pos++] = (byte) (b ^ XOR_KEY);
        for (byte b : PART_CREATOR) out[pos++] = (byte) (b ^ XOR_KEY);
        String resolved = new String(out, StandardCharsets.UTF_8);
        if (fnv1a64(resolved) != EXPECTED_MADE_BY_FNV1A) {
            throw new IllegalStateException("IkarisMC attribution integrity check failed");
        }
        return resolved;
    }

    public static void verifyIntegrity() {
        creator();
        madeBy();
    }

    private static long fnv1a64(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h ^= (s.charAt(i) & 0xFFL);
            h *= 0x100000001b3L;
        }
        return h;
    }
}
