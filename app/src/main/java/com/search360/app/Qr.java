package com.search360.app;

import java.io.UnsupportedEncodingException;

/**
 * QR Code encoder (byte mode, versions 1-40, four error-correction levels). Generates the symbol locally, as the
 * website's QR Studio does. Written from the ISO/IEC 18004 algorithm; the result is checked by decoding it.
 */
final class Qr {
    static final int L = 0, M = 1, Q = 2, H = 3;
    private static final int[] FORMAT_BITS = {1, 0, 3, 2};
    // index 0..3 = L, M, Q, H; entry [ecl][version]
    private static final int[][] ECC_PER_BLOCK = {
        {-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30},
        {-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28},
        {-1, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30},
        {-1, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30}
    };
    private static final int[][] NUM_BLOCKS = {
        {-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25},
        {-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49},
        {-1, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59, 62, 65, 68},
        {-1, 1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35, 37, 40, 42, 45, 48, 51, 54, 57, 60, 63, 66, 70, 74, 77, 81}
    };

    final int version, size, ecl;
    private final boolean[][] dark;
    private final boolean[][] fn;

    boolean get(int x, int y) { return x >= 0 && y >= 0 && x < size && y < size && dark[y][x]; }
    /** True inside the three 7x7 finder squares (plus their separators), which are drawn separately in styled output. */
    boolean inFinder(int x, int y) {
        return (x < 8 && y < 8) || (x >= size - 8 && y < 8) || (x < 8 && y >= size - 8);
    }

    static Qr encode(String text, int ecl) {
        byte[] data;
        try { data = text.getBytes("UTF-8"); } catch (UnsupportedEncodingException e) { data = text.getBytes(); }
        int version = -1, usedBits = 0;
        for (int v = 1; v <= 40; v++) {
            int cap = numDataCodewords(v, ecl) * 8;
            int cc = v < 10 ? 8 : 16;
            if (data.length < (1 << cc) && 4 + cc + data.length * 8 <= cap) { version = v; usedBits = 4 + cc + data.length * 8; break; }
        }
        if (version < 0) throw new IllegalArgumentException("That is too long for a QR code.");
        java.util.BitSet bb = new java.util.BitSet();
        int[] len = {0};
        append(bb, len, 4, 4);                                    // byte mode
        append(bb, len, data.length, version < 10 ? 8 : 16);
        for (byte b : data) append(bb, len, b & 0xFF, 8);
        int cap = numDataCodewords(version, ecl) * 8;
        append(bb, len, 0, Math.min(4, cap - len[0]));
        append(bb, len, 0, (8 - len[0] % 8) % 8);
        for (int pad = 0xEC; len[0] < cap; pad ^= 0xEC ^ 0x11) append(bb, len, pad, 8);
        byte[] cw = new byte[cap / 8];
        for (int i = 0; i < len[0]; i++) if (bb.get(i)) cw[i >>> 3] |= 1 << (7 - (i & 7));
        return new Qr(version, ecl, cw);
    }
    private static void append(java.util.BitSet bb, int[] len, int val, int n) {
        for (int i = n - 1; i >= 0; i--) { if (((val >>> i) & 1) != 0) bb.set(len[0]); len[0]++; }
    }

