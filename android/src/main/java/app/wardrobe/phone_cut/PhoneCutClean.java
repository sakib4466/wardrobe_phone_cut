package app.wardrobe.phone_cut;

/**
 * Clean-up of an outline (bytes 0..255, row by row). It only ever sets bytes to 0.
 * A thing next to the clothing that touches it nowhere, not even faintly, and is small compared with it, is removed.
 * Big separate things stay (the second shoe of a pair). Plain Java: also run on the Mac by tests/CleanRun.java.
 */
final class PhoneCutClean {
  static final double KEEP = 0.15; // a separate piece this big (share of the largest) stays
  static final int SOLID = 128, SOFT = 20;
  static final double HOLE_DOUBT = 0.03, DROP_DOUBT = 0.25, MIN_SHARE = 0.02, MAX_SHARE = 0.92;

  private PhoneCutClean() {}

  /** True: the outline looks wrong (a big hole, much removed, far too small or large); the server should cut instead. */
  static boolean clean(byte[] g, int w, int h) {
    int f = Math.max(1, (Math.max(w, h) + 1023) / 1024); // work on cells of f x f pixels: less memory
    int cw = (w + f - 1) / f, ch = (h + f - 1) / f, n = cw * ch;
    byte[] top = new byte[n]; // the highest value in each cell
    for (int y = 0; y < h; y++) {
      int row = y / f * cw, p = y * w;
      for (int x = 0; x < w; x++) {
        int c = row + x / f, v = g[p + x] & 255;
        if (v > (top[c] & 255)) top[c] = (byte) v;
      }
    }
    int[] stack = new int[n], solid = new int[n];
    int[] solidSize = label(top, cw, ch, SOLID, 255, solid, stack, null);
    int main = 0;
    for (int s : solidSize) main = Math.max(main, s);
    if (main == 0) return true;
    int[] soft = new int[n];
    int[] softSize = label(top, cw, ch, SOFT, 255, soft, stack, null);
    boolean[] keep = new boolean[softSize.length];
    for (int i = 0; i < n; i++) if (solid[i] != 0 && solidSize[solid[i]] >= KEEP * main) keep[soft[i]] = true;
    int dropped = 0, on = 0;
    for (int i = 0; i < n; i++) {
      if (soft[i] != 0 && !keep[soft[i]]) {
        if (solid[i] != 0) dropped++;
        top[i] = 0;
      } else if ((top[i] & 255) >= SOLID) {
        on++;
      }
    }
    for (int y = 0; y < h; y++) {
      int row = y / f * cw, p = y * w;
      for (int x = 0; x < w; x++) if (top[row + x / f] == 0) g[p + x] = 0;
    }
    boolean[] edge = new boolean[n + 1];
    int[] gap = label(top, cw, ch, 0, SOLID - 1, soft, stack, edge);
    int hole = 0;
    for (int k = 1; k < gap.length; k++) if (!edge[k]) hole = Math.max(hole, gap[k]);
    double share = (double) on / n;
    return hole > HOLE_DOUBT * main || dropped > DROP_DOUBT * main || share < MIN_SHARE || share > MAX_SHARE;
  }

  /** 4-connected areas of cells with lo <= value <= hi. Fills `out` (0 = none) and returns the size of each label. */
  static int[] label(byte[] v, int w, int h, int lo, int hi, int[] out, int[] stack, boolean[] edge) {
    int n = w * h, id = 0;
    int[] size = new int[64];
    java.util.Arrays.fill(out, 0);
    for (int i = 0; i < n; i++) {
      if (out[i] != 0 || (v[i] & 255) < lo || (v[i] & 255) > hi) continue;
      id++;
      if (id == size.length) size = java.util.Arrays.copyOf(size, id * 2);
      int s = 0, count = 0;
      stack[s++] = i;
      out[i] = id;
      while (s > 0) {
        int p = stack[--s], x = p % w, y = p / w;
        count++;
        if (edge != null && (x == 0 || y == 0 || x == w - 1 || y == h - 1)) edge[id] = true;
        for (int d = 0; d < 4; d++) {
          int q;
          if (d == 0) { if (x == 0) continue; q = p - 1; }
          else if (d == 1) { if (x == w - 1) continue; q = p + 1; }
          else if (d == 2) { if (y == 0) continue; q = p - w; }
          else { if (y == h - 1) continue; q = p + w; }
          if (out[q] == 0 && (v[q] & 255) >= lo && (v[q] & 255) <= hi) { out[q] = id; stack[s++] = q; }
        }
      }
      size[id] = count;
    }
    return java.util.Arrays.copyOf(size, id + 1);
  }
}
