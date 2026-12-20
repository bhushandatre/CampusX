package com.campusx.media;

import java.awt.image.BufferedImage;

/**
 * dHash ("difference hash"): a 64-bit fingerprint of what a photo looks like, not of its bytes.
 *
 *  1. Shrink the photo to a 9 x 8 grid of grey values (each cell = average brightness of that area).
 *  2. For each row, compare each cell with its right-hand neighbour: brighter -> 1, else 0. 8 x 8 = 64 bits.
 *
 * Resizing, re-compressing, small brightness changes or a phone's different camera keep most bits the same,
 * so two photos of the same object are a few bits apart (Hamming distance), while unrelated photos differ in
 * about half of the 64 bits. Cheap (no ML model, microseconds per photo) but it is not object recognition:
 * the same item photographed from another side looks different. Embeddings (e.g. CLIP) would be the upgrade.
 */
public final class PerceptualHash {

    private PerceptualHash() {
    }

    public static long dHash(BufferedImage image) {
        double[][] grid = grey(image, 9, 8);
        long hash = 0;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                hash = (hash << 1) | (grid[y][x] > grid[y][x + 1] ? 1 : 0);
            }
        }
        return hash;
    }

    public static int distance(long a, long b) {
        return Long.bitCount(a ^ b);
    }

    /** Box filter: the average luminance of every pixel in each cell, so no detail is skipped. */
    static double[][] grey(BufferedImage image, int cols, int rows) {
        int w = image.getWidth();
        int h = image.getHeight();
        double[][] sum = new double[rows][cols];
        int[][] count = new int[rows][cols];
        int[] line = new int[w];
        for (int y = 0; y < h; y++) {
            image.getRGB(0, y, w, 1, line, 0, w);
            int row = Math.min(rows - 1, y * rows / h);
            for (int x = 0; x < w; x++) {
                int col = Math.min(cols - 1, x * cols / w);
                int rgb = line[x];
                // ITU-R BT.601 luma weights
                sum[row][col] += 0.299 * ((rgb >> 16) & 0xff) + 0.587 * ((rgb >> 8) & 0xff) + 0.114 * (rgb & 0xff);
                count[row][col]++;
            }
        }
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                sum[r][c] = count[r][c] == 0 ? 0 : sum[r][c] / count[r][c];
            }
        }
        return sum;
    }
}
