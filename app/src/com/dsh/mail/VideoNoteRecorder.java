package com.dsh.mail;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.media.CamcorderProfile;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * Запись короткого видеокружка через камеру и MediaRecorder.
 * Пишем в 480p с нормальным битрейтом: круг остаётся лёгким, но чётким.
 */
public class VideoNoteRecorder implements SurfaceHolder.Callback {

    public interface Listener {
        void onStarted();

        void onFinished(File file);

        void onError(String message);
    }

    private static final int MAX_MS = 15000;

    public static final int QUALITY_LOW = 0;
    public static final int QUALITY_MEDIUM = 1;
    public static final int QUALITY_HIGH = 2;

    private final Activity activity;
    private final boolean frontCamera;
    private final int quality;
    private final Listener listener;
    private final File output;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private Dialog dialog;
    private SurfaceView preview;
    private TextView timer;
    private Camera camera;
    private MediaRecorder recorder;
    private int cameraId = -1;
    private int orientationHint = 90;
    private boolean started;
    private boolean finished;
    private boolean stopRequested;
    private boolean cancelled;
    private long startAt;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!started || finished) return;
            long ms = System.currentTimeMillis() - startAt;
            int sec = (int) (ms / 1000);
            if (timer != null) {
                timer.setText(String.format(Locale.US, "%d:%02d", sec / 60, sec % 60));
            }
            if (ms >= MAX_MS) {
                stop();
            } else {
                ui.postDelayed(this, 200);
            }
        }
    };
    private final Runnable timeout = new Runnable() {
        @Override
        public void run() {
            if (!started && !finished && !cancelled) {
                fail(L.t("Камера не запустилась"));
            }
        }
    };

    public VideoNoteRecorder(Activity a, boolean frontCamera, Listener l) {
        this(a, frontCamera, QUALITY_HIGH, l);
    }

    public VideoNoteRecorder(Activity a, boolean frontCamera, int quality, Listener l) {
        activity = a;
        this.frontCamera = frontCamera;
        this.quality = quality >= QUALITY_LOW && quality <= QUALITY_HIGH
                ? quality : QUALITY_HIGH;
        listener = l;
        File dir = new File(a.getCacheDir(), "send");
        if (!dir.exists()) dir.mkdirs();
        output = new File(dir, "circle_" + System.currentTimeMillis() + ".mp4");
    }

    public void start() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21C1C1E);
        bg.setCornerRadius(dp(20));
        box.setBackground(bg);

        TextView title = new TextView(activity);
        title.setText(L.t("Видеокружок"));
        title.setTextSize(14);
        title.setTextColor(0xFFFFFFFF);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(8));
        box.addView(title);

        FrameLayout holder = new FrameLayout(activity);
        int side = Math.min(dp(230),
                (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.62f));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(side, side);
        holder.setLayoutParams(hlp);
        preview = new SurfaceView(activity);
        preview.getHolder().addCallback(this);
        preview.getHolder().setFormat(PixelFormat.OPAQUE);
        holder.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View guide = new View(activity);
        GradientDrawable gb = new GradientDrawable();
        gb.setShape(GradientDrawable.OVAL);
        gb.setColor(Color.TRANSPARENT);
        gb.setStroke(dp(2), 0xCCFFFFFF);
        guide.setBackground(gb);
        holder.addView(guide, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.addView(holder);

        timer = new TextView(activity);
        timer.setText("0:00");
        timer.setTextSize(24);
        timer.setTextColor(0xFFFFFFFF);
        timer.setGravity(Gravity.CENTER);
        timer.setPadding(0, dp(7), 0, dp(2));
        box.addView(timer);

        TextView hint = new TextView(activity);
        hint.setText(L.t("Отпустите кнопку — кружок прикрепится"));
        hint.setTextSize(12);
        hint.setTextColor(0xCCFFFFFF);
        hint.setGravity(Gravity.CENTER);
        box.addView(hint);

        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.55f;
            w.setAttributes(lp);
            w.setGravity(Gravity.CENTER);
        }
        try {
            dialog.show();
            ui.postDelayed(timeout, 5000);
        } catch (Throwable e) {
            fail(L.t("Камера не запустилась"));
        }
    }

    /** Остановить и отдать файл. Вызывается при отпускании кнопки. */
    public void stop() {
        if (cancelled || finished) return;
        if (!started) {
            stopRequested = true;
            return;
        }
        stopInternal(false);
    }

    /** Отменить запись и удалить файл (например, при уходе с экрана). */
    public void cancel() {
        if (finished) return;
        cancelled = true;
        ui.removeCallbacks(tick);
        ui.removeCallbacks(timeout);
        if (started) {
            stopInternal(true);
        } else {
            finished = true;
            cleanup();
            dismiss();
        }
    }

    private void startRecorder(SurfaceHolder holder) {
        if (started || finished || cancelled) return;
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            int wanted = -1;
            int fallback = -1;
            int any = -1;
            int wantFacing = frontCamera
                    ? Camera.CameraInfo.CAMERA_FACING_FRONT
                    : Camera.CameraInfo.CAMERA_FACING_BACK;
            int otherFacing = frontCamera
                    ? Camera.CameraInfo.CAMERA_FACING_BACK
                    : Camera.CameraInfo.CAMERA_FACING_FRONT;
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (any < 0) any = i;
                if (info.facing == wantFacing) {
                    wanted = i;
                    break;
                }
                if (fallback < 0 && info.facing == otherFacing) fallback = i;
            }
            if (wanted < 0) wanted = fallback >= 0 ? fallback : any;
            if (wanted < 0) throw new Exception(L.t("Камера не найдена"));
            cameraId = wanted;
            Camera.getCameraInfo(cameraId, info);
            orientationHint = info.orientation;
            camera = Camera.open(cameraId);

            Camera.Parameters p = camera.getParameters();
            List<Camera.Size> sizes = p.getSupportedPreviewSizes();
            Camera.Size best = null;
            long bestDiff = Long.MAX_VALUE;
            for (Camera.Size sz : sizes) {
                long diff = Math.abs((long) sz.width * 3 - (long) sz.height * 4);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = sz;
                }
            }
            if (best != null) p.setPreviewSize(best.width, best.height);
            // Непрерывный автофокус для видео: без него кружок остаётся мутным,
            // особенно у задней камеры. Если режим не поддерживается — обычный AUTO.
            String focusMode = chooseFocusMode(p);
            if (focusMode != null) p.setFocusMode(focusMode);
            try {
                p.setRecordingHint(true);
            } catch (Throwable ignored) {
            }
            camera.setParameters(p);
            setDisplayOrientation(camera, cameraId);
            camera.setPreviewDisplay(holder);
            camera.startPreview();
            if (focusMode != null
                    && !Camera.Parameters.FOCUS_MODE_FIXED.equals(focusMode)
                    && !Camera.Parameters.FOCUS_MODE_INFINITY.equals(focusMode)) {
                try {
                    camera.autoFocus(null);
                } catch (Throwable ignored) {
                }
            }

            recorder = new MediaRecorder();
            camera.unlock();
            recorder.setCamera(camera);
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setVideoSource(MediaRecorder.VideoSource.CAMERA);
            CamcorderProfile profile = chooseProfile(cameraId);
            recorder.setProfile(profile);
            // Настройка качества: низкое — как в первых версиях, среднее — заметно
            // легче текущего высокого, высокое — максимум деталей.
            int maxBitrate;
            if (quality == QUALITY_LOW) maxBitrate = 450000;
            else if (quality == QUALITY_MEDIUM) maxBitrate = 1200000;
            else maxBitrate = 2500000;
            int bitrate = profile.videoBitRate > 0 ? profile.videoBitRate : maxBitrate;
            if (quality == QUALITY_HIGH) bitrate = Math.max(bitrate, 1800000);
            bitrate = Math.min(bitrate, maxBitrate);
            recorder.setVideoEncodingBitRate(Math.max(1, bitrate));
            int fps = profile.videoFrameRate > 0
                    ? Math.min(30, Math.max(15, profile.videoFrameRate)) : 30;
            recorder.setVideoFrameRate(fps);
            recorder.setOrientationHint(orientationHint);
            recorder.setOutputFile(output.getAbsolutePath());
            recorder.setPreviewDisplay(holder.getSurface());
            recorder.prepare();
            recorder.start();

            started = true;
            startAt = System.currentTimeMillis();
            if (listener != null) listener.onStarted();
            ui.removeCallbacks(timeout);
            ui.post(tick);
            if (stopRequested) stopInternal(false);
        } catch (Throwable e) {
            fail(L.t("Не удалось записать видео: ") + e.getMessage());
        }
    }

    private CamcorderProfile chooseProfile(int id) {
        int[] order;
        if (quality == QUALITY_LOW) {
            order = new int[]{CamcorderProfile.QUALITY_LOW};
        } else if (quality == QUALITY_MEDIUM) {
            order = new int[]{CamcorderProfile.QUALITY_480P,
                    CamcorderProfile.QUALITY_CIF, CamcorderProfile.QUALITY_LOW};
        } else {
            order = new int[]{CamcorderProfile.QUALITY_480P,
                    CamcorderProfile.QUALITY_720P, CamcorderProfile.QUALITY_HIGH,
                    CamcorderProfile.QUALITY_LOW};
        }
        for (int q : order) {
            if (CamcorderProfile.hasProfile(id, q)) {
                return CamcorderProfile.get(id, q);
            }
        }
        return CamcorderProfile.get(id, CamcorderProfile.QUALITY_LOW);
    }

    /** Непрерывный видео-автофокус, иначе обычный AUTO. */
    private String chooseFocusMode(Camera.Parameters p) {
        List<String> modes = p.getSupportedFocusModes();
        if (modes == null || modes.isEmpty()) return null;
        if (modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)) {
            return Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO;
        }
        if (modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
            return Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE;
        }
        if (modes.contains(Camera.Parameters.FOCUS_MODE_AUTO)) {
            return Camera.Parameters.FOCUS_MODE_AUTO;
        }
        return null;
    }

    private void setDisplayOrientation(Camera cam, int id) {
        Camera.CameraInfo info = new Camera.CameraInfo();
        Camera.getCameraInfo(id, info);
        int rotation = activity.getWindowManager().getDefaultDisplay().getRotation();
        int degrees = 0;
        if (rotation == Surface.ROTATION_90) degrees = 90;
        else if (rotation == Surface.ROTATION_180) degrees = 180;
        else if (rotation == Surface.ROTATION_270) degrees = 270;
        int result;
        if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            result = (info.orientation + degrees) % 360;
            result = (360 - result) % 360;
        } else {
            result = (info.orientation - degrees + 360) % 360;
        }
        try {
            cam.setDisplayOrientation(result);
        } catch (Throwable ignored) {
        }
    }

    private void stopInternal(boolean drop) {
        if (finished) return;
        finished = true;
        ui.removeCallbacks(tick);
        ui.removeCallbacks(timeout);
        boolean ok = false;
        if (recorder != null) {
            try {
                recorder.stop();
                ok = output.length() > 512;
            } catch (Throwable ignored) {
                ok = false;
            }
        }
        cleanup();
        dismiss();
        if (drop || !ok) {
            output.delete();
            if (!drop && listener != null) {
                listener.onError(L.t("Запись слишком короткая"));
            }
            return;
        }
        if (listener != null) listener.onFinished(output);
    }

    private void cleanup() {
        if (recorder != null) {
            try {
                recorder.reset();
            } catch (Throwable ignored) {
            }
            try {
                recorder.release();
            } catch (Throwable ignored) {
            }
            recorder = null;
        }
        if (camera != null) {
            try {
                camera.stopPreview();
            } catch (Throwable ignored) {
            }
            try {
                camera.lock();
            } catch (Throwable ignored) {
            }
            try {
                camera.release();
            } catch (Throwable ignored) {
            }
            camera = null;
        }
    }

    private void fail(String message) {
        if (finished) return;
        finished = true;
        cancelled = true;
        ui.removeCallbacks(tick);
        ui.removeCallbacks(timeout);
        cleanup();
        dismiss();
        output.delete();
        if (listener != null) listener.onError(message);
    }

    private void dismiss() {
        if (dialog != null) {
            try {
                dialog.dismiss();
            } catch (Throwable ignored) {
            }
            dialog = null;
        }
        preview = null;
        timer = null;
    }

    private int dp(float v) {
        return (int) (v * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        startRecorder(holder);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (!finished && !cancelled) {
            // Surface пропал (окно закрыли) — запись продолжать нельзя.
            if (started) stopInternal(false);
            else fail(L.t("Камера не запустилась"));
        }
    }
}
