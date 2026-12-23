// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.ConnectivityManager;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;

import com.merrimentlabs.driveway.engine.Engine;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Small pictures of the pictures on a server, for Files' grid.
 *
 * A camera puts one inside each photo, near its start, so a photo of any size
 * costs one read of HEAD_BYTES. Only a small picture without one is fetched
 * whole, and not on a metered connection. Each is made once and kept in the
 * app's cache, with an empty file for a picture that has none to give.
 */
final class Thumbs {
  /** Room for the segment a photo's own small picture is in: the first or second, at most 64 KB. */
  private static final int HEAD_BYTES = 68 << 10;
  /** The largest picture fetched whole. */
  static final long WHOLE_BYTES = 4L << 20;
  /** The longest side of a picture made from the whole file. */
  private static final int SIDE = 512;
  private static final long CACHE_BYTES = 48L << 20;
  /** For all of one thumbnail, its wait for a slot included: Files gives a provider about 20 seconds. */
  private static final long BUDGET_MS = 15_000;
  /** The longest side a photo's own small picture can have. */
  private static final int EMBEDDED_SIDE = 2048;

  /** What Android can decode, and people keep. (No camera's raw files: nothing here reads them.) */
  private static final Set<String> TYPES = Set.of("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif",
      "image/avif", "image/gif", "image/bmp", "image/x-ms-bmp");

  /** Files asks for a screenful at once: few enough at a time to leave the connection to other reads. */
  private static final Semaphore slots = new Semaphore(4, true);
  private static final AtomicInteger made = new AtomicInteger();

  private Thumbs() {}

  /** When a thumbnail asked for now has to be there: the end open takes. */
  static long deadline() {
    return SystemClock.elapsedRealtime() + BUDGET_MS;
  }

  /** Whether Files should ask for this file's thumbnail. */
  static boolean possible(String mime, long size) {
    return TYPES.contains(mime) && size > 0 && (mime.equals("image/jpeg") || size <= WHOLE_BYTES);
  }

  /**
   * The thumbnail of path on the server, whose size and time are e's. pending
   * is the copy of a save still on its way, or null; end is from deadline.
   */
  static AssetFileDescriptor open(Context c, String serverId, String path, String mime, JSONObject e, File pending,
      CancellationSignal signal, long end) throws Exception {
    long size = e.optLong("size");
    File dir = new File(root(c), serverId);
    File kept = new File(dir, name(path, size, e.optLong("mtime")));
    if (!kept.exists()) {
      take(signal, end);
      try {
        if (!kept.exists()) make(c, serverId, path, mime, size, pending, kept, signal, end);
      } finally {
        slots.release();
      }
    } else {
      kept.setLastModified(System.currentTimeMillis()); // used: among the last to go
    }
    if (kept.length() == 0) throw new FileNotFoundException("no thumbnail");
    return new AssetFileDescriptor(ParcelFileDescriptor.open(kept, ParcelFileDescriptor.MODE_READ_ONLY), 0,
        AssetFileDescriptor.UNKNOWN_LENGTH);
  }

  /** Waits for a slot, unless the picture has scrolled away meanwhile. */
  private static void take(CancellationSignal signal, long end) throws InterruptedException, FileNotFoundException {
    while (!slots.tryAcquire(200, TimeUnit.MILLISECONDS)) {
      stop(signal);
      left(end);
    }
    if (signal != null && signal.isCanceled()) {
      slots.release();
      throw new OperationCanceledException();
    }
  }

  /** The time left until end, which must be some. */
  private static long left(long end) throws FileNotFoundException {
    long ms = end - SystemClock.elapsedRealtime();
    if (ms <= 0) throw new FileNotFoundException("no thumbnail in time");
    return ms;
  }

  private static void stop(CancellationSignal signal) {
    if (signal != null) signal.throwIfCanceled();
  }

  private static void make(Context c, String serverId, String path, String mime, long size, File pending, File kept,
      CancellationSignal signal, long end) throws Exception {
    byte[] small = null;
    if (mime.equals("image/jpeg")) small = embedded(head(serverId, path, pending, Math.min(size, HEAD_BYTES), end));
    if (small == null && size <= WHOLE_BYTES) {
      stop(signal);
      if (pending == null && c.getSystemService(ConnectivityManager.class).isActiveNetworkMetered()) {
        throw new FileNotFoundException("no thumbnail on a metered connection"); // not noted: it can be made later
      }
      small = shrink(head(serverId, path, pending, size, end));
    }
    // A save still being written may only look wrong for now.
    if (small == null && pending != null) throw new FileNotFoundException("no thumbnail yet");
    kept.getParentFile().mkdirs();
    File tmp = File.createTempFile("new", null, kept.getParentFile());
    try (FileOutputStream out = new FileOutputStream(tmp)) {
      if (small != null) out.write(small);
    }
    if (!tmp.renameTo(kept)) tmp.delete();
    if (made.incrementAndGet() % 64 == 0) trim(root(c), CACHE_BYTES);
  }