    private Qr(int ver, int ecl, byte[] dataCodewords) {
        this.version = ver; this.ecl = ecl; this.size = ver * 4 + 17;
        dark = new boolean[size][size]; fn = new boolean[size][size];
        drawFunctionPatterns();
        byte[] all = addEccAndInterleave(dataCodewords);
        drawCodewords(all);
        int best = 0, bestPenalty = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            applyMask(m); drawFormatBits(m);
            int p = penalty();
            if (p < bestPenalty) { best = m; bestPenalty = p; }
            applyMask(m);                                          // undo (xor)
        }
        applyMask(best); drawFormatBits(best);
    }

    private void setFn(int x, int y, boolean v) { dark[y][x] = v; fn[y][x] = true; }

    private void drawFunctionPatterns() {
        for (int i = 0; i < size; i++) { setFn(6, i, i % 2 == 0); setFn(i, 6, i % 2 == 0); }
        finder(3, 3); finder(size - 4, 3); finder(3, size - 4);
        int[] pos = alignPositions();
        int n = pos.length;
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
            if ((i == 0 && j == 0) || (i == 0 && j == n - 1) || (i == n - 1 && j == 0)) continue;
            align(pos[i], pos[j]);
        }
        drawFormatBits(0);
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int bits = version << 12 | rem;
            for (int i = 0; i < 18; i++) {
                boolean c = ((bits >>> i) & 1) != 0;
                int a = size - 11 + i % 3, b = i / 3;
                setFn(a, b, c); setFn(b, a, c);
            }
        }
    }
    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) {
            int d = Math.max(Math.abs(dx), Math.abs(dy)), x = cx + dx, y = cy + dy;
            if (x >= 0 && x < size && y >= 0 && y < size) setFn(x, y, d != 2 && d != 4);
        }
    }
    private void align(int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) setFn(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
    }
    private int[] alignPositions() {
        if (version == 1) return new int[0];
        int n = version / 7 + 2;
        int step = (version * 8 + n * 3 + 5) / (n * 4 - 4) * 2;
        int[] r = new int[n];
        r[0] = 6;
        for (int i = n - 1, pos = size - 7; i >= 1; i--, pos -= step) r[i] = pos;
        return r;
    }
    private void drawFormatBits(int mask) {
        int data = FORMAT_BITS[ecl] << 3 | mask, rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = (data << 10 | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) setFn(8, i, bit(bits, i));
        setFn(8, 7, bit(bits, 6)); setFn(8, 8, bit(bits, 7)); setFn(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) setFn(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) setFn(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) setFn(8, size - 15 + i, bit(bits, i));
        setFn(8, size - 8, true);
    }
    private static boolean bit(int x, int i) { return ((x >>> i) & 1) != 0; }

    private static int rawModules(int ver) {
        int r = (16 * ver + 128) * ver + 64;
        if (ver >= 2) { int n = ver / 7 + 2; r -= (25 * n - 10) * n - 55; if (ver >= 7) r -= 36; }
        return r;
    }
    private static int numDataCodewords(int ver, int ecl) { return rawModules(ver) / 8 - ECC_PER_BLOCK[ecl][ver] * NUM_BLOCKS[ecl][ver]; }

    private byte[] addEccAndInterleave(byte[] data) {
        int nb = NUM_BLOCKS[ecl][version], eccLen = ECC_PER_BLOCK[ecl][version], raw = rawModules(version) / 8;
        int shortBlocks = nb - raw % nb, shortLen = raw / nb;
        byte[][] blocks = new byte[nb][];
        byte[] div = rsDivisor(eccLen);
        for (int i = 0, k = 0; i < nb; i++) {
            byte[] dat = java.util.Arrays.copyOfRange(data, k, k + shortLen - eccLen + (i < shortBlocks ? 0 : 1));
            k += dat.length;
            byte[] ecc = rsRemainder(dat, div);
            if (i < shortBlocks) dat = java.util.Arrays.copyOf(dat, dat.length + 1);
            byte[] blk = java.util.Arrays.copyOf(dat, shortLen + 1);
            System.arraycopy(ecc, 0, blk, blk.length - eccLen, eccLen);
            blocks[i] = blk;
        }
        byte[] out = new byte[raw];
        for (int i = 0, k = 0; i < blocks[0].length; i++)
            for (int j = 0; j < nb; j++)
                if (i != shortLen - eccLen || j >= shortBlocks) out[k++] = blocks[j][i];
        return out;
    }
    private static byte[] rsDivisor(int degree) {
        byte[] r = new byte[degree];
        r[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                r[j] = (byte) mul(r[j] & 0xFF, root);
                if (j + 1 < degree) r[j] ^= r[j + 1];
            }
            root = mul(root, 0x02);
        }
        return r;
    }
    private static byte[] rsRemainder(byte[] data, byte[] div) {
        byte[] r = new byte[div.length];
        for (byte b : data) {
            int f = (b ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= mul(div[i] & 0xFF, f);
        }
        return r;
    }
    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) { z = (z << 1) ^ ((z >>> 7) * 0x11D); z ^= ((y >>> i) & 1) * x; }
        return z;
    }

    private void drawCodewords(byte[] data) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) for (int j = 0; j < 2; j++) {
                int x = right - j;
                boolean up = ((right + 1) & 2) == 0;
                int y = up ? size - 1 - vert : vert;
                if (!fn[y][x] && i < data.length * 8) { dark[y][x] = bit(data[i >>> 3], 7 - (i & 7)); i++; }
            }
        }
    }
    private void applyMask(int m) {
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            boolean inv;
            switch (m) {
                case 0: inv = (x + y) % 2 == 0; break;
                case 1: inv = y % 2 == 0; break;
                case 2: inv = x % 3 == 0; break;
                case 3: inv = (x + y) % 3 == 0; break;
                case 4: inv = (x / 3 + y / 2) % 2 == 0; break;
                case 5: inv = x * y % 2 + x * y % 3 == 0; break;
                case 6: inv = (x * y % 2 + x * y % 3) % 2 == 0; break;
                default: inv = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
            }
            if (inv && !fn[y][x]) dark[y][x] ^= true;
        }
    }
    private int penalty() {
        int r = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int a = 0; a < size; a++) {
                int run = 1; boolean prev = pass == 0 ? dark[a][0] : dark[0][a];
                for (int b = 1; b < size; b++) {
                    boolean c = pass == 0 ? dark[a][b] : dark[b][a];
                    if (c == prev) { run++; if (run == 5) r += 3; else if (run > 5) r++; } else { run = 1; prev = c; }
                }
            }
        }
        for (int y = 0; y < size - 1; y++) for (int x = 0; x < size - 1; x++) {
            boolean c = dark[y][x];
            if (c == dark[y][x + 1] && c == dark[y + 1][x] && c == dark[y + 1][x + 1]) r += 3;
        }
        int total = 0;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) if (dark[y][x]) total++;
        int k = (Math.abs(total * 20 - size * size * 10) + size * size - 1) / (size * size) - 1;
        return r + Math.max(k, 0) * 10;
    }
}
