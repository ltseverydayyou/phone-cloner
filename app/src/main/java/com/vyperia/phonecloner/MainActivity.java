package com.vyperia.phonecloner;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import android.widget.FrameLayout;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import org.json.*;
import rikka.shizuku.Shizuku;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Callable;

public final class MainActivity extends Activity {
    private WebView web;
    private AppState state;
    private Runnable afterGrant;
    private File export;
    private final Shizuku.OnBinderReceivedListener binder = () -> runOnUiThread(this::maybeBind);
    private final Shizuku.OnRequestPermissionResultListener shizukuGrant = (code, result) -> runOnUiThread(() -> {
        if (result == PackageManager.PERMISSION_GRANTED) maybeBind();
        else state.note("Shizuku access was not allowed");
    });

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        state = AppState.get(this);
        web = new WebView(this); web.setBackgroundColor(Color.rgb(10,10,10));
        web.getSettings().setJavaScriptEnabled(true); web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false); web.getSettings().setAllowContentAccess(false);
        web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "Phone");
        FrameLayout frame = new FrameLayout(this);
        frame.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);
        frame.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            }
            return insets;
        });
        frame.requestApplyInsets();
        try (InputStream in = getAssets().open("index.html")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            web.loadDataWithBaseURL("https://phone-cloner.local/", out.toString(StandardCharsets.UTF_8.name()), "text/html", "UTF-8", null);
        } catch (Exception e) { state.fail(e); }
        Shizuku.addBinderReceivedListenerSticky(binder);
        Shizuku.addRequestPermissionResultListener(shizukuGrant);
        shared(getIntent());
    }
    @Override protected void onResume() {
        super.onResume(); maybeBind();
        if (state != null && state.active && state.receiving && (Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)) TransferService.bluetooth(this);
    }
    private void maybeBind() {
        if (getSharedPreferences("prefs", 0).getBoolean("shizuku", false) && Privilege.granted()) Privilege.bind(getApplicationContext());
    }
    private final class Bridge {
        @JavascriptInterface public String state() {
            try { return state.snapshot().toString(); }
            catch (Exception e) { return "{}"; }
        }
        @JavascriptInterface public void act(String action, String data) {
            runOnUiThread(() -> {
                try { dispatch(action, new JSONObject(data == null ? "{}" : data)); }
                catch (Exception e) { state.fail(e); }
            });
        }
    }
    private void reply(String action, Object value) {
        if (isDestroyed() || web == null) return;
        web.evaluateJavascript("window.Cloner&&Cloner.result(" + JSONObject.quote(action) + "," + String.valueOf(value) + ")", null);
    }
    private void background(String title, Callable<Object> job) {
        if (state.busy) { Toast.makeText(this, "Wait for the current task to finish", Toast.LENGTH_SHORT).show(); return; }
        state.busy = true; state.error = "";
        state.detail = switch (title) {
            case "apps" -> "Loading installed apps";
            case "received" -> "Loading received files";
            case "qr" -> "Preparing pairing code";
            case "install" -> "Preparing app install";
            case "save" -> "Saving file";
            case "restore" -> "Restoring external app file";
            default -> "Preparing your selection";
        };
        state.work.submit(() -> {
            try {
                Object result = job.call();
                runOnUiThread(() -> reply(title, result));
            } catch (Exception e) { state.fail(e); }
            finally { state.busy = false; if (!state.active) state.detail = ""; }
        });
    }
    private boolean idle() {
        if (state.active || state.busy) { state.error = "Stop the current transfer or wait for the current task first"; return false; }
        return true;
    }
    private void ask(String[] permissions, Runnable next) {
        ArrayList<String> missing = new ArrayList<>();
        for (String permission : permissions) if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) missing.add(permission);
        if (missing.isEmpty()) next.run();
        else { afterGrant = next; requestPermissions(missing.toArray(new String[0]), 41); }
    }
    private String[] bluetoothPermissions() {
        return Build.VERSION.SDK_INT >= 31 ? new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE} : new String[0];
    }
    private boolean storage() {
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            state.error = "Enable All files access in Settings to select all shared storage. You can pick individual files and folders without it.";
            return false;
        }
        return Build.VERSION.SDK_INT >= 30 || checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }
    private void dispatch(String action, JSONObject args) throws Exception {
        switch (action) {
            case "files":
                if (!idle()) return;
                Intent files = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(files, 10); break;
            case "folder":
                if (!idle()) return;
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), 11); break;
            case "all":
                if (!idle()) return;
                if (!storage()) { if (Build.VERSION.SDK_INT < 30) ask(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, () -> { try { dispatch("all", new JSONObject()); } catch (Exception e) { state.fail(e); } }); return; }
                new AlertDialog.Builder(this).setTitle("Add all accessible storage?")
                    .setMessage("Adds shared photos, videos, downloads, documents and other readable files. Apps and contacts can be added separately. Unreadable folders are counted and skipped.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Add storage", (d,w) -> background("selection", () -> {
                        Content content = new Content(this); content.allStorage(Privilege.get() != null); content.finish(); return "true";
                    })).show(); break;
            case "contacts":
                if (!idle()) return;
                ask(new String[]{Manifest.permission.READ_CONTACTS}, () -> background("selection", () -> { Content content = new Content(this); content.contacts(); content.finish(); return "true"; })); break;
            case "apps":
                background("apps", () -> Content.apps(this)); break;
            case "addApps":
                if (!idle()) return;
                JSONArray ids = args.getJSONArray("ids"); boolean data = args.optBoolean("data");
                if (data && Privilege.get() == null) throw new IOException("Connect Shizuku before adding external app folders");
                background("selection", () -> {
                    Content content = new Content(this); int failed = 0;
                    for (int i = 0; i < ids.length(); i++) {
                        try { content.app(ids.getString(i), data); }
                        catch (Exception e) { failed++; state.note(ids.getString(i) + ": " + e.getMessage()); }
                    }
                    content.finish();
                    if (failed > 0) state.error = failed + " apps could not be prepared; see Activity in Settings";
                    return "true";
                }); break;
            case "external":
                if (!idle()) return;
                if (Privilege.get() == null) throw new IOException("Connect Shizuku in Settings first");
                background("selection", () -> {
                    Content content = new Content(this); String root = Environment.getExternalStorageDirectory().getPath();
                    content.remote(root + "/Android/data", "App data/Android/data/", 0);
                    content.remote(root + "/Android/obb", "App data/Android/obb/", 0);
                    content.finish(); return "true";
                }); break;
            case "remove": state.remove(args.getInt("index")); break;
            case "clear":
                if (!idle()) return;
                new AlertDialog.Builder(this).setTitle("Clear selection?").setMessage("Source files stay on this phone.")
                    .setNegativeButton("Keep", null).setPositiveButton("Clear", (d,w) -> background("selection", () -> { state.clear(); return "true"; })).show(); break;
            case "receive":
                if (!idle()) return;
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 45);
                TransferService.start(this, "receive", null, null); break;
            case "send":
                if (!idle()) return;
                if (state.sources().isEmpty()) throw new IOException("Choose something to send first");
                String code = args.getString("code"), device = args.optString("device");
                if (!device.isEmpty() && Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) throw new IOException("Enable Bluetooth access in Settings first");
                TransferService.start(this, "send", code, device); break;
            case "stop":
                state.status = "Stopped"; state.detail = "Verified files were kept";
                stopService(new Intent(this, TransferService.class)); break;
            case "accept":
                if (state.decision != null) {
                    HashSet<String> kinds = new HashSet<>(); JSONArray rows = args.getJSONArray("kinds");
                    for (int i = 0; i < rows.length(); i++) kinds.add(rows.getString(i));
                    state.accepted = kinds; state.decision.countDown();
                } break;
            case "decline": if (state.decision != null) { state.accepted = null; state.decision.countDown(); } break;
            case "scan": startActivityForResult(new Intent(this, ScanActivity.class), 12); break;
            case "copy":
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Phone Cloner pairing code", state.code));
                Toast.makeText(this, "Pairing code copied", Toast.LENGTH_SHORT).show(); break;
            case "qr":
                String text = state.code;
                if (!text.isEmpty()) background("qr", () -> {
                    BitMatrix matrix = new com.google.zxing.qrcode.QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 600, 600);
                    Bitmap bitmap = Bitmap.createBitmap(600,600,Bitmap.Config.ARGB_8888);
                    int[] pixels = new int[600*600]; for (int y=0;y<600;y++) for(int x=0;x<600;x++) pixels[y*600+x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;
                    bitmap.setPixels(pixels,0,600,0,0,600,600); ByteArrayOutputStream out = new ByteArrayOutputStream(); bitmap.compress(Bitmap.CompressFormat.PNG,100,out); bitmap.recycle();
                    return JSONObject.quote("data:image/png;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP));
                }); break;
            case "paired": ask(bluetoothPermissions(), this::paired); break;
            case "bluetooth": ask(bluetoothPermissions(), () -> {
                if (state.active && state.receiving) TransferService.bluetooth(this);
                openSettings(Settings.ACTION_BLUETOOTH_SETTINGS);
            }); break;
            case "discoverable":
                ask(bluetoothPermissions(), () -> {
                    try {
                        if (state.active && state.receiving) TransferService.bluetooth(this);
                        startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,120));
                    } catch (Exception e) { state.fail(e); }
                }); break;
            case "storage":
                if (Build.VERSION.SDK_INT >= 30) startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
                else ask(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, () -> state.note("Storage access allowed")); break;
            case "wifi": openSettings(Settings.ACTION_WIFI_SETTINGS); break;
            case "hotspot":
                try { startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); } catch (Exception e) { openSettings(Settings.ACTION_SETTINGS); } break;
            case "shizuku":
                boolean enabled = args.optBoolean("enabled"); getSharedPreferences("prefs",0).edit().putBoolean("shizuku",enabled).apply();
                if (!enabled) { Privilege.close(); break; }
                if (!Privilege.running()) throw new IOException("Start Shizuku, then tap Connect again");
                if (Privilege.granted()) maybeBind(); else Shizuku.requestPermission(43); break;
            case "shizukuSite": startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/"))); break;
            case "profile": startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://gitlab.com/ltseverydayyou"))); break;
            case "project": startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://gitlab.com/ltseverydayyou/phone-cloner"))); break;
            case "received": background("received", () -> TransferStore.received(this)); break;
            case "open":
                File file = TransferStore.validReceived(this,args.getString("path"));
                if (file.getName().endsWith(".apk") || file.getName().endsWith(".apks")) { install(file); break; }
                Uri uri = ShareProvider.uri(this,file);
                Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri,getContentResolver().getType(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { startActivity(view); } catch (ActivityNotFoundException e) { startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType(getContentResolver().getType(uri)).putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Open or share file")); } break;
            case "save":
                export = TransferStore.validReceived(this,args.getString("path"));
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,export.getName()),13); break;
            case "restore": restorePrompt(args.getString("path")); break;
            case "dismiss": state.error = ""; break;
            case "exit": finish(); break;
            default: throw new IOException("Unknown action");
        }
    }
    private void openSettings(String action) {
        try { startActivity(new Intent(action)); } catch (Exception e) { state.fail(e); }
    }
    private void paired() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) { state.error = "Allow Nearby devices access first"; return; }
        try {
            BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
            if (adapter == null || !adapter.isEnabled()) throw new IOException("Turn Bluetooth on in Settings first");
            List<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
            if (devices.isEmpty()) throw new IOException("Pair both phones in Android Bluetooth settings first");
            String[] names = new String[devices.size()];
            for (int i = 0; i < devices.size(); i++) names[i] = devices.get(i).getName();
            new AlertDialog.Builder(this).setTitle("Receiving phone").setItems(names, (d,which) -> {
                try { reply("device",new JSONObject().put("name",names[which]).put("address",devices.get(which).getAddress())); }
                catch (Exception e) { state.fail(e); }
            }).setNegativeButton("Cancel",null).show();
        } catch (Exception e) { state.fail(e); }
    }
    private void install(File file) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this).setTitle("Allow app installs").setMessage("Enable installation from Phone Cloner, then tap Install again.")
                .setNegativeButton("Cancel",null).setPositiveButton("Open settings",(d,w) -> startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())))).show(); return;
        }
        new AlertDialog.Builder(this).setTitle("Install this app?").setMessage(file.getName() + "\nAndroid will check its signature and ask for confirmation. Private app data is not included.")
            .setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w) -> background("install",() -> { AppInstaller.install(this,file); return "true"; })).show();
    }
    private void restorePrompt(String path) throws Exception {
        File file = TransferStore.validReceived(this,path);
        if (Privilege.get() == null) throw new IOException("Connect Shizuku before restoring external app folders");
        int index = file.getPath().indexOf("/App data/");
        if (index < 0) throw new IOException("This is not an external app folder backup");
        String relative = file.getPath().substring(index + "/App data/".length());
        File dest = new File(Environment.getExternalStorageDirectory(),relative);
        new AlertDialog.Builder(this).setTitle("Restore external app file?").setMessage("Copies " + relative + ". Existing files are kept. Close the destination app first. Android may restrict some folders.")
            .setNegativeButton("Cancel",null).setPositiveButton("Restore",(d,w) -> background("restore",() -> {
                String result = Privilege.get().restore(file.getPath(),dest.getPath());
                if (!"ok".equals(result)) throw new IOException(result);
                state.note("External app file restored"); return "true";
            })).show();
    }
    private void shared(Intent intent) {
        if (intent == null) return;
        ArrayList<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(intent.getAction())) { Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM); if (uri != null) uris.add(uri); }
        else if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) { ArrayList<Uri> many = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if (many != null) uris.addAll(many); }
        if (!uris.isEmpty() && idle()) background("selection",() -> { Content content = new Content(this); for (Uri uri : uris) content.uri(uri,"Files/"); content.finish(); return "true"; });
    }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); shared(intent); }
    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (result != RESULT_OK || data == null) return;
        try {
            if (code == 12) { reply("code",JSONObject.quote(data.getStringExtra("code"))); return; }
            if (code == 13) {
                File source = export; export = null; Uri dest = data.getData();
                if (source != null && dest != null) background("save",() -> {
                    try (InputStream in = new FileInputStream(source); OutputStream out = getContentResolver().openOutputStream(dest)) {
                        if (out == null) throw new IOException("Could not save this file"); byte[] buf = new byte[131072]; int n; while ((n=in.read(buf))!=-1) out.write(buf,0,n);
                    }
                    state.note("File saved"); return "true";
                }); return;
            }
            ArrayList<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) for(int i=0;i<data.getClipData().getItemCount();i++) uris.add(data.getClipData().getItemAt(i).getUri());
            else if (data.getData()!=null) uris.add(data.getData());
            for (Uri uri : uris) try { getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (SecurityException ignored) {}
            if (code == 10 || code == 11) background("selection",() -> {
                Content content=new Content(this); for(Uri uri:uris) { if(code==11)content.tree(uri);else content.uri(uri,"Files/"); } content.finish(); return "true";
            });
        } catch (Exception e) { state.fail(e); }
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (code != 41) return;
        Runnable next=afterGrant; afterGrant=null;
        for(int result:results)if(result!=PackageManager.PERMISSION_GRANTED){state.note("Permission not allowed; you can continue with other transfer options");return;}
        if (next!=null)next.run();
    }
    @Override public void onBackPressed() {
        if(web!=null)web.evaluateJavascript("window.Cloner&&Cloner.back()",null);
    }
    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(binder); Shizuku.removeRequestPermissionResultListener(shizukuGrant);
        afterGrant=null; export=null;
        if(web!=null){web.removeJavascriptInterface("Phone");web.stopLoading();web.destroy();web=null;}
        super.onDestroy();
    }
}
