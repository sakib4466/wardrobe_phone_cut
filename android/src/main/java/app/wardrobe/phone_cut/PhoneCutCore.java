package app.wardrobe.phone_cut;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.moduleinstall.ModuleInstall;
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentationResult;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Android twin of ios/Classes/PhoneCutCore.swift, with the small clean-up of PhoneCutClean: the outline of ALL subjects as an 8-bit grey PNG
 * (colour type 0, no alpha, not interlaced) at the EXIF-upright size of the given JPEG.
 * No files, no logs, the photo never leaves the phone. Call off the main thread.
 */
final class PhoneCutCore {
  static final int MIN_SIDE = 64, MAX_SIDE = 4096, MAX_PIXELS = 12_000_000;
  static final int TIMEOUT_S = 20;

  private PhoneCutCore() {}

  static Map<String, Object> fail(String code) {
    Map<String, Object> m = new HashMap<>();
    m.put("ok", false);
    m.put("code", code);
    return m;
  }

  static SubjectSegmenter segmenter() {
    return SubjectSegmentation.getClient(
        new SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build());
  }

  private static volatile boolean ready = false;

  /** True when the model is on the phone. If it is not, asks for it and answers false at once. */
  static boolean modelReady(Context c) throws Exception {
    if (ready) return true;
    if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) != ConnectionResult.SUCCESS) return false;
    SubjectSegmenter s = segmenter();
    try {
      if (Tasks.await(ModuleInstall.getClient(c).areModulesAvailable(s), 3, TimeUnit.SECONDS).areModulesAvailable()) {
        ready = true;
        return true;
      }
      ModuleInstall.getClient(c).installModules(ModuleInstallRequest.newBuilder().addApi(s).build());
      return false;
    } finally {
      s.close();
    }
  }

  static Map<String, Object> mask(Context c, byte[] jpeg) {
    try {
      if (!modelReady(c)) return fail("no_model");
    } catch (Throwable t) {
      return fail("no_model");
    }
    Bitmap bmp = null;
    try {
      BitmapFactory.Options o = new BitmapFactory.Options();
      o.inJustDecodeBounds = true;
      BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
      int rw = o.outWidth, rh = o.outHeight;
      if (rw < MIN_SIDE || rh < MIN_SIDE) return fail("decode");
      if (rw > MAX_SIDE || rh > MAX_SIDE || (long) rw * rh > MAX_PIXELS) return fail("too_large");
      o = new BitmapFactory.Options();
      o.inPreferredConfig = Bitmap.Config.ARGB_8888;
      bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
      if (bmp == null) return fail("decode");
      Matrix m = upright(jpeg);
      if (m != null) {
        Bitmap r = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, false);
        if (r != bmp) bmp.recycle();
        bmp = r;
      }
      int w = bmp.getWidth(), h = bmp.getHeight(), n = w * h;

      byte[] grey = new byte[n];
      int on = 0;
      SubjectSegmenter s = segmenter();
      try {
        SubjectSegmentationResult res = Tasks.await(s.process(InputImage.fromBitmap(bmp, 0)), TIMEOUT_S, TimeUnit.SECONDS);
        FloatBuffer f = res.getForegroundConfidenceMask();
        if (f == null) return fail("no_subject");
        f.rewind();
        if (f.remaining() != n) return fail("vision_error");
        for (int i = 0; i < n; i++) {
          float v = f.get();
          int b = v > 0f ? Math.min(255, Math.round(v * 255f)) : 0; // NaN -> 0
          grey[i] = (byte) b;
          if (b >= 128) on++;
        }
      } finally {
        s.close();
      }
      if (on == 0) return fail("no_subject");
      bmp.recycle();
      bmp = null;
      if (PhoneCutClean.clean(grey, w, h)) return fail("doubtful");
      on = 0;
      for (byte b : grey) if ((b & 255) >= 128) on++;
      byte[] png;
      try {
        png = greyPng(grey, w, h);
      } catch (Exception e) {
        return fail("encode");
      }
      Map<String, Object> a = new HashMap<>();
      a.put("ok", true);
      a.put("mask_png", png);
      a.put("width", w);
      a.put("height", h);
      a.put("instances", 1); // the combined outline of all subjects; the tool is not asked to count them
      a.put("share", Math.round((double) on / n * 10000) / 10000.0);
      return a;
    } catch (OutOfMemoryError e) {
      return fail("too_large");
    } catch (Throwable t) {
      ready = false; // ask again next time: the model may have been removed
      return fail("vision_error");
    } finally {
      if (bmp != null) bmp.recycle();
    }
  }

  /** Null = already upright. */
  static Matrix upright(byte[] jpeg) {
    int o = ExifInterface.ORIENTATION_NORMAL;
    try {
      o = new ExifInterface(new ByteArrayInputStream(jpeg)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
    } catch (Exception e) {
      // no EXIF = upright
    }
    Matrix m = new Matrix();
    switch (o) {
      case 2: m.setScale(-1, 1); return m;
      case 3: m.setRotate(180); return m;
      case 4: m.setScale(1, -1); return m;
      case 5: m.setRotate(90); m.postScale(-1, 1); return m;
      case 6: m.setRotate(90); return m;
      case 7: m.setRotate(-90); m.postScale(-1, 1); return m;
      case 8: m.setRotate(-90); return m;
      default: return null;
    }
  }

  static byte[] greyPng(byte[] g, int w, int h) throws Exception {
    ByteArrayOutputStream idat = new ByteArrayOutputStream(1 << 17);
    Deflater d = new Deflater(6);
    try (DeflaterOutputStream z = new DeflaterOutputStream(idat, d, 1 << 16)) {
      byte[] row = new byte[w + 1];
      for (int y = 0; y < h; y++) {
        int p = y * w;
        if (y == 0) {
          row[0] = 0;
          System.arraycopy(g, 0, row, 1, w);
        } else {
          row[0] = 2; // "Up" filter
          for (int x = 0; x < w; x++) row[x + 1] = (byte) (g[p + x] - g[p + x - w]);
        }
        z.write(row);
      }
    } finally {
      d.end();
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream(idat.size() + 64);
    out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10});
    ByteArrayOutputStream hd = new ByteArrayOutputStream();
    DataOutputStream q = new DataOutputStream(hd);
    q.writeInt(w);
    q.writeInt(h);
    q.write(new byte[] {8, 0, 0, 0, 0});
    chunk(out, "IHDR", hd.toByteArray());
    chunk(out, "IDAT", idat.toByteArray());
    chunk(out, "IEND", new byte[0]);
    return out.toByteArray();
  }

  static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws Exception {
    DataOutputStream q = new DataOutputStream(out);
    byte[] t = type.getBytes("US-ASCII");
    q.writeInt(data.length);
    q.write(t);
    q.write(data);
    CRC32 c = new CRC32();
    c.update(t);
    c.update(data);
    q.writeInt((int) c.getValue());
  }
}
