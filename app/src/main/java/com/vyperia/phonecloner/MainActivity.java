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
    private boolean showShared;
    private boolean tv;
    private static final int CHOOSE_SYSTEM_ACCOUNT = 54;
    private final Handler screen = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService icons = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Runnable awake = new Runnable() {
        @Override public void run() { updateAwake(); screen.postDelayed(this, 400); }
    };
    private final Shizuku.OnBinderReceivedListener binder = () -> runOnUiThread(this::maybeBind);
    private final Shizuku.OnRequestPermissionResultListener shizukuGrant = (code, result) -> runOnUiThread(() -> {
        if (result == PackageManager.PERMISSION_GRANTED) maybeBind();
        else state.note("Shizuku access was not allowed");
    });

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        state = AppState.get(this);
        tv = DeviceCompat.tv(this);
        web = new WebView(this); web.setBackgroundColor(Color.rgb(10,10,10));
        if (tv) {
            web.setFocusable(true);
            web.setFocusableInTouchMode(true);
        }
        web.getSettings().setJavaScriptEnabled(true); web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false); web.getSettings().setAllowContentAccess(false);
        web.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) { if (showShared) reply("shared", "true"); }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
        });
        web.addJavascriptInterface(new Bridge(), "Phone");
        FrameLayout frame = new FrameLayout(this);
        frame.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);
        if (tv) web.requestFocus();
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
            String html = out.toString(StandardCharsets.UTF_8.name());
            try (InputStream remote = getAssets().open("tv-input.js")) {
                ByteArrayOutputStream js = new ByteArrayOutputStream();
                while ((n = remote.read(buf)) != -1) js.write(buf, 0, n);
                html = html.replace("</body>", "<script>" + js.toString(StandardCharsets.UTF_8.name()) + "</script></body>");
            }
            web.loadDataWithBaseURL("https://phone-cloner.local/", html, "text/html", "UTF-8", null);
        } catch (Exception e) { state.fail(e); }
        Shizuku.addBinderReceivedListenerSticky(binder);
        Shizuku.addRequestPermissionResultListener(shizukuGrant);
        shared(getIntent());
    }
    @Override protected void onResume() {
        super.onResume(); maybeBind(); GoogleSupport.refresh(this);
        screen.removeCallbacks(awake); screen.post(awake);
        if (DeviceCompat.bluetooth(this) && state != null && state.active && state.receiving && (Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)) TransferService.bluetooth(this);
    }
    @Override protected void onPause() {
        screen.removeCallbacks(awake);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        super.onPause();
    }
    void updateAwake() {
        boolean wanted = state != null && state.active && getSharedPreferences("prefs", 0).getBoolean("keepAwake", false);
        boolean current = (getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
        if (wanted && !current) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else if (!wanted && current) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private String text(String value, Object... args) { return Words.text(this, value, args); }
    private void maybeBind() {
        if (getSharedPreferences("prefs", 0).getBoolean("shizuku", false) && Privilege.granted()) Privilege.bind(getApplicationContext());
    }
    private final class Bridge {
        @JavascriptInterface public String deviceCapabilities() {
            try { return DeviceCompat.snapshot(MainActivity.this).toString(); }
            catch (Exception e) { return "{}"; }
        }
        @JavascriptInterface public String words() { return Words.catalog(MainActivity.this).toString(); }
        @JavascriptInterface public String state() {
            try { return state.snapshot().toString(); }
            catch (Exception e) { return "{}"; }
        }
        @JavascriptInterface public void act(String action, String data) {
            runOnUiThread(() -> {
                try { if ("send".equals(action)) state.error = ""; dispatch(action, new JSONObject(data == null ? "{}" : data)); }
                catch (Exception e) { state.fail(e); }
                finally { if ("send".equals(action)) try { reply("sendRequest", state.snapshot()); } catch (Exception ignored) {} }
            });
        }
    }
    private void reply(String action, Object value) {
        if (isDestroyed() || web == null) return;
        web.evaluateJavascript("window.Cloner&&Cloner.result(" + JSONObject.quote(action) + "," + String.valueOf(value) + ")", null);
    }
    private void background(String title, Callable<Object> job) {
        if (state.busy) { Toast.makeText(this, text("Wait for the current task to finish"), Toast.LENGTH_SHORT).show(); return; }
        state.busy = true; state.error = "";
        state.detail = switch (title) {
            case "apps" -> "Loading installed apps";
            case "received" -> "Loading received files";
            case "qr" -> "Preparing pairing code";
            case "install" -> "Preparing app install";
            case "save" -> "Saving file";
            case "restore" -> "Restoring app file";
            case "restoreStorage" -> "Restoring shared folders";
            case "cleanup" -> "Removing unfinished copies";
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
        if (state.active || state.busy) { state.error = "Wait for this task to finish, or stop the transfer first."; return false; }
        return true;
    }
    private void ask(String[] permissions, Runnable next) {
        ArrayList<String> missing = new ArrayList<>();
        for (String permission : permissions) if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) missing.add(permission);
        if (missing.isEmpty()) next.run();
        else { afterGrant = next; requestPermissions(missing.toArray(new String[0]), 41); }
    }
    private String[] bluetoothPermissions() {
        return Build.VERSION.SDK_INT >= 31 ? new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_SCAN} : new String[0];
    }
    private void showDirectJoin(String code, DirectWifi.Credentials credentials) {
        new AlertDialog.Builder(this).setTitle(text("Join the direct hotspot"))
            .setMessage(text("Open Wi-Fi settings and connect to this network. Return here and tap Already connected.\n\nNetwork: {0}\nPassword: {1}", credentials.ssid, credentials.password))
            .setNegativeButton(text("Cancel"), null)
            .setNeutralButton(text("Wi-Fi settings"), (d,w) -> openSettings(Settings.ACTION_WIFI_SETTINGS))
            .setPositiveButton(text("Already connected"), (d,w) -> {
                if (idle()) ask(DirectWifi.permissions(), () -> { if (idle()) TransferService.start(this, "sendDirectManual", code, null); });
            }).show();
    }
    private boolean storage() {
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            state.error = "Allow file access in Settings to add all files. You can also use Choose files or Choose folder.";
            return false;
        }
        return Build.VERSION.SDK_INT >= 30 || checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }
    private void dispatch(String action, JSONObject args) throws Exception {
        switch (action) {
            case "tvText": if (tv) tvText(args); break;
            case "tvSelect": if (tv) tvSelect(args); break;
            case "language":
                String language = args.optString("value");
                SharedPreferences.Editor prefs = getSharedPreferences("prefs", 0).edit();
                if (language.equals("en") || language.equals("bg") || language.equals("el")) prefs.putString("language", language); else prefs.remove("language");
                prefs.apply(); reply("preferences", state.snapshot()); break;
            case "preferences":
                if (args.has("keepAwake")) getSharedPreferences("prefs", 0).edit().putBoolean("keepAwake", args.getBoolean("keepAwake")).apply();
                if (args.has("animations")) getSharedPreferences("prefs", 0).edit().putBoolean("animations", args.getBoolean("animations")).apply();
                if (args.has("bluetoothCompatibility")) getSharedPreferences("prefs", 0).edit().putBoolean("bluetoothCompatibility", args.getBoolean("bluetoothCompatibility")).apply();
                updateAwake(); reply("preferences", state.snapshot()); break;
            case "icons":
                JSONArray wanted = args.getJSONArray("ids");
                icons.submit(() -> {
                    try { JSONObject result = AppIcons.load(getApplicationContext(), wanted); runOnUiThread(() -> reply("icons", result)); }
                    catch (Exception ignored) { runOnUiThread(() -> reply("icons", new JSONObject())); }
                }); break;
            case "files":
            case "cloud":
                openFiles("cloud".equals(action)); break;
            case "existingAccount":
                chooseExistingAccount(); break;
            case "clearPartials":
                if (!idle()) return;
                new AlertDialog.Builder(this).setTitle(text("Remove unfinished copies?"))
                    .setMessage(text("Only unfinished received copies are removed. Finished files and your originals are kept."))
                    .setNegativeButton(text("Cancel"), null).setPositiveButton(text("Remove"), (d,w) -> background("cleanup", () -> {
                        TransferStore.clearPartials(this); state.note("Unfinished copies removed"); return "true";
                    })).show(); break;
            case "folder":
                if (!idle()) return;
                if (tv) { localPicker(true); break; }
                try { startActivityForResult(DeviceCompat.folder(), 11); }
                catch (ActivityNotFoundException | SecurityException unavailable) { localPicker(true); }
                break;
            case "all":
                if (!idle()) return;
                if (!storage()) { if (Build.VERSION.SDK_INT < 30) ask(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, () -> { try { dispatch("all", new JSONObject()); } catch (Exception e) { state.fail(e); } }); return; }
                new AlertDialog.Builder(this).setTitle(text("Add all files on this phone?"))
                    .setMessage(text("Adds photos, videos, downloads and documents that Android allows us to open. Add apps and contacts separately."))
                    .setNegativeButton(text("Cancel"), null).setPositiveButton(text("Add files"), (d,w) -> background("selection", () -> {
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
                if (data && Privilege.get() == null) throw new IOException("Connect Shizuku in Settings before adding app files.");
                background("selection", () -> {
                    Content content = new Content(this); int failed = 0;
                    for (int i = 0; i < ids.length(); i++) {
                        try { content.app(ids.getString(i), data); }
                        catch (Exception e) { failed++; state.note(ids.getString(i) + ": " + e.getMessage()); }
                    }
                    content.finish();
                    if (failed > 0) state.error = "Some apps could not be added. Try choosing them again.";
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
                new AlertDialog.Builder(this).setTitle(text("Clear selection?")).setMessage(text("Your original files will stay on this phone."))
                    .setNegativeButton(text("Keep"), null).setPositiveButton(text("Clear"), (d,w) -> background("selection", () -> { state.clear(); return "true"; })).show(); break;
            case "receive":
                if (!idle()) return;
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 45);
                TransferService.start(this, "receive", null, null); break;
            case "receiveDirect":
                if (!idle()) return;
                if (!DeviceCompat.wifi(this)) { deviceNotice(R.string.local_picker_no_wifi); return; }
                ask(DirectWifi.permissions(), () -> { if (idle()) TransferService.start(this, "receiveDirect", null, null); }); break;
            case "send":
                if (!idle()) return;
                if (state.sources().isEmpty()) throw new IOException("Choose some files or apps first.");
                String code = args.getString("code"), device = args.optString("device");
                if (!device.isEmpty() && Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) throw new IOException("Allow Nearby devices access in Settings first.");
                DirectWifi.Credentials direct = device.isEmpty() ? DirectWifi.Credentials.read(Uri.parse(code.trim())) : null;
                if (direct == null) TransferService.start(this, "send", code, device);
                else if (Build.VERSION.SDK_INT < 29) showDirectJoin(code, direct);
                else ask(DirectWifi.permissions(), () -> { if (idle()) TransferService.start(this, "send", code, device); });
                break;
            case "directJoin":
                if (!idle()) return;
                if (state.sources().isEmpty()) throw new IOException("Choose some files or apps first.");
                String joinCode = args.getString("code");
                DirectWifi.Credentials credentials = DirectWifi.Credentials.read(Uri.parse(joinCode.trim()));
                if (credentials == null) throw new IOException("Scan the direct Wi-Fi receiver code first");
                showDirectJoin(joinCode, credentials); break;
            case "stop":
                state.status = "Stopped"; state.detail = "Files already received have been kept.";
                stopService(new Intent(this, TransferService.class)); break;
            case "accept":
                if (state.decision != null) {
                    HashSet<String> kinds = new HashSet<>(); JSONArray rows = args.getJSONArray("kinds");
                    for (int i = 0; i < rows.length(); i++) kinds.add(rows.getString(i));
                    state.accepted = kinds; state.decision.countDown();
                } break;
            case "decline": if (state.decision != null) { state.accepted = null; state.decision.countDown(); } break;
            case "scan":
                if (!DeviceCompat.camera(this)) { deviceNotice(R.string.local_picker_no_camera); break; }
                startActivityForResult(new Intent(this, ScanActivity.class), 12); break;
            case "copy":
                if (state.code.isEmpty()) break;
                ClipData pairingClip = ClipData.newPlainText("Phone Cloner pairing code", state.code);
                android.os.PersistableBundle sensitive = new android.os.PersistableBundle();
                sensitive.putBoolean("android.content.extra.IS_SENSITIVE", true);
                pairingClip.getDescription().setExtras(sensitive);
                getSystemService(ClipboardManager.class).setPrimaryClip(pairingClip);
                Toast.makeText(this, text("Pairing code copied"), Toast.LENGTH_SHORT).show(); break;
            case "qr":
                String text = state.code;
                if (!text.isEmpty()) background("qr", () -> {
                    BitMatrix matrix = new com.google.zxing.qrcode.QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 600, 600);
                    Bitmap bitmap = Bitmap.createBitmap(600,600,Bitmap.Config.ARGB_8888);
                    int[] pixels = new int[600*600]; for (int y=0;y<600;y++) for(int x=0;x<600;x++) pixels[y*600+x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;
                    bitmap.setPixels(pixels,0,600,0,0,600,600); ByteArrayOutputStream out = new ByteArrayOutputStream(); bitmap.compress(Bitmap.CompressFormat.PNG,100,out); bitmap.recycle();
                    return JSONObject.quote("data:image/png;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP));
                }); break;
            case "paired":
                if (!DeviceCompat.bluetooth(this)) {deviceNotice(R.string.local_picker_no_bluetooth); break;}
                ask(bluetoothPermissions(), this::paired); break;
            case "bluetooth":
                if (!DeviceCompat.bluetooth(this)) {deviceNotice(R.string.local_picker_no_bluetooth); break;}
                ask(bluetoothPermissions(), () -> {
                if (state.active && state.receiving) TransferService.bluetooth(this);
                openSettings(Settings.ACTION_BLUETOOTH_SETTINGS);
            }); break;
            case "discoverable":
                if (!DeviceCompat.bluetooth(this)) {deviceNotice(R.string.local_picker_no_bluetooth); break;}
                ask(bluetoothPermissions(), () -> {
                    try {
                        if (state.active && state.receiving) TransferService.bluetooth(this);
                        startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,120));
                    } catch (Exception e) { state.fail(e); }
                }); break;
            case "storage":
                requestStorageAccess(); break;
            case "wifi": openSettings(Settings.ACTION_WIFI_SETTINGS); break;
            case "hotspot":
                try { startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); } catch (Exception e) { openSettings(Settings.ACTION_SETTINGS); } break;
            case "shizuku":
                boolean enabled = args.optBoolean("enabled"); getSharedPreferences("prefs",0).edit().putBoolean("shizuku",enabled).apply();
                if (!enabled) { Privilege.close(); break; }
                if (!Privilege.running()) throw new IOException("Open Shizuku, start it, then tap Connect again.");
                if (Privilege.granted()) maybeBind(); else Shizuku.requestPermission(43); break;
            case "shizukuSite": startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/"))); break;
            case "profile": startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ltseverydayyou"))); break;
            case "project": startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ltseverydayyou/phone-cloner"))); break;
            case "received": background("received", () -> TransferStore.received(this)); break;
            case "restoreStorage":
                if (!idle() || !storage()) return;
                new AlertDialog.Builder(this).setTitle(text("Restore received shared files?"))
                    .setMessage(text("Copies verified received storage files back to their original folders. Existing files are never overwritten, and received copies are kept. Extra free space is required."))
                    .setNegativeButton(text("Cancel"), null)
                    .setPositiveButton(text("Restore files"), (d,w) -> background("restoreStorage", () -> StorageRestore.run(this))).show();
                break;
            case "share":
                File sharing = TransferStore.validReceived(this, args.getString("path"));
                Uri sharedUri = ShareProvider.uri(this, sharing);
                Intent share = new Intent(Intent.ACTION_SEND).setType(getContentResolver().getType(sharedUri))
                    .putExtra(Intent.EXTRA_STREAM, sharedUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                share.setClipData(ClipData.newRawUri(sharing.getName(), sharedUri));
                try { startActivity(Intent.createChooser(share, text("Share"))); }
                catch (ActivityNotFoundException | SecurityException unavailable) { deviceNotice(R.string.local_picker_no_view); }
                break;
            case "open":
                File file = TransferStore.validReceived(this,args.getString("path"));
                if (file.getName().endsWith(".apk") || file.getName().endsWith(".apks")) { install(file); break; }
                Uri uri = ShareProvider.uri(this,file);
                Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri,getContentResolver().getType(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { startActivity(view); }
                catch (ActivityNotFoundException | SecurityException e) {
                    try { startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType(getContentResolver().getType(uri)).putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Open or share file")); }
                    catch (ActivityNotFoundException | SecurityException unavailable) { deviceNotice(R.string.local_picker_no_view); }
                }
                break;
            case "save":
                export = TransferStore.validReceived(this,args.getString("path"));
                if (tv) { File source=export; export=null; saveLocal(source); break; }
                try { startActivityForResult(DeviceCompat.save(getContentResolver().getType(ShareProvider.uri(this, export)), export.getName()),13); }
                catch (ActivityNotFoundException | SecurityException unavailable) { File source=export; export=null; saveLocal(source); }
                break;
            case "restore": restorePrompt(args.getString("path")); break;
            case "dismiss": state.error = ""; break;
            case "exit": finish(); break;
            default: throw new IOException("Unknown action");
        }
    }
    private void deviceNotice(int message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
    private void requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try { startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()))); }
            catch (ActivityNotFoundException | SecurityException unavailable) {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
                catch (ActivityNotFoundException | SecurityException absent) { deviceNotice(R.string.local_picker_no_storage_settings); }
            }
        } else ask(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, () -> state.note("Storage access allowed"));
    }
    private void localPicker(boolean folders) {
        if (!idle()) return;
        new LocalPicker(this,folders,(file,received)->{
            if (!idle()) return;
            background("selection",()->{
                Content content=new Content(this);
                if (received) file.getCanonicalPath(); // validated by TransferStore again before selection
                File chosen=received?TransferStore.validReceived(this,file.getPath()):file;
                content.local(chosen,folders,received);
                content.finish(); return "true";
            });
        }, this::requestStorageAccess).start();
    }
    private void saveLocal(File source) {
        if (Build.VERSION.SDK_INT < 29) { deviceNotice(R.string.local_picker_no_save); return; }
        new AlertDialog.Builder(this).setTitle(R.string.local_picker_saved).setMessage(R.string.local_picker_saved_body)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->background("save",()->{
                File checked=TransferStore.validReceived(this,source.getPath());
                if (Build.VERSION.SDK_INT >= 29) {
                    String mime=getContentResolver().getType(ShareProvider.uri(this,checked));
                    LocalExport.save(this,checked,mime);
                    runOnUiThread(()->deviceNotice(R.string.local_picker_saved_done));
                }
                return "true";
            })).show();
    }
    private boolean tvField(String id) { return Arrays.asList("pairCode","queueSearch","appSearch","receivedSearch").contains(id); }
    private void remoteValue(String id,String value) {
        if(web!=null&&!isDestroyed()) web.evaluateJavascript("window.ClonerRemote&&ClonerRemote.value("+JSONObject.quote(id)+","+JSONObject.quote(value)+")",null);
    }
    private void tvText(JSONObject args) {
        String id=args.optString("id"); if (!tvField(id)) return;
        android.widget.EditText edit=new android.widget.EditText(this);
        edit.setSingleLine(true); edit.setSelectAllOnFocus(true); edit.setText(args.optString("value"));
        edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT | (id.equals("pairCode")?android.text.InputType.TYPE_TEXT_VARIATION_URI:0));
        edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4096)});
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(args.optString("title")).setView(edit)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->remoteValue(id,edit.getText().toString())).create();
        dialog.show(); edit.requestFocus();
        if(dialog.getWindow()!=null) dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    private void tvSelect(JSONObject args) {
        String id=args.optString("id"); if (!id.equals("appSort")&&!id.equals("languageSelect")) return;
        JSONArray labels=args.optJSONArray("labels"), values=args.optJSONArray("values");
        if(labels==null||values==null||labels.length()!=values.length()||labels.length()<1||labels.length()>20)return;
        String[] choices=new String[labels.length()];for(int i=0;i<choices.length;i++)choices[i]=labels.optString(i);
        new AlertDialog.Builder(this).setTitle(args.optString("title")).setSingleChoiceItems(choices,args.optInt("selected",-1),(d,w)->{
            remoteValue(id,values.optString(w));d.dismiss();
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        // Only handle the TV remote when WebView owns focus. Native dialogs and
        // Android keyboard continue receiving their normal key events.
        if (tv && web != null && web.hasFocus() && hasWindowFocus()) {
            String key=switch(event.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_UP -> "up";
                case KeyEvent.KEYCODE_DPAD_DOWN -> "down";
                case KeyEvent.KEYCODE_DPAD_LEFT -> "left";
                case KeyEvent.KEYCODE_DPAD_RIGHT -> "right";
                case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_SELECT -> "select";
                default -> null;
            };
            if(key!=null) {
                if(event.getAction()==KeyEvent.ACTION_DOWN && (!key.equals("select")||event.getRepeatCount()==0))
                    web.evaluateJavascript("window.ClonerRemote&&ClonerRemote.key("+JSONObject.quote(key)+")",null);
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
    private void openFiles(boolean cloud) {
        if (!idle()) return;
        // Some TV firmware advertises a document picker but starts only a stub toast.
        if (tv) { if (cloud) deviceNotice(R.string.local_picker_cloud_unavailable); else localPicker(false); return; }
        if (cloud) Toast.makeText(this, text("Open the picker menu and choose Drive or another cloud provider."), Toast.LENGTH_LONG).show();
        try { startActivityForResult(GoogleSupport.files(), 10); }
        catch (ActivityNotFoundException | SecurityException unavailable) {
            if (cloud) { deviceNotice(R.string.local_picker_cloud_unavailable); return; }
            try { startActivityForResult(DeviceCompat.getContent(), 14); }
            catch (ActivityNotFoundException | SecurityException absent) { localPicker(false); }
        }
    }
    private void chooseExistingAccount() {
        if (!idle()) return;
        GoogleSupport.refresh(this);
        if (GoogleSupport.accountTypes(this).length == 0) {
            Toast.makeText(this, text("Google account setup is unavailable on this device. Continue without an account."), Toast.LENGTH_LONG).show();
            return;
        }
        try {
            state.error = "";
            startActivityForResult(GoogleSupport.chooseAccount(this, text("Choose the account to use on this device, or add one.")), CHOOSE_SYSTEM_ACCOUNT);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, text("Google account setup is unavailable on this device. Continue without an account."), Toast.LENGTH_LONG).show();
        }
    }
    private void accountChoiceResult(int result, Intent data) {
        // Cancellation is normal. The native picker handles both existing accounts
        // and adding an account. Never launch additional screens after it returns.
        if (result != RESULT_OK) return;
        GoogleSupport.refresh(this);
        if (data == null || !GoogleSupport.selectedProvider(this, data.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_TYPE))) {
            Toast.makeText(this, text("No account selected. You can continue without one."), Toast.LENGTH_LONG).show();
            return;
        }
        // Only remember that the user completed the optional step in this session.
        // Do not read the account name, request OAuth tokens or claim a Google login.
        state.accountSelected = true;
        state.error = "";
        Toast.makeText(this, text("Account selected. You're ready to continue."), Toast.LENGTH_SHORT).show();
    }
    private void openSettings(String action) {
        try { startActivity(new Intent(action)); } catch (Exception e) { state.fail(e); }
    }
    private void paired() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) { state.error = "Allow Nearby devices access first."; return; }
        try {
            BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
            if (adapter == null || !adapter.isEnabled()) throw new IOException("Turn on Bluetooth in Settings first.");
            List<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
            if (devices.isEmpty()) throw new IOException("Pair your phones in Bluetooth settings first.");
            String[] names = new String[devices.size()];
            for (int i = 0; i < devices.size(); i++) {
                String name = devices.get(i).getName();
                names[i] = name == null || name.trim().isEmpty() ? devices.get(i).getAddress() : name;
            }
            new AlertDialog.Builder(this).setTitle(text("Choose the new phone")).setItems(names, (d,which) -> {
                try { reply("device",new JSONObject().put("name",names[which]).put("address",devices.get(which).getAddress())); }
                catch (Exception e) { state.fail(e); }
            }).setNegativeButton(text("Cancel"),null).show();
        } catch (Exception e) { state.fail(e); }
    }
    private void install(File file) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this).setTitle(text("Allow app installs")).setMessage(text("Allow Phone Cloner to install apps, then tap Install again."))
                .setNegativeButton(text("Cancel"),null).setPositiveButton(text("Open settings"),(d,w) -> startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())))).show(); return;
        }
        new AlertDialog.Builder(this).setTitle(text("Install this app?")).setMessage(text("{0}\nFollow the Android prompts to install it. You may need to sign in again.", file.getName()))
            .setNegativeButton(text("Cancel"),null).setPositiveButton(text("Continue"),(d,w) -> background("install",() -> { AppInstaller.install(this,file); return "true"; })).show();
    }
    private void restorePrompt(String path) throws Exception {
        File file = TransferStore.validReceived(this,path);
        if (Privilege.get() == null) throw new IOException("Connect Shizuku in Settings before restoring app files.");
        int index = file.getPath().indexOf("/App data/");
        if (index < 0) throw new IOException("Choose a received app file to restore.");
        String relative = file.getPath().substring(index + "/App data/".length());
        File dest = new File(Environment.getExternalStorageDirectory(),relative);
        new AlertDialog.Builder(this).setTitle(text("Restore this app file?")).setMessage(text("Copy {0}? Close the matching app first. Existing files will be kept. Some folders may be unavailable.", relative))
            .setNegativeButton(text("Cancel"),null).setPositiveButton(text("Restore"),(d,w) -> background("restore",() -> {
                String result = Privilege.get().restore(file.getPath(),dest.getPath());
                if (!"ok".equals(result)) throw new IOException(result);
                state.note("App file restored"); return "true";
            })).show();
    }
    private void shared(Intent intent) {
        if (intent == null) return;
        ArrayList<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(intent.getAction())) { Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM); if (uri != null) uris.add(uri); }
        else if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) { ArrayList<Uri> many = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if (many != null) uris.addAll(many); }
        boolean sharing = Intent.ACTION_SEND.equals(intent.getAction()) || Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction());
        if (!sharing) return;
        if (intent.getClipData() != null) for (int i = 0; i < intent.getClipData().getItemCount(); i++) {
            Uri uri = intent.getClipData().getItemAt(i).getUri(); if (uri != null) uris.add(uri);
        }
        LinkedHashSet<Uri> unique = new LinkedHashSet<>();
        for (Uri uri : uris) if (uri != null && "content".equals(uri.getScheme())) unique.add(uri);
        intent.setAction(null); intent.removeExtra(Intent.EXTRA_STREAM); intent.setClipData(null);
        if (unique.isEmpty()) { state.error = "Share a photo, video or file with Phone Cloner to add it here."; return; }
        showShared = true;
        if (idle()) background("shared", () -> {
            Content content = new Content(this); int added = 0;
            for (Uri uri : unique) {
                try { content.shared(uri); added++; }
                catch (Exception e) { state.note(e.getMessage() == null ? "File unavailable" : e.getMessage()); }
            }
            content.finish();
            if (added == 0) throw new IOException("This file can't be opened. Choose it again using Choose files.");
            final int count = added;
            runOnUiThread(() -> Toast.makeText(this, text("Added {0} files", count), Toast.LENGTH_SHORT).show());
            return "true";
        });
    }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); shared(intent); }
    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (code == CHOOSE_SYSTEM_ACCOUNT) { accountChoiceResult(result, data); return; }
        if (result != RESULT_OK || data == null) return;
        try {
            if (code == 12) { state.error = ""; reply("code",JSONObject.quote(data.getStringExtra("code"))); return; }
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
            if (code == 10 || code == 11 || code == 14) background("selection",() -> {
                Content content=new Content(this); for(Uri uri:uris) { if(code==11)content.tree(uri);else if(code==14)content.shared(uri);else content.uri(uri,"Files/"); } content.finish(); return "true";
            });
        } catch (Exception e) { state.fail(e); }
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (code != 41) return;
        Runnable next=afterGrant; afterGrant=null;
        for(int result:results)if(result!=PackageManager.PERMISSION_GRANTED){state.error = "Permission not allowed; you can continue with other transfer options"; state.note(state.error);return;}
        if (next!=null)next.run();
    }
    @Override public void onBackPressed() {
        if(web!=null)web.evaluateJavascript("window.Cloner&&Cloner.back()",null);
    }
    @Override protected void onDestroy() {
        screen.removeCallbacksAndMessages(null); icons.shutdownNow();
        Shizuku.removeBinderReceivedListener(binder); Shizuku.removeRequestPermissionResultListener(shizukuGrant);
        afterGrant=null; export=null;
        if(web!=null){web.removeJavascriptInterface("Phone");web.stopLoading();web.destroy();web=null;}
        super.onDestroy();
    }
}
