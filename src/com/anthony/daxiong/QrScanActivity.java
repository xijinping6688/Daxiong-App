package com.anthony.daxiong;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Paint;
import android.hardware.Camera;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.io.InputStream;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 相机扫码导入订阅（ZXing core）。成功返回 "qr" extra。
 *  修复要点：预览帧先按传感器方向旋转正再解码（旧版横着解、识别率极低）、
 *  后台线程解码不卡预览、TRY_HARDER + 反色重试、中心框裁剪、点按对焦、
 *  相机打不开时给「去授权 / 从相册选图」兜底而不是直接退出。 */
public class QrScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    private static final int REQ_PERM = 41, REQ_ALBUM = 42;
    private Camera camera;
    private int cameraId = -1;
    private int sensorOrientation = 90;
    private volatile boolean done;
    private volatile boolean decoding;
    private boolean torchOn;
    private boolean surfaceReady;
    private SurfaceHolder holder;
    private SurfaceView surfaceView;
    private TextView statusView;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService decodePool = Executors.newSingleThreadExecutor();
    private final QRCodeReader reader = new QRCodeReader();
    private final Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
    private byte[] rotated; // 复用的旋转后 Y 平面

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        surfaceView = new SurfaceView(this);
        holder = surfaceView.getHolder();
        holder.addCallback(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(-1, -1));
        surfaceView.setOnClickListener(v -> tapFocus());

        View frame = new View(this) {
            @Override protected void onDraw(Canvas c) {
                super.onDraw(c);
                int w = getWidth(), h = getHeight();
                int box = Math.min(w, h) * 68 / 100;
                int l = (w - box) / 2, t = (h - box) / 2;
                Paint dim = new Paint();
                dim.setColor(0x66000000);
                c.drawRect(0, 0, w, t, dim);
                c.drawRect(0, t + box, w, h, dim);
                c.drawRect(0, t, l, t + box, dim);
                c.drawRect(l + box, t, w, t + box, dim);
                Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
                line.setColor(0xFF38BDF8);
                line.setStrokeWidth(6f);
                line.setStyle(Paint.Style.STROKE);
                int len = box / 6;
                c.drawLine(l, t + len, l, t, line); c.drawLine(l, t, l + len, t, line);
                c.drawLine(l + box - len, t, l + box, t, line); c.drawLine(l + box, t, l + box, t + len, line);
                c.drawLine(l, t + box - len, l, t + box, line); c.drawLine(l, t + box, l + len, t + box, line);
                c.drawLine(l + box - len, t + box, l + box, t + box, line); c.drawLine(l + box, t + box - len, l + box, t + box, line);
            }
        };
        frame.setClickable(false);
        root.addView(frame, new FrameLayout.LayoutParams(-1, -1));

        TextView hint = new TextView(this);
        hint.setText("扫码导入订阅\n把订阅二维码放进框里");
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(17);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(24, 56, 24, 20);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(-1, -2);
        hintLp.gravity = Gravity.TOP;
        root.addView(hint, hintLp);

        statusView = new TextView(this);
        statusView.setTextColor(0xFFBAE6FD);
        statusView.setTextSize(14);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(32, 8, 32, 8);
        FrameLayout.LayoutParams stLp = new FrameLayout.LayoutParams(-1, -2);
        stLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        stLp.setMargins(24, 0, 24, 170);
        root.addView(statusView, stLp);

        TextView cancel = bottomBtn("取消");
        cancel.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams cancelLp = new FrameLayout.LayoutParams(-2, -2);
        cancelLp.gravity = Gravity.BOTTOM | Gravity.START;
        cancelLp.setMargins(40, 0, 0, 72);
        root.addView(cancel, cancelLp);

        TextView album = bottomBtn("相册选图");
        album.setOnClickListener(v -> pickFromAlbum());
        FrameLayout.LayoutParams albumLp = new FrameLayout.LayoutParams(-2, -2);
        albumLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        albumLp.setMargins(0, 0, 0, 72);
        root.addView(album, albumLp);

        TextView torch = bottomBtn("手电筒");
        torch.setOnClickListener(v -> toggleTorch(torch));
        FrameLayout.LayoutParams torchLp = new FrameLayout.LayoutParams(-2, -2);
        torchLp.gravity = Gravity.BOTTOM | Gravity.END;
        torchLp.setMargins(0, 0, 40, 72);
        root.addView(torch, torchLp);

        setContentView(root);

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            statusView.setText("需要相机权限才能扫码");
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERM);
        }
    }

    private TextView bottomBtn(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        t.setPadding(40, 24, 40, 24);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0x55000000);
        bg.setCornerRadius(60f);
        bg.setStroke(2, 0x66FFFFFF);
        t.setBackground(bg);
        t.setClickable(true);
        return t;
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req != REQ_PERM) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
            statusView.setText("");
            if (surfaceReady) startCamera();
        } else {
            statusView.setText("没给相机权限，扫不了码。\n可以点「相册选图」识别，或去系统设置里打开相机权限");
            statusView.setOnClickListener(v -> {
                try {
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception ignored) {}
            });
        }
    }

    private void pickFromAlbum() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(i, REQ_ALBUM);
        } catch (Exception e) {
            Toast.makeText(this, "打不开相册", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ALBUM || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        statusView.setText("正在识别图片…");
        decodePool.execute(() -> {
            String text = decodeBitmap(uri);
            ui.post(() -> {
                if (text != null && !text.trim().isEmpty()) succeed(text.trim());
                else statusView.setText("这张图里没识别到二维码，换一张试试");
            });
        });
    }

    private String decodeBitmap(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inSampleSize = 1;
            Bitmap bmp = BitmapFactory.decodeStream(in, null, opt);
            if (bmp == null) return null;
            int max = 1600;
            if (Math.max(bmp.getWidth(), bmp.getHeight()) > max) {
                float s = (float) max / Math.max(bmp.getWidth(), bmp.getHeight());
                bmp = Bitmap.createScaledBitmap(bmp,
                        Math.max(1, (int) (bmp.getWidth() * s)),
                        Math.max(1, (int) (bmp.getHeight() * s)), true);
            }
            int w = bmp.getWidth(), h = bmp.getHeight();
            int[] px = new int[w * h];
            bmp.getPixels(px, 0, w, 0, 0, w, h);
            RGBLuminanceSource src = new RGBLuminanceSource(w, h, px);
            String t = tryDecode(src);
            if (t == null) t = tryDecode((RGBLuminanceSource) src.invert());
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    private String tryDecode(com.google.zxing.LuminanceSource src) {
        try {
            Result r = reader.decode(new BinaryBitmap(new HybridBinarizer(src)), hints);
            return r == null ? null : r.getText();
        } catch (Exception e) {
            return null;
        } finally {
            reader.reset();
        }
    }

    private void toggleTorch(TextView btn) {
        if (camera == null) { Toast.makeText(this, "相机还没打开", Toast.LENGTH_SHORT).show(); return; }
        try {
            Camera.Parameters p = camera.getParameters();
            List<String> modes = p.getSupportedFlashModes();
            if (modes == null || !modes.contains(Camera.Parameters.FLASH_MODE_TORCH)) {
                Toast.makeText(this, "这台手机不支持手电筒模式", Toast.LENGTH_SHORT).show();
                return;
            }
            torchOn = !torchOn;
            p.setFlashMode(torchOn ? Camera.Parameters.FLASH_MODE_TORCH
                    : Camera.Parameters.FLASH_MODE_OFF);
            camera.setParameters(p);
            btn.setText(torchOn ? "关手电" : "手电筒");
        } catch (Exception ignored) {}
    }

    private void tapFocus() {
        if (camera == null) return;
        try {
            String mode = camera.getParameters().getFocusMode();
            if (Camera.Parameters.FOCUS_MODE_AUTO.equals(mode)
                    || Camera.Parameters.FOCUS_MODE_MACRO.equals(mode)) {
                camera.autoFocus((ok, cam) -> {});
            }
        } catch (Exception ignored) {}
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        surfaceReady = true;
        holder = h;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            startCamera();
    }

    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int ht) {
        surfaceReady = true;
        holder = h;
        if (camera == null
                && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            startCamera();
    }

    @Override public void surfaceDestroyed(SurfaceHolder h) {
        surfaceReady = false;
        release();
    }

    @Override protected void onResume() {
        super.onResume();
        if (surfaceReady && camera == null
                && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            startCamera();
    }

    @Override protected void onPause() {
        super.onPause();
        release();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        release();
        decodePool.shutdownNow();
    }

    private synchronized void startCamera() {
        if (camera != null || done || holder == null) return;
        try {
            // 明确选后置摄像头
            int n = Camera.getNumberOfCameras();
            cameraId = -1;
            for (int i = 0; i < n; i++) {
                Camera.CameraInfo info = new Camera.CameraInfo();
                Camera.getCameraInfo(i, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) {
                    cameraId = i;
                    sensorOrientation = info.orientation;
                    break;
                }
            }
            camera = cameraId >= 0 ? Camera.open(cameraId) : Camera.open();
            if (cameraId < 0) {
                Camera.CameraInfo info = new Camera.CameraInfo();
                Camera.getCameraInfo(0, info);
                sensorOrientation = info.orientation;
            }

            Camera.Parameters p = camera.getParameters();
            try { p.setPreviewFormat(ImageFormat.NV21); } catch (Exception ignored) {}
            // 预览尺寸：优先 1280x720 一档，太小识别不清、太大解码慢
            Camera.Size best = null;
            for (Camera.Size s : p.getSupportedPreviewSizes()) {
                if (s.width < 960 || s.width > 1920) continue;
                if (best == null || Math.abs(s.width - 1280) < Math.abs(best.width - 1280)) best = s;
            }
            if (best == null && !p.getSupportedPreviewSizes().isEmpty())
                best = p.getSupportedPreviewSizes().get(0);
            if (best != null) {
                try { p.setPreviewSize(best.width, best.height); } catch (Exception ignored) {}
            }
            List<String> modes = p.getSupportedFocusModes();
            if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            else if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_AUTO))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
            try {
                camera.setParameters(p);
            } catch (Exception e) {
                // 参数被 ROM 拒绝时退回默认参数，别直接退出
                try { camera.setParameters(camera.getParameters()); } catch (Exception ignored) {}
            }

            int rotation = getWindowManager().getDefaultDisplay().getRotation();
            int degrees = rotation == Surface.ROTATION_90 ? 90
                    : rotation == Surface.ROTATION_180 ? 180
                    : rotation == Surface.ROTATION_270 ? 270 : 0;
            int display = (sensorOrientation - degrees + 360) % 360;
            camera.setDisplayOrientation(display);

            Camera.Size size = camera.getParameters().getPreviewSize();
            int bufSize = size.width * size.height * ImageFormat.getBitsPerPixel(ImageFormat.NV21) / 8;
            for (int i = 0; i < 3; i++) camera.addCallbackBuffer(new byte[bufSize]);
            camera.setPreviewDisplay(holder);
            camera.setPreviewCallbackWithBuffer(this);
            camera.startPreview();
            statusView.setText("");
        } catch (Exception e) {
            release();
            statusView.setText("相机打不开（" + e.getClass().getSimpleName()
                    + "）。\n可以点「相册选图」识别二维码，或检查相机权限");
        }
    }

    @Override public void onPreviewFrame(final byte[] data, final Camera cam) {
        if (done || data == null) return;
        if (decoding) { // 上一帧还没解完，立刻把缓冲还回去保预览流畅
            try { cam.addCallbackBuffer(data); } catch (Exception ignored) {}
            return;
        }
        final Camera.Size size;
        try {
            size = cam.getParameters().getPreviewSize();
        } catch (Exception e) {
            return;
        }
        decoding = true;
        decodePool.execute(() -> {
            try {
                String text = decodeFrame(data, size.width, size.height);
                if (text != null && !text.trim().isEmpty()) {
                    final String t = text.trim();
                    ui.post(() -> succeed(t));
                }
            } catch (Exception ignored) {
            } finally {
                decoding = false;
                if (!done && camera == cam) {
                    try { cam.addCallbackBuffer(data); } catch (Exception ignored) {}
                }
            }
        });
    }

    /** 预览帧是传感器横向的，先把 Y 平面旋转正，再解码。 */
    private String decodeFrame(byte[] data, int w, int h) {
        int rot = (sensorOrientation % 360 + 360) % 360;
        byte[] y;
        int rw, rh;
        if (rot == 90 || rot == 270) {
            if (rotated == null || rotated.length < w * h) rotated = new byte[w * h];
            for (int j = 0; j < h; j++) {
                for (int i = 0; i < w; i++) {
                    if (rot == 90) rotated[i * h + (h - 1 - j)] = data[j * w + i];
                    else rotated[(w - 1 - i) * h + j] = data[j * w + i];
                }
            }
            y = rotated; rw = h; rh = w;
        } else if (rot == 180) {
            if (rotated == null || rotated.length < w * h) rotated = new byte[w * h];
            for (int i = 0; i < w * h; i++) rotated[i] = data[w * h - 1 - i];
            y = rotated; rw = w; rh = h;
        } else {
            y = data; rw = w; rh = h;
        }
        // 先解中心框（快、抗干扰），再解全幅，最后反色重试
        int box = Math.min(rw, rh) * 72 / 100;
        int l = (rw - box) / 2, t = (rh - box) / 2;
        String text = tryDecode(new PlanarYUVLuminanceSource(y, rw, rh, l, t, box, box, false));
        if (text != null) return text;
        PlanarYUVLuminanceSource full = new PlanarYUVLuminanceSource(y, rw, rh, 0, 0, rw, rh, false);
        text = tryDecode(full);
        if (text != null) return text;
        return tryDecode(full.invert());
    }

    private void succeed(String text) {
        if (done) return;
        done = true;
        try {
            android.os.Vibrator vib = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vib != null) vib.vibrate(60);
        } catch (Exception ignored) {}
        Intent i = new Intent();
        i.putExtra("qr", text);
        setResult(RESULT_OK, i);
        finish();
    }

    private synchronized void release() {
        if (camera != null) {
            try { camera.setPreviewCallbackWithBuffer(null); } catch (Exception ignored) {}
            try { camera.stopPreview(); } catch (Exception ignored) {}
            try { camera.release(); } catch (Exception ignored) {}
            camera = null;
            torchOn = false;
        }
    }
}
