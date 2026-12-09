package de.spotifysync.audio;

/** Einfache In-Place-Radix-2-FFT mit vorberechneten Tabellen (keine Allokation pro Aufruf). */
public final class FFT {
    private final int n;
    private final float[] cos;
    private final float[] sin;
    private final int[] rev;

    public FFT(int n) {
        if (Integer.bitCount(n) != 1) throw new IllegalArgumentException("n muss eine Zweierpotenz sein");
        this.n = n;
        cos = new float[n / 2];
        sin = new float[n / 2];
        for (int i = 0; i < n / 2; i++) {
            cos[i] = (float) Math.cos(-2 * Math.PI * i / n);
            sin[i] = (float) Math.sin(-2 * Math.PI * i / n);
        }
        rev = new int[n];
        int bits = Integer.numberOfTrailingZeros(n);
        for (int i = 0; i < n; i++) rev[i] = Integer.reverse(i) >>> (32 - bits);
    }

    public void transform(float[] re, float[] im) {
        for (int i = 0; i < n; i++) {
            int j = rev[i];
            if (j > i) {
                float t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int size = 2; size <= n; size <<= 1) {
            int half = size >> 1;
            int step = n / size;
            for (int start = 0; start < n; start += size) {
                for (int k = 0, idx = 0; k < half; k++, idx += step) {
                    int a = start + k;
                    int b = a + half;
                    float tr = re[b] * cos[idx] - im[b] * sin[idx];
                    float ti = re[b] * sin[idx] + im[b] * cos[idx];
                    re[b] = re[a] - tr;
                    im[b] = im[a] - ti;
                    re[a] += tr;
                    im[a] += ti;
                }
            }
        }
    }
}