  private static byte[] head(String serverId, String path, File pending, long n, long end) throws Exception {
    if (pending == null) return Engine.head(serverId, path, n, left(end));
    try (InputStream in = new FileInputStream(pending)) {
      return in.readNBytes((int) n);
    }
  }

  /** The small picture a camera put in a photo, the right way up, or null. */
  private static byte[] embedded(byte[] head) {
    try {
      ExifInterface exif = new ExifInterface(new ByteArrayInputStream(head));
      byte[] jpeg = exif.getThumbnailBytes();
      if (jpeg == null) return null;
      // Its own word for its size decides what decoding it takes.
      BitmapFactory.Options size = new BitmapFactory.Options();
      size.inJustDecodeBounds = true;
      BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, size);
      if (size.outWidth <= 0 || Math.max(size.outWidth, size.outHeight) > EMBEDDED_SIDE) return null;
      Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
      if (b == null) return null;
      Matrix m = new Matrix();
      switch (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.setScale(-1, 1); break;
        case ExifInterface.ORIENTATION_ROTATE_180: m.setRotate(180); break;
        case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.setScale(1, -1); break;
        case ExifInterface.ORIENTATION_TRANSPOSE: m.setRotate(90); m.postScale(-1, 1); break;
        case ExifInterface.ORIENTATION_ROTATE_90: m.setRotate(90); break;
        case ExifInterface.ORIENTATION_TRANSVERSE: m.setRotate(-90); m.postScale(-1, 1); break;
        case ExifInterface.ORIENTATION_ROTATE_270: m.setRotate(-90); break;
        default: return jpeg;
      }
      return pack(Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true));
    } catch (IOException | RuntimeException | OutOfMemoryError e) {
      return null; // not the photo it says it is: the icon stands in
    }
  }

  /** The whole picture, decoded no larger than it is shown, or null. */
  private static byte[] shrink(byte[] whole) {
    try {
      return pack(ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(whole)), (d, info, src) -> {
        d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
        if (longest > SIDE) {
          float by = (float) SIDE / longest;
          d.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * by)), Math.max(1, Math.round(info.getSize().getHeight() * by)));
        }
      }));
    } catch (IOException | RuntimeException | OutOfMemoryError e) {
      return null;
    }
  }

  private static byte[] pack(Bitmap b) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    b.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, out);
    b.recycle();
    return out.toByteArray();
  }

  private static File root(Context c) {
    return new File(c.getCacheDir(), "thumbs");
  }

  /** A changed picture has another size or time, and so another name. */
  private static String name(String path, long size, long mtime) throws Exception {
    byte[] sum = MessageDigest.getInstance("SHA-256").digest((path + "\n" + size + "\n" + mtime).getBytes(StandardCharsets.UTF_8));
    return HexFormat.of().formatHex(sum, 0, 16);
  }

  /** A server was removed: what its pictures look like goes with it. */
  static void forgetServer(Context c, String serverId) {
    File dir = new File(root(c), serverId);
    File[] files = dir.listFiles();
    for (int i = 0; files != null && i < files.length; i++) files[i].delete();
    dir.delete();
  }

  /** Deletes the thumbnails used longest ago until a fifth of the room is free. */
  static synchronized void trim(File root, long room) {
    File[] dirs = root.listFiles();
    if (dirs == null) return;
    File[] all = Arrays.stream(dirs).map(File::listFiles).filter(f -> f != null).flatMap(Arrays::stream).toArray(File[]::new);
    long total = 0;
    for (File f : all) total += f.length();
    if (total <= room) return;
    long[] used = Arrays.stream(all).mapToLong(File::lastModified).toArray();
    Integer[] order = new Integer[all.length];
    for (int i = 0; i < order.length; i++) order[i] = i;
    Arrays.sort(order, Comparator.comparingLong(i -> used[i]));
    for (int i : order) {
      if (total <= room * 4 / 5) break;
      total -= all[i].length();
      all[i].delete();
    }
  }
}
