package uk.a17link.test;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Size;
import android.view.Gravity;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.TextureView;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import link.Wire;

/** The A17's camera, watched and pressed from the Nokia. Android only lets an app use the camera while it is on screen. */
public class Lens extends Activity {
    /** The space on the Nokia between its top line and its keys. */
    private static final int WIDE = 240, HIGH = 248;
    private static final int NOTE = 7, GAP_MS = 80, LOST_MS = 3000;
    private static final String CHANNEL = "camera";
    private static final Handler main = new Handler(Looper.getMainLooper());

    // Everything here is only touched on the main thread, except where it says otherwise.
    private static Lens open;
    private static boolean wanted, png, front;

    private TextureView view;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader still;
    private OrientationEventListener tilt;
    private int turned;         // how far the A17 is turned, clockwise, in steps of 90 degrees
    private int sensor;
    private boolean asked, busy;
    private long sentAt;
    private int opening;        // counts, so that a camera that opens late is closed again

    // ---- What the Nokia asks for ----

    static void ask(Context c, String what) {
        switch (what) {
            case "on": case "png":
                png = what.equals("png");
                wanted = true;
                if (c.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    say("Open A17 Link on the A17 and press \"Let the Nokia use this camera\".");
                } else if (open != null) {
                    open.next();
                } else {
                    start(c);
                }
                break;
            case "off":
                wanted = false;
                c.getSystemService(NotificationManager.class).cancel(NOTE);
                if (open != null) open.finish();
                break;
            case "next": if (open != null) open.next(); break;
            case "photo": if (open != null) open.photo(); break;
            case "flip": if (open != null) open.flip(); break;
            default: break;
        }
    }

