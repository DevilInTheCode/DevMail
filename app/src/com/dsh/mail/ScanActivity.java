package com.dsh.mail;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Сканер QR-кодов для обмена ключами: живая камера (Camera2 + ZXing) и
 * запасной путь «выбрать картинку из галереи».
 */
public class ScanActivity extends Activity {

    private static final int REQ_CAMERA = 41;
    private static final int REQ_GALLERY = 42;

    private TextureView preview;
    private TextView hint;

    private HandlerThread bgThread;
    private Handler bg;
    private CameraManager cameraManager;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private Size frameSize;
    private boolean surfaceReady;
    private boolean decoding;
    private boolean delivered;

    @Override
    protected void onCreate(Bundle b) {
        setTheme(Themes.style(this));
        super.onCreate(b);
        setContentView(R.layout.activity_scan);
        L.localize(findViewById(android.R.id.content));

        preview = (TextureView) findViewById(R.id.preview);
        hint = (TextView) findViewById(R.id.scanHint);
        hint.setText(L.t("Наведите камеру на QR-код из DevMail"));
        ((TextView) findViewById(R.id.btnGallery)).setText(L.t("Из галереи"));
        ((TextView) findViewById(R.id.btnScanCancel)).setText(L.t("Отмена"));

        findViewById(R.id.btnScanCancel).setOnClickListener(v -> finish());
        findViewById(R.id.btnGallery).setOnClickListener(v -> pickFromGallery());

        bgThread = new HandlerThread("scan");
        bgThread.start();
        bg = new Handler(bgThread.getLooper());

        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                surfaceReady = true;
                openCamera();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                surfaceReady = false;
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture st) {
            }
        });

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_CAMERA) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
                openCamera();
            } else {
                hint.setText(L.t("Нет доступа к камере — можно выбрать картинку из галереи"));
            }
        }
    }

    @Override
    protected void onPause() {
        closeCamera();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        closeCamera();
        if (bgThread != null) {
            try {
                bgThread.quitSafely();
            } catch (Throwable ignored) {
            }
            bgThread = null;
        }
        super.onDestroy();
    }

    private void openCamera() {
        if (!surfaceReady || camera != null || delivered) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            cameraManager = (CameraManager) getSystemService(CAMERA_SERVICE);
            if (cameraManager == null) return;
            String chosen = null;
            String back = null;
            for (String id : cameraManager.getCameraIdList()) {
                CameraCharacteristics ch = cameraManager.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    back = id;
                    break;
                }
                if (chosen == null) chosen = id;
            }
            if (back != null) chosen = back;
            if (chosen == null) {
                toast(L.t("Камера не найдена"));
                return;
            }
            CameraCharacteristics ch = cameraManager.getCameraCharacteristics(chosen);
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map == null ? null : map.getOutputSizes(ImageFormat.YUV_420_888);
            frameSize = pickSize(sizes);
            if (frameSize == null) {
                toast(L.t("Камера не поддерживает нужный режим"));
                return;
            }
            reader = ImageReader.newInstance(frameSize.getWidth(), frameSize.getHeight(),
                    ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(r -> onFrame(r), bg);
            cameraManager.openCamera(chosen, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice d) {
                    camera = d;
                    startSession();
                }

                @Override
                public void onDisconnected(CameraDevice d) {
                    try {
                        d.close();
                    } catch (Throwable ignored) {
                    }
                    camera = null;
                }

                @Override
                public void onError(CameraDevice d, int code) {
                    try {
                        d.close();
                    } catch (Throwable ignored) {
                    }
                    camera = null;
                    toast(L.t("Камера недоступна"));
                }
            }, bg);
        } catch (Throwable t) {
            toast(L.t("Камера недоступна"));
        }
    }

    private Size pickSize(Size[] sizes) {
        if (sizes == null || sizes.length == 0) return null;
        Size best = null;
        for (Size s : sizes) {
            int w = s.getWidth();
            int h = s.getHeight();
            if (w > 1920 || h > 1920) continue;
            if (best == null) {
                best = s;
                continue;
            }
            long area = (long) w * h;
            long bestArea = (long) best.getWidth() * best.getHeight();
            if (area > bestArea && area <= 1280L * 1280L) best = s;
            else if (bestArea > 1280L * 1280L && area < bestArea) best = s;
        }
        return best == null ? sizes[0] : best;
    }

    private void startSession() {
        if (camera == null) return;
        SurfaceTexture st = preview.getSurfaceTexture();
        if (st == null) return;
        try {
            st.setDefaultBufferSize(frameSize.getWidth(), frameSize.getHeight());
            final Surface surface = new Surface(st);
            final CaptureRequest.Builder req =
                    camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            req.addTarget(surface);
            req.addTarget(reader.getSurface());
            camera.createCaptureSession(Arrays.asList(surface, reader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession s) {
                            if (camera == null) return;
                            session = s;
                            try {
                                s.setRepeatingRequest(req.build(), null, bg);
                            } catch (Throwable ignored) {
                            }
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession s) {
                            toast(L.t("Не удалось включить камеру"));
                        }
                    }, bg);
        } catch (Throwable t) {
            toast(L.t("Не удалось включить камеру"));
        }
    }

    private void closeCamera() {
        try {
            if (session != null) session.close();
        } catch (Throwable ignored) {
        }
        session = null;
        try {
            if (camera != null) camera.close();
        } catch (Throwable ignored) {
        }
        camera = null;
        try {
            if (reader != null) reader.close();
        } catch (Throwable ignored) {
        }
        reader = null;
    }

    private Map<DecodeHintType, Object> hints() {
        Map<DecodeHintType, Object> h = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
        h.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        h.put(DecodeHintType.CHARACTER_SET, "UTF-8");
        h.put(DecodeHintType.POSSIBLE_FORMATS, Arrays.asList(BarcodeFormat.QR_CODE));
        return h;
    }

    private void onFrame(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
        } catch (Throwable t) {
            return;
        }
        if (img == null) return;
        if (decoding || delivered) {
            try {
                img.close();
            } catch (Throwable ignored) {
            }
            return;
        }
        decoding = true;
        try {
            Image.Plane plane = img.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            int rowStride = plane.getRowStride();
            int w = img.getWidth();
            int h = img.getHeight();
            if (rowStride <= 0 || w <= 0 || h <= 0) return;
            byte[] data = new byte[w * h];
            byte[] row = new byte[rowStride];
            for (int y = 0; y < h; y++) {
                int n = Math.min(rowStride, buf.remaining());
                if (n <= 0) break;
                buf.get(row, 0, n);
                System.arraycopy(row, 0, data, y * w, Math.min(w, n));
            }
            decode(data, w, h);
        } catch (Throwable ignored) {
        } finally {
            decoding = false;
            try {
                img.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private void decode(byte[] data, int w, int h) {
        try {
            PlanarYUVLuminanceSource src =
                    new PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false);
            Result res = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src)), hints());
            if (res != null) deliver(res.getText());
        } catch (Throwable ignored) {
        }
    }

    private void deliver(final String text) {
        if (text == null || delivered) return;
        delivered = true;
        runOnUiThread(() -> {
            Intent out = new Intent();
            out.putExtra("uri", text);
            setResult(RESULT_OK, out);
            finish();
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_GALLERY || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        toast(L.t("Распознаю код…"));
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeStream(in, null, o);
                if (in != null) in.close();
                int sample = 1;
                while (o.outWidth / (sample * 2) >= 900 && o.outHeight / (sample * 2) >= 900) sample *= 2;
                BitmapFactory.Options o2 = new BitmapFactory.Options();
                o2.inSampleSize = sample;
                InputStream in2 = getContentResolver().openInputStream(uri);
                bmp = BitmapFactory.decodeStream(in2, null, o2);
                if (in2 != null) in2.close();
            } catch (Throwable ignored) {
            }
            if (bmp == null) {
                runOnUiThread(() -> toast(L.t("Не удалось открыть картинку")));
                return;
            }
            final Bitmap image = bmp;
            String found = null;
            try {
                int w = image.getWidth();
                int h = image.getHeight();
                int[] px = new int[w * h];
                image.getPixels(px, 0, w, 0, 0, w, h);
                Result res2 = new QRCodeReader().decode(
                        new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w, h, px))), hints());
                if (res2 != null) found = res2.getText();
            } catch (Throwable ignored) {
            }
            final String text = found;
            runOnUiThread(() -> {
                if (text == null) {
                    toast(L.t("Не удалось распознать код"));
                } else {
                    deliver(text);
                }
            });
        }).start();
    }

    private void pickFromGallery() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_GALLERY);
        } catch (Throwable t) {
            toast(L.t("Нет приложения для выбора картинки"));
        }
    }

    private void toast(final String text) {
        runOnUiThread(() -> Toast.makeText(this, text, Toast.LENGTH_SHORT).show());
    }
}
