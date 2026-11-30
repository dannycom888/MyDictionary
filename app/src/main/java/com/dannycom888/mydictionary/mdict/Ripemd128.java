package com.dannycom888.mydictionary.mdict;

/**
 * Pure-Java RIPEMD-128 (the original RIPEMD with 128-bit output), needed
 * because neither JCE nor Android ships RIPEMD-128. MDict uses it to derive
 * the key-block-info decryption key for Encrypted="2" files:
 * key = RIPEMD-128(checksumBytes + little-endian 0x3695).
 *
 * Implementation follows the reference specification (Dobbertin, Bosselaers,
 * Preneel 1996) — dual-line 64-step compression, MD4-style padding.
 */
public final class Ripemd128 {

    private static final int[] R_LEFT = {
        0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15,
        7, 4, 13, 1, 10, 6, 15, 3, 12, 0, 9, 5, 2, 14, 11, 8,
        3, 10, 14, 4, 9, 15, 8, 1, 2, 7, 0, 6, 13, 11, 5, 12,
        1, 9, 11, 10, 0, 8, 12, 4, 13, 3, 7, 15, 14, 5, 6, 2
    };
    private static final int[] R_RIGHT = {
        5, 14, 7, 0, 9, 2, 11, 4, 13, 6, 15, 8, 1, 10, 3, 12,
        6, 11, 3, 7, 0, 13, 5, 10, 14, 15, 8, 12, 4, 9, 1, 2,
        15, 5, 1, 3, 7, 14, 6, 9, 11, 8, 12, 2, 10, 0, 4, 13,
        8, 6, 4, 1, 3, 11, 15, 0, 5, 12, 2, 13, 9, 7, 10, 14
    };
    private static final int[] S_LEFT = {
        11, 14, 15, 12, 5, 8, 7, 9, 11, 13, 14, 15, 6, 7, 9, 8,
        7, 6, 8, 13, 11, 9, 7, 15, 7, 12, 15, 9, 11, 7, 13, 12,
        11, 13, 6, 7, 14, 9, 13, 15, 14, 8, 13, 6, 5, 12, 7, 5,
        11, 12, 14, 15, 14, 15, 9, 8, 9, 14, 5, 6, 8, 6, 5, 12
    };
    private static final int[] S_RIGHT = {
        8, 9, 9, 11, 13, 15, 15, 5, 7, 7, 8, 11, 14, 14, 12, 6,
        9, 13, 15, 7, 12, 8, 9, 11, 7, 7, 12, 7, 6, 15, 13, 11,
        9, 7, 15, 11, 8, 6, 6, 14, 12, 13, 5, 14, 13, 13, 7, 5,
        15, 5, 8, 11, 14, 14, 6, 14, 6, 9, 12, 9, 12, 5, 15, 8
    };
    private static final int[] K_LEFT = {0x00000000, 0x5a827999, 0x6ed9eba1, 0x8f1bbcdc};
    private static final int[] K_RIGHT = {0x50a28be6, 0x5c4dd124, 0x6d703ef3, 0x00000000};

    private Ripemd128() {}

    private static int f(int round, int x, int y, int z) {
        switch (round) {
            case 0: return x ^ y ^ z;
            case 1: return (x & y) | (~x & z);
            case 2: return (x | ~y) ^ z;
            default: return (x & z) | (y & ~z);
        }
    }

    public static byte[] hash(byte[] data) {
        int h0 = 0x67452301, h1 = 0xefcdab89, h2 = 0x98badcfe, h3 = 0x10325476;

        // MD4-style padding: 0x80, zeros, 8-byte little-endian bit length.
        long bitLen = (long) data.length * 8L;
        int padLen = data.length + 1;
        while (padLen % 64 != 56) padLen++;
        byte[] padded = new byte[padLen + 8];
        System.arraycopy(data, 0, padded, 0, data.length);
        padded[data.length] = (byte) 0x80;
        for (int i = 0; i < 8; i++) {
            padded[padLen + i] = (byte) (bitLen >>> (8 * i));
        }

        int[] x = new int[16];
        for (int block = 0; block < padded.length; block += 64) {
            for (int i = 0; i < 16; i++) {
                int o = block + i * 4;
                x[i] = (padded[o] & 0xff)
                        | ((padded[o + 1] & 0xff) << 8)
                        | ((padded[o + 2] & 0xff) << 16)
                        | ((padded[o + 3] & 0xff) << 24);
            }
            int a = h0, b = h1, c = h2, d = h3;
            int aa = h0, bb = h1, cc = h2, dd = h3;
            for (int j = 0; j < 64; j++) {
                int round = j / 16;
                // Original RIPEMD step: T = ROL_s(A + f(B,C,D) + X + K);
                // then (A,D,C,B) := (D,C,B,T). (No +E / ROL-10 — that is
                // RIPEMD-160, not 128.)
                int t = Integer.rotateLeft(a + f(round, b, c, d) + x[R_LEFT[j]] + K_LEFT[round], S_LEFT[j]);
                a = d; d = c; c = b; b = t;

                int rRound = 3 - round;
                int tt = Integer.rotateLeft(aa + f(rRound, bb, cc, dd) + x[R_RIGHT[j]] + K_RIGHT[round], S_RIGHT[j]);
                aa = dd; dd = cc; cc = bb; bb = tt;
            }
            int t = h1 + c + dd;
            h1 = h2 + d + aa;
            h2 = h3 + a + bb;
            h3 = h0 + b + cc;
            h0 = t;
        }

        byte[] out = new byte[16];
        int[] hs = {h0, h1, h2, h3};
        for (int i = 0; i < 4; i++) {
            out[i * 4] = (byte) hs[i];
            out[i * 4 + 1] = (byte) (hs[i] >>> 8);
            out[i * 4 + 2] = (byte) (hs[i] >>> 16);
            out[i * 4 + 3] = (byte) (hs[i] >>> 24);
        }
        return out;
    }
}