    private static void start(Context c) {
        Intent i = new Intent(c, Lens.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (RuntimeException e) {
            Results.log(c, "A17 camera: " + e.getClass().getSimpleName());
        }
        // Android may quietly keep it closed. A tap always works.
        main.postDelayed(() -> {
            if (open != null || !wanted) return;
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Camera for the Nokia", NotificationManager.IMPORTANCE_HIGH));
            nm.notify(NOTE, new Notification.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("Open the camera for the Nokia").setContentText("Tap here").setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, NOTE, i, PendingIntent.FLAG_IMMUTABLE)).build());
            Results.log(c, "A17 camera: Android didn't open it by itself");
            say("Tap the A17 Link notification on your A17 to open its camera.");
        }, 3000);
    }

    private static void say(String s) {
        LinkService link = LinkService.live;
        if (link != null) link.quietly(Wire.LENS_SAYS, s);
    }

    // ---- The screen on the A17 ----

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout all = new FrameLayout(this);
        all.setBackgroundColor(0xff000000);
        view = new TextureView(this);
        int w = getResources().getDisplayMetrics().widthPixels;
        all.addView(view, new FrameLayout.LayoutParams(w, w * 4 / 3, Gravity.CENTER));
        TextView t = new TextView(this);
        t.setText("The Nokia is using this camera");
        t.setTextColor(0xffffffff);
        t.setTextSize(18);
        t.setGravity(Gravity.CENTER);
        int gap = Math.round(48 * getResources().getDisplayMetrics().density);
        t.setPadding(0, gap, 0, gap);
        all.addView(t, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        setContentView(all);
        view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
                closeCamera();
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {
                boolean lost = SystemClock.elapsedRealtime() - sentAt > LOST_MS;
                if (asked || lost) send();
            }
        });
        tilt = new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int degrees) {
                if (degrees != ORIENTATION_UNKNOWN) turned = (degrees + 45) / 90 % 4 * 90;
            }
        };
    }

    @Override protected void onStart() {
        super.onStart();
        main.removeCallbacks(gone);
        open = this;
        getSystemService(NotificationManager.class).cancel(NOTE);
        tilt.enable();
        if (view.isAvailable()) openCamera();
        if (!wanted) finish();
    }

    @Override protected void onStop() {
        super.onStop();
        tilt.disable();
        closeCamera();
        // Lighting up a locked phone can stop and start the screen once by itself.
        main.postDelayed(gone, isFinishing() ? 0 : 1500);
    }

    private final Runnable gone = () -> {
        if (open == this) {
            open = null;
            if (wanted) say("The camera was closed on your A17.");
            wanted = false;
        }
        finish();
    };

    // ---- The camera ----

    private void openCamera() {
        closeCamera();
        int mine = ++opening;
        CameraManager all = getSystemService(CameraManager.class);
        try {
            String id = null;
            for (String x : all.getCameraIdList()) {
                Integer way = all.getCameraCharacteristics(x).get(CameraCharacteristics.LENS_FACING);
                if (way != null && way == (front ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK)) {
                    id = x;
                    break;
                }
            }
            if (id == null) {
                say("The A17 has no such camera.");
                return;
            }
            CameraCharacteristics about = all.getCameraCharacteristics(id);
            StreamConfigurationMap sizes = about.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Integer way = about.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensor = way == null ? 90 : way;
            Size small = best(sizes.getOutputSizes(SurfaceTexture.class), 1280), large = best(sizes.getOutputSizes(ImageFormat.JPEG), 4200);
            view.getSurfaceTexture().setDefaultBufferSize(small.getWidth(), small.getHeight());
            still = ImageReader.newInstance(large.getWidth(), large.getHeight(), ImageFormat.JPEG, 2);
            still.setOnImageAvailableListener(r -> {
                try (Image i = r.acquireNextImage()) {
                    if (i == null) return;
                    ByteBuffer b = i.getPlanes()[0].getBuffer();
                    byte[] picture = new byte[b.remaining()];
                    b.get(picture);
                    new Thread(() -> keep(picture), "photo").start();
                }
            }, main);
            all.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    if (mine != opening) {
                        d.close();
                        return;
                    }
                    camera = d;
                    begin();
                }
                @Override public void onDisconnected(CameraDevice d) { failed(d, "Another app took the A17's camera."); }
                @Override public void onError(CameraDevice d, int code) { failed(d, "The A17's camera didn't open (" + code + ")."); }
            }, main);
        } catch (CameraAccessException | RuntimeException e) {
            Results.log(this, "A17 camera: " + e);
            say("The A17's camera didn't open.");
        }
    }

    /** The largest size with the usual shape of a photo, up to this wide. */
    static Size best(Size[] all, int widest) {
        Size best = null;
        for (Size s : all) {
            if (s.getWidth() > widest || s.getWidth() * 3 != s.getHeight() * 4) continue;
            if (best == null || s.getWidth() > best.getWidth()) best = s;
        }
        return best != null ? best : all[0];
    }

    private void failed(CameraDevice d, String why) {
        d.close();
        if (camera == d) camera = null;
        Results.log(this, "A17 camera: " + why);
        say(why);
    }

    private void begin() {
        Surface screen = new Surface(view.getSurfaceTexture());
        CameraDevice mine = camera;
        try {
            CaptureRequest.Builder r = mine.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            r.addTarget(screen);
            r.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            mine.createCaptureSession(Arrays.asList(screen, still.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (camera != mine) return;
                    session = s;
                    try {
                        s.setRepeatingRequest(r.build(), null, main);
                        asked = true;
                        busy = false;
                        say("");
                    } catch (CameraAccessException | IllegalStateException e) {
                        failed(mine, "The A17's camera stopped.");
                    }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) { failed(mine, "The A17's camera didn't start."); }
            }, main);
        } catch (CameraAccessException | RuntimeException e) {
            failed(mine, "The A17's camera didn't start.");
        }
    }

    private void closeCamera() {
        opening++;
        session = null;
        if (camera != null) camera.close();
        camera = null;
        if (still != null) still.close();
        still = null;
    }

    private void flip() {
        front = !front;
        say("Turning to the " + (front ? "front" : "back"));
        if (view.isAvailable()) openCamera();
    }

    // ---- Pictures for the Nokia ----

    /** The Nokia has shown the last one. Waiting for this keeps the pictures from piling up. */
    private void next() {
        long wait = GAP_MS - (SystemClock.elapsedRealtime() - sentAt);
        if (wait > 0) main.postDelayed(() -> asked = true, wait);
        else asked = true;
    }

    private void send() {
        LinkService link = LinkService.live;
        if (session == null || link == null) return;
        asked = false;
        sentAt = SystemClock.elapsedRealtime();
        Bitmap b = view.getBitmap(HIGH * 3 / 4, HIGH);
        if (b != null) link.frame(small(b, turned, png));
    }

    /** Turned upright, made to fit the Nokia's screen, and packed small. */
    static byte[] small(Bitmap b, int turned, boolean png) {
        if (turned != 0) {
            Matrix m = new Matrix();
            m.postRotate(turned);
            float fit = turned == 180 ? 1 : Math.min(1f * WIDE / b.getHeight(), 1f * HIGH / b.getWidth());
            m.postScale(fit, fit);
            b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 50, out);
        return out.toByteArray();
    }

    private void photo() {
        if (session == null || busy) return;
        busy = true;
        say("Taking the photo");
        try {
            CaptureRequest.Builder r = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            r.addTarget(still.getSurface());
            r.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            r.set(CaptureRequest.JPEG_ORIENTATION, (sensor + (front ? 360 - turned : turned)) % 360);
            r.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            session.capture(r.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureFailed(CameraCaptureSession s, CaptureRequest q, android.hardware.camera2.CaptureFailure f) {
                    busy = false;
                    say("The A17 didn't take the photo.");
                }
            }, main);
        } catch (CameraAccessException | RuntimeException e) {
            busy = false;
            say("The A17 didn't take the photo.");
        }
    }

    /** Not on the main thread. */
    private void keep(byte[] picture) {
        boolean kept = Photos.save(getApplicationContext(), picture, "A17", "Pictures/A17 Link");
        main.post(() -> {
            busy = false;
            Results.log(getApplicationContext(), "A17 camera: photo of " + picture.length / 1024 + " KB" + (kept ? "" : ", not saved"));
            say(kept ? "Saved on your A17" : "The A17's gallery didn't take it.");
            main.postDelayed(() -> {
                if (open == this && !busy) say("");
            }, 2500);
        });
    }
}
