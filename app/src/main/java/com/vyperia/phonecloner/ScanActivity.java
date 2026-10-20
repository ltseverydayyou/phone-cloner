package com.vyperia.phonecloner;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@SuppressWarnings("deprecation")
public final class ScanActivity extends Activity implements SurfaceHolder.Callback {
    private Camera camera;
    private SurfaceView preview;
    private final ExecutorService scan = Executors.newSingleThreadExecutor();
    private final AtomicBoolean decoding = new AtomicBoolean();
    private volatile boolean found;
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Color.rgb(10,10,10));
        TextView title = new TextView(this); title.setText(Words.text(this, "Scan the receiving phone’s QR code")); title.setTextColor(Color.WHITE); title.setTextSize(20); title.setPadding(24,24,24,24);
        root.addView(title);
        preview = new SurfaceView(this); root.addView(preview, new LinearLayout.LayoutParams(-1,0,1));
        Button cancel = new Button(this); cancel.setText(Words.text(this, "Cancel")); cancel.setOnClickListener(v -> finish()); root.addView(cancel);
        setContentView(root); preview.getHolder().addCallback(this);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
    }
    private void start(SurfaceHolder holder) {
        if (camera != null || found || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED || !holder.getSurface().isValid()) return;
        try {
            camera = Camera.open();
            Camera.Parameters params = camera.getParameters();
            if (params.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            Camera.Size chosen = params.getPreviewSize();
            for (Camera.Size size : params.getSupportedPreviewSizes()) if (size.width >= 640 && size.width <= 1280 && size.width > chosen.width) chosen = size;
            params.setPreviewSize(chosen.width, chosen.height); camera.setParameters(params); camera.setDisplayOrientation(90);
            camera.setPreviewDisplay(holder);
            camera.setPreviewCallback((data, cam) -> {
                if (found || !decoding.compareAndSet(false, true)) return;
                Camera.Size size = cam.getParameters().getPreviewSize();
                byte[] frame = java.util.Arrays.copyOf(data, data.length);
                try { scan.submit(() -> decode(frame, size.width, size.height)); }
                catch (RejectedExecutionException e) { decoding.set(false); }
            });
            camera.startPreview();
        } catch (Exception e) { Toast.makeText(this, Words.text(this, "Camera unavailable. Paste the connection code instead."), Toast.LENGTH_LONG).show(); finish(); }
    }
    private void decode(byte[] frame, int width, int height) {
        try {
            PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(frame, width, height, 0, 0, width, height, false);
            com.google.zxing.qrcode.QRCodeReader reader = new com.google.zxing.qrcode.QRCodeReader();
            Result result = reader.decode(new BinaryBitmap(new HybridBinarizer(source)));
            if (result.getText().startsWith("vpc1://")) {
                found = true;
                runOnUiThread(() -> { setResult(RESULT_OK, new Intent().putExtra("code", result.getText())); finish(); });
            }
        } catch (Exception ignored) {}
        finally { decoding.set(false); }
    }
    private void release() { if (camera != null) { camera.setPreviewCallback(null); camera.stopPreview(); camera.release(); camera = null; } }
    @Override public void surfaceCreated(SurfaceHolder holder) { start(holder); }
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}
    @Override public void surfaceDestroyed(SurfaceHolder holder) { release(); }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) start(preview.getHolder()); else finish();
    }
    @Override public void onResume() { super.onResume(); if (preview != null) start(preview.getHolder()); }
    @Override public void onPause() { release(); super.onPause(); }
    @Override public void onDestroy() { scan.shutdownNow(); super.onDestroy(); }
}
